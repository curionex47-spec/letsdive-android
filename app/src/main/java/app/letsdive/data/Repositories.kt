package app.letsdive.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.letsdive.core.local.InstallRecord
import app.letsdive.core.local.InstallRecordCodec
import app.letsdive.core.local.LocalPrefs
import app.letsdive.core.local.LocalPrefsCodec
import app.letsdive.domain.AttachmentRef
import app.letsdive.domain.TaskItem
import app.letsdive.domain.TaskStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

class TaskRepository(private val dao: TaskDao) {

    fun observeTasks(): Flow<List<TaskItem>> =
        dao.observeAll().map { list -> list.map { it.toDomain() } }

    fun observeTask(id: Long): Flow<TaskItem?> =
        dao.observeById(id).map { it?.toDomain() }

    /** Creates a real local task record. Returns the new task id. */
    suspend fun createTask(
        title: String,
        objective: String,
        attachments: List<AttachmentRef>,
        nowMillis: Long = System.currentTimeMillis(),
    ): Long = dao.insert(
        TaskEntity(
            title = title.trim(),
            objective = objective.trim(),
            status = TaskStatus.RECEIVED.name,
            attachmentsEncoded = AttachmentCodec.encode(attachments),
            createdAtMillis = nowMillis,
            updatedAtMillis = nowMillis,
        ),
    )

    suspend fun setStatus(task: TaskItem, status: TaskStatus) {
        dao.update(
            TaskEntity(
                id = task.id,
                title = task.title,
                objective = task.objective,
                status = status.name,
                attachmentsEncoded = AttachmentCodec.encode(task.attachments),
                createdAtMillis = task.createdAtMillis,
                updatedAtMillis = System.currentTimeMillis(),
                statusReason = task.statusReason,
                resultSummary = task.resultSummary,
            ),
        )
    }

