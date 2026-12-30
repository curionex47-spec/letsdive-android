package app.letsdive.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import app.letsdive.core.automation.JournalRecord
import app.letsdive.core.automation.JournalStore
import kotlinx.coroutines.flow.Flow

/**
 * Persisted action journal (spec §4.5, Phase 3 exit criterion: action
 * history survives process death). Rows are redacted by construction —
 * [JournalRecord] has no field that can hold a text payload or password
 * contents.
 */
@Entity(
    tableName = "action_journal",
    indices = [Index(value = ["createdAtMillis"]), Index(value = ["actionId"], unique = true)],
)
data class ActionJournalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val actionId: String,
    val taskRef: String?,
    val verb: String,
    val kind: String,
    val risk: String,
    val state: String,
    val targetPackage: String?,
    val selectorStrategy: String,
    val selectorSummary: String,
    val intendedResult: String,
    val verification: String,
    val outcome: String,
    val retryCount: Int,
    val approvalRequired: Boolean,
    val approvalGranted: Boolean?,
    val detail: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

@Dao
interface ActionJournalDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entry: ActionJournalEntity): Long

    @Update
    suspend fun update(entry: ActionJournalEntity)

    @Query("SELECT * FROM action_journal WHERE actionId = :actionId LIMIT 1")
    suspend fun byActionId(actionId: String): ActionJournalEntity?

    @Query("SELECT * FROM action_journal ORDER BY createdAtMillis DESC LIMIT :limit")
    fun observeRecent(limit: Int = 50): Flow<List<ActionJournalEntity>>

    @Query("DELETE FROM action_journal")
    suspend fun deleteAll()
}

fun JournalRecord.toEntity(existingId: Long = 0): ActionJournalEntity = ActionJournalEntity(
    id = existingId,
    actionId = actionId, taskRef = taskRef, verb = verb, kind = kind,
    risk = risk, state = state, targetPackage = targetPackage,
    selectorStrategy = selectorStrategy, selectorSummary = selectorSummary,
    intendedResult = intendedResult, verification = verification,
    outcome = outcome, retryCount = retryCount,
    approvalRequired = approvalRequired, approvalGranted = approvalGranted,
    detail = detail, createdAtMillis = createdAtMillis,
    updatedAtMillis = updatedAtMillis,
)

/** Room-backed [JournalStore] for the automation engine. */
class RoomJournalStore(private val dao: ActionJournalDao) : JournalStore {
    override suspend fun insert(record: JournalRecord) {
        dao.insert(record.toEntity())
    }

    override suspend fun update(record: JournalRecord) {
        val existing = dao.byActionId(record.actionId)
        if (existing == null) {
            dao.insert(record.toEntity())
        } else {
            dao.update(record.toEntity(existing.id))
        }
    }
}

class ActionJournalRepository(private val dao: ActionJournalDao) {
    fun observeRecent(limit: Int = 50): Flow<List<ActionJournalEntity>> =
        dao.observeRecent(limit)

    suspend fun clear() = dao.deleteAll()
}

/** v1 (tasks only) -> v2 (+ action_journal). Additive; tasks untouched. */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `action_journal` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `actionId` TEXT NOT NULL,
                `taskRef` TEXT,
                `verb` TEXT NOT NULL,
                `kind` TEXT NOT NULL,
                `risk` TEXT NOT NULL,
                `state` TEXT NOT NULL,
                `targetPackage` TEXT,
                `selectorStrategy` TEXT NOT NULL,
                `selectorSummary` TEXT NOT NULL,
                `intendedResult` TEXT NOT NULL,
                `verification` TEXT NOT NULL,
                `outcome` TEXT NOT NULL,
                `retryCount` INTEGER NOT NULL,
                `approvalRequired` INTEGER NOT NULL,
                `approvalGranted` INTEGER,
                `detail` TEXT NOT NULL,
                `createdAtMillis` INTEGER NOT NULL,
                `updatedAtMillis` INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_action_journal_createdAtMillis` " +
                "ON `action_journal` (`createdAtMillis`)",
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_action_journal_actionId` " +
                "ON `action_journal` (`actionId`)",
        )
    }
}
