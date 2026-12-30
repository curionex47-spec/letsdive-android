package app.letsdive.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import app.letsdive.domain.AttachmentRef
import app.letsdive.domain.TaskItem
import app.letsdive.domain.TaskStatus
import kotlinx.coroutines.flow.Flow

/**
 * Local persistence choice (Phase 1): Room/SQLite for tasks, as directed by
 * spec §7.3, because tasks are structured, queryable records that must
 * survive process death and later grow stages/checkpoints/action journal
 * tables. DataStore is used only for small typed settings (see
 * [SettingsRepository]). Attachments are stored as a compact, versioned
 * text encoding in this phase; they become their own table when the file
 * workspace lands (Phase 6).
 */
@Entity(tableName = "tasks")
data class TaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val objective: String,
    val status: String,
    /** Encoded by [AttachmentCodec]; empty string = no attachments. */
    val attachmentsEncoded: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val statusReason: String? = null,
    val resultSummary: String? = null,
    /** Phase 13 talking-session id; null for pre-session tasks. */
    val sessionId: String? = null,
)

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks ORDER BY updatedAtMillis DESC")
    fun observeAll(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE id = :id")
    fun observeById(id: Long): Flow<TaskEntity?>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(task: TaskEntity): Long

    @Update
    suspend fun update(task: TaskEntity)

    @Query("DELETE FROM tasks WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Database(entities = [TaskEntity::class, ActionJournalEntity::class, MetricSampleEntity::class, ScreenPatternEntity::class, QuotaLedgerEntity::class, ProviderHealthEntity::class, MemoryEntryEntity::class, TaskCheckpointEntity::class, SourceLedgerEntity::class, ProviderHandoffEntity::class, ProjectEntity::class, ProjectWorkEntity::class, ProjectEventEntity::class, ProjectSubmissionEntity::class, SkillEntity::class, AdapterEntity::class, ActivityEventEntity::class, TaskTodoEntity::class, SkillInvocationEntity::class], version = 11, exportSchema = true)
abstract class LetsdiveDatabase : RoomDatabase() {
    abstract fun taskDao(): TaskDao
    abstract fun actionJournalDao(): ActionJournalDao
    abstract fun observationDao(): ObservationDao
    abstract fun providerDao(): ProviderDao
    abstract fun memoryDao(): MemoryDao
    abstract fun projectDao(): ProjectDao
    abstract fun skillDao(): SkillDao
    abstract fun activityDao(): ActivityDao

    companion object {
        @Volatile private var instance: LetsdiveDatabase? = null

        fun get(context: Context): LetsdiveDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                LetsdiveDatabase::class.java,
                "letsdive.db",
            ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11).build().also { instance = it }
        }
    }
}

fun TaskEntity.toDomain(): TaskItem = TaskItem(
    id = id,
    title = title,
    objective = objective,
    status = runCatching { TaskStatus.valueOf(status) }.getOrDefault(TaskStatus.DRAFT),
    attachments = AttachmentCodec.decode(attachmentsEncoded),
    createdAtMillis = createdAtMillis,
    updatedAtMillis = updatedAtMillis,
    statusReason = statusReason,
    resultSummary = resultSummary,
    sessionId = sessionId,
)

/**
 * Lossless, delimiter-safe encoding for attachment references.
 * Fields are length-prefixed so names containing separators round-trip.
 * Pure Kotlin so it is unit-tested on the JVM.
 */
object AttachmentCodec {
    fun encode(attachments: List<AttachmentRef>): String =
        attachments.joinToString(separator = "") { a ->
            listOf(a.uri, a.displayName, a.mimeType ?: "", a.sizeBytes?.toString() ?: "")
                .joinToString(separator = "") { field -> "${field.length}:$field" }
        }

    fun decode(encoded: String): List<AttachmentRef> {
        if (encoded.isBlank()) return emptyList()
        val result = mutableListOf<AttachmentRef>()
        var i = 0
        while (i < encoded.length) {
            val fields = mutableListOf<String>()
            while (fields.size < 4) {
                val colon = encoded.indexOf(':', i)
                if (colon < 0) return result
                val len = encoded.substring(i, colon).toIntOrNull() ?: return result
                if (len < 0 || len > 100_000) return result
                val start = colon + 1
                if (start + len > encoded.length) return result
                fields += encoded.substring(start, start + len)
                i = start + len
            }
            result += AttachmentRef(
                uri = fields[0],
                displayName = fields[1],
                mimeType = fields[2].ifEmpty { null },
                sizeBytes = fields[3].toLongOrNull(),
            )
        }
        return result
    }
}

/** Phase 10: task reason/result so "not started" always explains itself. */
val MIGRATION_7_8 = object : androidx.room.migration.Migration(7, 8) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE tasks ADD COLUMN statusReason TEXT")
        db.execSQL("ALTER TABLE tasks ADD COLUMN resultSummary TEXT")
    }
}

/**
 * Phase 13: talking sessions. Additive only — existing tasks keep
 * sessionId NULL and are grouped by time proximity in the UI, so
 * update-in-place loses nothing.
 */
val MIGRATION_9_10 = object : androidx.room.migration.Migration(9, 10) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE tasks ADD COLUMN sessionId TEXT")
    }
}

/**
 * v1.5.1: learned per-key rate limits on provider_health.
 * Additive nullable columns only — update-in-place loses nothing.
 */
val MIGRATION_10_11 = object : androidx.room.migration.Migration(10, 11) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE provider_health ADD COLUMN learnedRpm INTEGER")
        db.execSQL("ALTER TABLE provider_health ADD COLUMN learnedRpd INTEGER")
        db.execSQL("ALTER TABLE provider_health ADD COLUMN limitResetAtMillis INTEGER")
        db.execSQL("ALTER TABLE provider_health ADD COLUMN remainingRequests INTEGER")
    }
}