    /** Transition with a plain-language reason (Phase 10). */
    suspend fun updateStatus(
        id: Long,
        status: TaskStatus,
        reason: String? = null,
        resultSummary: String? = null,
    ) {
        val current = dao.observeById(id).first() ?: return
        dao.update(
            current.copy(
                status = status.name,
                statusReason = reason,
                resultSummary = resultSummary ?: current.resultSummary,
                updatedAtMillis = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun deleteTask(id: Long) = dao.deleteById(id)
}

enum class ThemeChoice { SYSTEM, LIGHT, DARK }

data class AppSettings(
    val onboardingComplete: Boolean = false,
    val themeChoice: ThemeChoice = ThemeChoice.SYSTEM,
    /** Spec §8.3: Zero-Spend defaults ON. */
    val zeroSpendEnabled: Boolean = true,
    /** Legacy mirror of voiceMode == SILENT (kept for update-in-place). */
    val silentMode: Boolean = true,
    /** Phase 11 modes: SILENT Quiet (default) / CONVERSATIONAL / LIVE_NARRATOR. */
    val voiceMode: String = "SILENT",
    /** Phase 11: read replies aloud. Off unless owner turns it on. */
    val speakReplies: Boolean = false,
    /** Spec §3: reduced motion replaces non-essential animation. */
    val reducedMotion: Boolean = false,
    /** Phase 2 floating assistant. Default OFF: overlay only after the
     *  owner enables it and grants Android's display-over-apps access. */
    val floatingEnabled: Boolean = false,
    val floatingPaused: Boolean = false,
    val iconSizeDp: Int = 48,
    val iconOpacity: Float = 0.95f,
    val cursorEnabled: Boolean = true,
    val overlayEdge: String = "RIGHT",
    val overlayYFraction: Float = 0.35f,
    /** Phase 10 control-pill position (fractions of screen). */
    val pillXFraction: Float = 0.5f,
    val pillYFraction: Float = 0.92f,
    /** Phase 5 provider selection; only verified-free models are selectable. */
    val selectedProviderId: String = "openrouter",
    val selectedModelId: String = "openrouter/free",
    /** Conservative local daily request cap (§8.3); below the published 50 RPD. */
    val providerDailyCap: Int = 20,
    /** Requests held back for essential operations (§8.3 reserve). */
    val providerReserveRequests: Int = 2,
    /** Legacy only (Phase 11: no step limit; value kept, never used). */
    val agentStepLimit: Int = 30,
    /** Caption/narration bubble on/off (visual only, silent default). */
    val captionEnabled: Boolean = true,
    /** SAF tree URI of owner-picked LETSDIVE_HOME (Phase 6); null = not chosen. */
    val workspaceUri: String? = null,
    /** Owner directive: interrupted RUNNING tasks auto-resume by themselves. */
    val autoResumeEnabled: Boolean = true,
    /** Tasks interrupted longer than this are stale, never auto-resumed. */
    val autoResumeWindowHours: Int = 24,
    /**
     * Phase 11 optional local intelligence. Fresh installs and updates
     * decode to cloud-powered with every optional engine off; nothing
     * here is ever enabled silently (see core/local).
     */
    val localPrefs: LocalPrefs = LocalPrefs.fresh(),
    /** Per-engine install/test records for optional local engines. */
    val localEngineRecords: Map<String, InstallRecord> = emptyMap(),
)

private val Context.dataStore by preferencesDataStore(name = "letsdive_settings")

/** Small typed settings in DataStore; structured records live in Room. */
class SettingsRepository(private val context: Context) {
    private object Keys {
        val onboardingComplete = booleanPreferencesKey("onboarding_complete")
        val themeChoice = stringPreferencesKey("theme_choice")
        val zeroSpend = booleanPreferencesKey("zero_spend_enabled")
        val silentMode = booleanPreferencesKey("silent_mode")
        val voiceMode = stringPreferencesKey("voice_mode")
        val speakReplies = booleanPreferencesKey("speak_replies")
        val reducedMotion = booleanPreferencesKey("reduced_motion")
        val floatingEnabled = booleanPreferencesKey("floating_enabled")
        val floatingPaused = booleanPreferencesKey("floating_paused")
        val iconSizeDp = intPreferencesKey("icon_size_dp")
        val iconOpacity = floatPreferencesKey("icon_opacity")
        val cursorEnabled = booleanPreferencesKey("cursor_enabled")
        val overlayEdge = stringPreferencesKey("overlay_edge")
        val overlayYFraction = floatPreferencesKey("overlay_y_fraction")
        val pillXFraction = floatPreferencesKey("pill_x_fraction")
        val pillYFraction = floatPreferencesKey("pill_y_fraction")
        val selectedProviderId = stringPreferencesKey("selected_provider_id")
        val selectedModelId = stringPreferencesKey("selected_model_id")
        val providerDailyCap = intPreferencesKey("provider_daily_cap")
        val providerReserve = intPreferencesKey("provider_reserve_requests")
        val agentStepLimit = intPreferencesKey("agent_step_limit")
        val captionEnabled = booleanPreferencesKey("caption_enabled")
        val workspaceUri = stringPreferencesKey("workspace_uri")
        val autoResumeEnabled = booleanPreferencesKey("auto_resume_enabled")
        val autoResumeWindowHours = intPreferencesKey("auto_resume_window_hours")
        // Additive Phase 11 keys; absent on older installs = defaults.
        val localIntelligence = stringPreferencesKey("local_intelligence_v1")
        val localEngineRecords = stringPreferencesKey("local_engine_records_v1")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        AppSettings(
            onboardingComplete = prefs[Keys.onboardingComplete] ?: false,
            themeChoice = runCatching {
                ThemeChoice.valueOf(prefs[Keys.themeChoice] ?: ThemeChoice.SYSTEM.name)
            }.getOrDefault(ThemeChoice.SYSTEM),
            zeroSpendEnabled = prefs[Keys.zeroSpend] ?: true,
            silentMode = app.letsdive.core.ui.AssistantMode.fromName(
                prefs[Keys.voiceMode], prefs[Keys.silentMode] ?: true,
            ) == app.letsdive.core.ui.AssistantMode.SILENT,
            voiceMode = app.letsdive.core.ui.AssistantMode.fromName(
                prefs[Keys.voiceMode], prefs[Keys.silentMode] ?: true,
            ).name,
            speakReplies = prefs[Keys.speakReplies] ?: false,
            reducedMotion = prefs[Keys.reducedMotion] ?: false,
            floatingEnabled = prefs[Keys.floatingEnabled] ?: false,
            floatingPaused = prefs[Keys.floatingPaused] ?: false,
            iconSizeDp = prefs[Keys.iconSizeDp] ?: 48,
            iconOpacity = prefs[Keys.iconOpacity] ?: 0.95f,
            cursorEnabled = prefs[Keys.cursorEnabled] ?: true,
            overlayEdge = prefs[Keys.overlayEdge] ?: "RIGHT",
            overlayYFraction = prefs[Keys.overlayYFraction] ?: 0.35f,
            pillXFraction = prefs[Keys.pillXFraction] ?: 0.5f,
            pillYFraction = prefs[Keys.pillYFraction] ?: 0.92f,
            selectedProviderId = prefs[Keys.selectedProviderId] ?: "openrouter",
            selectedModelId = prefs[Keys.selectedModelId] ?: "openrouter/free",
            providerDailyCap = prefs[Keys.providerDailyCap] ?: 20,
            providerReserveRequests = prefs[Keys.providerReserve] ?: 2,
            agentStepLimit = prefs[Keys.agentStepLimit] ?: 30,
            captionEnabled = prefs[Keys.captionEnabled] ?: true,
            workspaceUri = prefs[Keys.workspaceUri],
            autoResumeEnabled = prefs[Keys.autoResumeEnabled] ?: true,
            autoResumeWindowHours = prefs[Keys.autoResumeWindowHours] ?: 24,
            localPrefs = LocalPrefs.afterUpdate(prefs[Keys.localIntelligence]),
            localEngineRecords =
                InstallRecordCodec.decode(prefs[Keys.localEngineRecords]),
        )
    }

    suspend fun setOnboardingComplete(value: Boolean) =
        context.dataStore.edit { it[Keys.onboardingComplete] = value }

    suspend fun setThemeChoice(value: ThemeChoice) =
        context.dataStore.edit { it[Keys.themeChoice] = value.name }

    suspend fun setZeroSpend(value: Boolean) =
        context.dataStore.edit { it[Keys.zeroSpend] = value }

    suspend fun setSilentMode(value: Boolean) = setVoiceMode(
        if (value) "SILENT" else "CONVERSATIONAL",
    )

    suspend fun setVoiceMode(mode: String) =
        context.dataStore.edit {
            val normalized =
                app.letsdive.core.ui.AssistantMode.fromName(mode).name
            it[Keys.voiceMode] = normalized
            it[Keys.silentMode] = normalized == "SILENT"
        }

    suspend fun setSpeakReplies(value: Boolean) =
        context.dataStore.edit {
            it[Keys.speakReplies] = value
            if (value &&
                app.letsdive.core.ui.AssistantMode.fromName(it[Keys.voiceMode]) ==
                app.letsdive.core.ui.AssistantMode.SILENT
            ) {
                // Speaking replies needs a talking mode.
                it[Keys.voiceMode] = "CONVERSATIONAL"
                it[Keys.silentMode] = false
            }
        }

    suspend fun setReducedMotion(value: Boolean) =
        context.dataStore.edit { it[Keys.reducedMotion] = value }

    suspend fun setFloatingEnabled(value: Boolean) =
        context.dataStore.edit { it[Keys.floatingEnabled] = value }

    suspend fun setFloatingPaused(value: Boolean) =
        context.dataStore.edit { it[Keys.floatingPaused] = value }

    suspend fun setIconSizeDp(value: Int) =
        context.dataStore.edit { it[Keys.iconSizeDp] = value }

    suspend fun setIconOpacity(value: Float) =
        context.dataStore.edit { it[Keys.iconOpacity] = value }

    suspend fun setPillPosition(xFraction: Float, yFraction: Float) =
        context.dataStore.edit {
            it[Keys.pillXFraction] = xFraction.coerceIn(0f, 1f)
            it[Keys.pillYFraction] = yFraction.coerceIn(0f, 1f)
        }

    suspend fun setCursorEnabled(value: Boolean) =
        context.dataStore.edit { it[Keys.cursorEnabled] = value }

    suspend fun setSelectedRoute(providerId: String, modelId: String) =
        context.dataStore.edit {
            it[Keys.selectedProviderId] = providerId
            it[Keys.selectedModelId] = modelId
        }

    suspend fun setProviderDailyCap(value: Int) =
        context.dataStore.edit { it[Keys.providerDailyCap] = value.coerceIn(1, 50) }

    suspend fun setProviderReserve(value: Int) =
        context.dataStore.edit { it[Keys.providerReserve] = value.coerceIn(0, 20) }

    suspend fun setAgentStepLimit(value: Int) =
        context.dataStore.edit { it[Keys.agentStepLimit] = value.coerceIn(5, 60) }

    suspend fun setCaptionEnabled(value: Boolean) =
        context.dataStore.edit { it[Keys.captionEnabled] = value }

    suspend fun setWorkspaceUri(value: String?) =
        context.dataStore.edit {
            if (value == null) it.remove(Keys.workspaceUri) else it[Keys.workspaceUri] = value
        }

    suspend fun setAutoResumeEnabled(value: Boolean) =
        context.dataStore.edit { it[Keys.autoResumeEnabled] = value }

    suspend fun setAutoResumeWindowHours(value: Int) =
        context.dataStore.edit { it[Keys.autoResumeWindowHours] = value.coerceIn(1, 168) }

    suspend fun setLocalPrefs(prefs: LocalPrefs) =
        context.dataStore.edit {
            it[Keys.localIntelligence] = LocalPrefsCodec.encode(prefs)
        }

    suspend fun setLocalEngineRecords(records: Map<String, InstallRecord>) =
        context.dataStore.edit {
            it[Keys.localEngineRecords] = InstallRecordCodec.encode(records)
        }

    /**
     * Independent reset of local intelligence only: back to
     * cloud-powered, everything optional off, test records cleared.
     * Tasks, memory, keys and other settings are untouched.
     */
    suspend fun resetLocalIntelligence() =
        context.dataStore.edit {
            it.remove(Keys.localIntelligence)
            it.remove(Keys.localEngineRecords)
        }

    /** Privacy wipe: reset every setting incl. workspace pointer. */
    suspend fun clearAll() = context.dataStore.edit { it.clear() }

    suspend fun setOverlayPosition(edge: String, yFraction: Float) =
        context.dataStore.edit {
            it[Keys.overlayEdge] = edge
            it[Keys.overlayYFraction] = yFraction
        }
}
