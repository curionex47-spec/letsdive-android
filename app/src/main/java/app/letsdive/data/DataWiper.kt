package app.letsdive.data

import app.letsdive.provider.ProviderService

import android.content.Context
import android.content.Intent
import android.net.Uri
import app.letsdive.agent.AgentRunner
import app.letsdive.overlay.FloatingAssistantService
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Phase 9 privacy controls: one owner-confirmed wipe of everything
 * LETSDIVE stores on-device — Room (tasks, memory, journal, checkpoints,
 * projects, skills, quota), provider API keys, settings incl. the
 * LETSDIVE_HOME workspace pointer (persisted URI permission released),
 * and saved capture frames. Files the owner placed in LETSDIVE_HOME
 * itself are NOT deleted (they are the owner's folder); the UI says so.
 */
object DataWiper {

    data class Result(
        val keysDeleted: Int,
        val workspacePermissionReleased: Boolean,
        val captureFilesDeleted: Int,
    )

    suspend fun wipeAll(context: Context): Result = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        // Stop automation first so nothing writes during/after the wipe.
        runCatching { AgentRunner.stop() }
        runCatching { FloatingAssistantService.stop(app) }

        val settingsRepo = SettingsRepository(app)
        val workspaceUri = runCatching {
            settingsRepo.settings.first().workspaceUri
        }.getOrNull()
        var released = false
        // Release every persisted URI grant LETSDIVE holds, not only
        // the workspace pointer (attachments/projects may hold more).
        val grants = runCatching {
            app.contentResolver.persistedUriPermissions
        }.getOrDefault(emptyList())
        grants.forEach { grant ->
            val flags = (if (grant.isReadPermission) {
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            } else 0) or (if (grant.isWritePermission) {
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            } else 0)
            if (flags != 0) {
                runCatching {
                    app.contentResolver
                        .releasePersistableUriPermission(grant.uri, flags)
                }
            }
        }
        if (workspaceUri != null) {
            released = grants.any { it.uri.toString() == workspaceUri }
        }

        LetsdiveDatabase.get(app).clearAllTables()
        val keys = SecureKeyStore(app).deleteAllKeys()
        val captures = File(app.filesDir, "captures")
        val captureCount = captures.listFiles()?.size ?: 0
        captures.deleteRecursively()
        // Custom provider definitions + routing/test state live in
        // SharedPreferences outside Room/settings: wipe them too.
        listOf("custom_providers", "provider_routing", "rate_windows").forEach { name ->
            runCatching {
                app.getSharedPreferences(name, Context.MODE_PRIVATE)
                    .edit().clear().commit()
            }
        }
        // App-private project files and cache (inspect temp files).
        listOf(
            File(app.filesDir, "projects"),
            File(app.filesDir, "project_files"),
        ).forEach { it.deleteRecursively() }
        app.cacheDir?.listFiles()?.forEach { it.deleteRecursively() }
        runCatching {
            ProviderService.clearRateState(app)
        }
        settingsRepo.clearAll()
        Result(keys, released, captureCount)
    }
}
