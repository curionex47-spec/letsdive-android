package app.letsdive.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.letsdive.domain.AttachmentRef
import app.letsdive.domain.TaskItem
import app.letsdive.domain.TaskStatus
import kotlinx.coroutines.flow.Flow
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
    /** Spec §9.1: Silent mode is the default. Voice is not implemented yet. */
    val silentMode: Boolean = true,
    /** Spec §3: reduced motion replaces non-essential animation. */
    val reducedMotion: Boolean = false,
)

private val Context.dataStore by preferencesDataStore(name = "letsdive_settings")

/** Small typed settings in DataStore; structured records live in Room. */
class SettingsRepository(private val context: Context) {
    private object Keys {
        val onboardingComplete = booleanPreferencesKey("onboarding_complete")
        val themeChoice = stringPreferencesKey("theme_choice")
        val zeroSpend = booleanPreferencesKey("zero_spend_enabled")
        val silentMode = booleanPreferencesKey("silent_mode")
        val reducedMotion = booleanPreferencesKey("reduced_motion")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        AppSettings(
            onboardingComplete = prefs[Keys.onboardingComplete] ?: false,
            themeChoice = runCatching {
                ThemeChoice.valueOf(prefs[Keys.themeChoice] ?: ThemeChoice.SYSTEM.name)
            }.getOrDefault(ThemeChoice.SYSTEM),
            zeroSpendEnabled = prefs[Keys.zeroSpend] ?: true,
            silentMode = prefs[Keys.silentMode] ?: true,
            reducedMotion = prefs[Keys.reducedMotion] ?: false,
        )
    }

    suspend fun setOnboardingComplete(value: Boolean) =
        context.dataStore.edit { it[Keys.onboardingComplete] = value }

    suspend fun setThemeChoice(value: ThemeChoice) =
        context.dataStore.edit { it[Keys.themeChoice] = value.name }

    suspend fun setZeroSpend(value: Boolean) =
        context.dataStore.edit { it[Keys.zeroSpend] = value }

    suspend fun setSilentMode(value: Boolean) =
        context.dataStore.edit { it[Keys.silentMode] = value }

    suspend fun setReducedMotion(value: Boolean) =
        context.dataStore.edit { it[Keys.reducedMotion] = value }
}
