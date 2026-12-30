package app.letsdive.project

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import android.provider.OpenableColumns
import app.letsdive.core.idempotency.AttemptOutcome
import app.letsdive.core.project.AttachmentInput
import app.letsdive.core.project.AttachmentInventory
import app.letsdive.core.project.InspectionState
import app.letsdive.core.project.ProjectAssignment
import app.letsdive.core.project.ProjectPipeline
import app.letsdive.core.project.ProjectProvider
import app.letsdive.core.project.ProjectState
import app.letsdive.core.project.ProjectStore
import app.letsdive.core.project.ProviderOutcome
import app.letsdive.core.provider.ChatResult
import app.letsdive.data.LetsdiveDatabase
import app.letsdive.data.MemoryRepository
import app.letsdive.data.ProjectRepository
import app.letsdive.data.SettingsRepository
import app.letsdive.data.WorkspaceManager
import app.letsdive.provider.ProviderService
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Phase 7 Android wiring: SAF attachment intake/extraction, provider calls
 * through the Zero-Spend [ProviderService], artefact persistence to
 * LETSDIVE_HOME/projects/<slug>/ (app-private fallback, labelled), source
 * ledger recording, per-project locks (no duplicate parallel runs, §6.8)
 * and pause flags checked between pipeline stages (§6.7).
 */
object ProjectWorkerRunner {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val locks = ConcurrentHashMap<Long, Mutex>()
    private val pauseFlags = ConcurrentHashMap<Long, Boolean>()
    private val _running = MutableStateFlow<Set<Long>>(emptySet())
    val running: StateFlow<Set<Long>> = _running

    fun requestPause(projectId: Long) {
        pauseFlags[projectId] = true
    }

    /** Inventory + bounded txt/md extraction for picked SAF documents. */
    suspend fun intakeAttachments(
        context: Context,
        uris: List<Uri>,
    ): Pair<List<app.letsdive.core.project.InventoriedAttachment>, String> =
        withContext(Dispatchers.IO) {
            val inputs = uris.map { uri ->
                var name = uri.lastPathSegment ?: "attachment"
                var size: Long? = null
                runCatching {
                    context.contentResolver.query(
                        uri,
                        arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                        null, null, null,
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            cursor.getString(0)?.let { name = it }
                            if (!cursor.isNull(1)) size = cursor.getLong(1)
                        }
                    }
                }
                AttachmentInput(
                    uri = uri.toString(), displayName = name,
                    mimeType = context.contentResolver.getType(uri),
                    sizeBytes = size,
                )
            }
            val classified = AttachmentInventory.classify(inputs)
            val extracted = StringBuilder()
            val finished = classified.map { item ->
                if (item.state != InspectionState.EXTRACTED) return@map item
                val text = runCatching {
                    context.contentResolver.openInputStream(item.input.uri.toUri())
                        ?.use { stream ->
                            val bytes = app.letsdive.core.security.BoundedRead.bytes(
                                stream, AttachmentInventory.MAX_EXTRACT_BYTES,
                            ) ?: error("over extraction guard")
                            String(bytes, Charsets.UTF_8)
                        }
                }.getOrNull()
                if (text == null) {
                    item.copy(
                        state = InspectionState.UNINSPECTED,
                        reason = "Could not read file via SAF; recorded uninspected.",
                    )
                } else {
                    val clean = AttachmentInventory.sanitiseExtracted(text)
                    extracted.append("\n\n### ").append(item.input.displayName)
                        .append('\n').append(clean.take(20_000))
                    item.copy(extractedChars = clean.length)
                }
            }
            finished to extracted.toString().take(AttachmentInventory.MAX_EXTRACT_CHARS)
        }

    /** Start/resume a project in the background. Safe to call repeatedly. */
    fun run(context: Context, projectId: Long) {
        val appContext = context.applicationContext
        pauseFlags[projectId] = false
        scope.launch {
            val mutex = locks.getOrPut(projectId) { Mutex() }
            if (!mutex.tryLock()) return@launch // already running; no duplicate
            _running.value = _running.value + projectId
            try {
                runLocked(appContext, projectId)
            } finally {
                _running.value = _running.value - projectId
                mutex.unlock()
            }
        }
    }

    private suspend fun runLocked(context: Context, projectId: Long) {
        val db = LetsdiveDatabase.get(context)
        val repo = ProjectRepository(db.projectDao())
        val memoryRepo = MemoryRepository(db.memoryDao())
        val settingsRepo = SettingsRepository(context)
        val providerService = ProviderService(context)
        val assignment = repo.load(projectId) ?: return
        if (assignment.state == ProjectState.COMPLETED ||
            assignment.state == ProjectState.CANCELLED
        ) return

        val provider = ProjectProvider { prompt ->
            val settings = settingsRepo.settings.first()
            when (val result = providerService.chat(
                settings, prompt,
                isPaused = { pauseFlags[projectId] == true },
            )) {
                is ChatResult.Success -> ProviderOutcome.Text(
                    result.response.text,
                    result.response.actualModelId ?: settings.selectedModelId,
                )
                is ChatResult.Failure -> ProviderOutcome.Failure(
                    reason = "${result.failure.kind}: ${result.failure.message}",
                    // Local blocks/auth/rate-limit submit nothing; only an
                    // unknown network outcome is uncertain.
                    noEffect = result.failure.kind.name != "TRANSIENT",
                )
            }
        }

        val store = object : ProjectStore {
            override suspend fun save(assignment: ProjectAssignment) =
                repo.save(assignment)

            override suspend fun event(assignmentId: Long, message: String) =
                repo.event(assignmentId, message)

            override suspend fun submissionOutcome(key: String): AttemptOutcome? =
                repo.submissionOutcome(key)

            override suspend fun recordSubmission(
                key: String, outcome: AttemptOutcome, detail: String,
            ) = repo.recordSubmission(key, outcome, detail)

            override suspend fun writeFile(
                relativePath: String, content: String,
            ): String = withContext(Dispatchers.IO) {
                val workspaceUri = settingsRepo.settings.first().workspaceUri
                if (workspaceUri != null &&
                    WorkspaceManager.status(context, workspaceUri).accessible
                ) {
                    WorkspaceManager.writeTextFile(
                        context, workspaceUri, relativePath, content,
                    )
                } else {
                    val file = File(context.filesDir, relativePath)
                    file.parentFile?.mkdirs()
                    file.writeText(content)
                    "app-private files/$relativePath " +
                        "(choose LETSDIVE_HOME in Memory to store in workspace)"
                }
            }

            override suspend fun recordSource(url: String, claim: String) =
                memoryRepo.recordSource(url, url, claim)
        }

        val pipeline = ProjectPipeline(
            provider = provider,
            store = store,
            pauseRequested = { id -> pauseFlags[id] == true },
        )
        runCatching { pipeline.run(assignment) }.onFailure { error ->
            assignment.blocker = "Worker error: ${error.message}"
            assignment.pausedFrom = assignment.state
            assignment.state = ProjectState.BLOCKED
            repo.save(assignment)
            repo.event(projectId, "BLOCKED: ${assignment.blocker}")
        }
    }
}
