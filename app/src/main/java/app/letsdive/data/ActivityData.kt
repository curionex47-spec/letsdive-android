package app.letsdive.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import app.letsdive.core.workflow.ActivityEvent
import app.letsdive.core.workflow.ActivityKind
import app.letsdive.core.workflow.TodoEngine
import app.letsdive.core.workflow.TodoItem
import kotlinx.coroutines.flow.Flow

/** Room v9 (Phase D): activity events, persistent todo, skill invocations. */
@Entity(tableName = "activity_events")
data class ActivityEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskId: String,
    val kind: String,
    val title: String,
    val detail: String,
    val skillId: String,
    val providerId: String,
    val atMillis: Long,
    val success: Boolean?,
)

@Entity(tableName = "task_todos")
data class TaskTodoEntity(
    @PrimaryKey val taskId: String,
    val todoEncoded: String,
    val workflowState: String,
    val updatedAtMillis: Long,
)

@Entity(tableName = "skill_invocations")
data class SkillInvocationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskId: String,
    val invocationId: String,
    val skillId: String,
    val skillVersion: String,
    val state: String,
    val startedAtMillis: Long,
    val endedAtMillis: Long,
    val evidence: String,
    val error: String,
)

@Dao
interface ActivityDao {
    @Insert suspend fun insertEvent(e: ActivityEventEntity): Long
    @Query("SELECT * FROM activity_events ORDER BY atMillis DESC LIMIT :limit")
    fun observeRecent(limit: Int = 300): Flow<List<ActivityEventEntity>>
    @Query("SELECT * FROM activity_events WHERE taskId = :taskId ORDER BY atMillis ASC")
    fun observeForTask(taskId: String): Flow<List<ActivityEventEntity>>
    @Query("DELETE FROM activity_events WHERE atMillis < :cutoff AND kind NOT IN ('TASK_COMPLETED','TASK_BLOCKED')")
    suspend fun pruneOlderThan(cutoff: Long)
    @Query("DELETE FROM activity_events WHERE taskId = :taskId")
    suspend fun deleteForTask(taskId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTodo(t: TaskTodoEntity)
    @Query("SELECT * FROM task_todos WHERE taskId = :taskId")
    suspend fun todo(taskId: String): TaskTodoEntity?
    @Query("SELECT * FROM task_todos ORDER BY updatedAtMillis DESC LIMIT 1")
    fun observeLatestTodo(): Flow<TaskTodoEntity?>

    @Insert suspend fun insertInvocation(i: SkillInvocationEntity): Long
    @Query("SELECT * FROM skill_invocations WHERE taskId = :taskId ORDER BY startedAtMillis ASC")
    fun observeInvocations(taskId: String): Flow<List<SkillInvocationEntity>>
}

fun ActivityEventEntity.toDomain() = ActivityEvent(
    id, taskId,
    runCatching { ActivityKind.valueOf(kind) }.getOrDefault(ActivityKind.NOTE),
    title, detail, skillId, providerId, atMillis, success,
)

class ActivityRepository(private val dao: ActivityDao) {
    fun observeRecent(): Flow<List<ActivityEventEntity>> = dao.observeRecent()
    fun observeForTask(taskId: String) = dao.observeForTask(taskId)
    fun observeLatestTodo() = dao.observeLatestTodo()

    suspend fun record(event: ActivityEvent) {
        val e = event.redacted()
        dao.insertEvent(
            ActivityEventEntity(
                taskId = e.taskId, kind = e.kind.name, title = e.title,
                detail = e.detail, skillId = e.skillId, providerId = e.providerId,
                atMillis = e.atMillis, success = e.success,
            ),
        )
    }

    suspend fun saveTodo(taskId: String, items: List<TodoItem>, state: String) {
        dao.upsertTodo(
            TaskTodoEntity(taskId, TodoEngine.encode(items), state,
                System.currentTimeMillis()),
        )
    }

    suspend fun loadTodo(taskId: String): List<TodoItem> =
        dao.todo(taskId)?.let { TodoEngine.decode(it.todoEncoded) } ?: emptyList()

    suspend fun recordInvocation(
        taskId: String, invocationId: String, skillId: String, version: String,
        state: String, evidence: String = "", error: String = "",
    ) {
        val now = System.currentTimeMillis()
        dao.insertInvocation(
            SkillInvocationEntity(
                taskId = taskId, invocationId = invocationId, skillId = skillId,
                skillVersion = version, state = state, startedAtMillis = now,
                endedAtMillis = now, evidence = evidence.take(500), error = error.take(500),
            ),
        )
    }

    suspend fun prune(retentionDays: Int) {
        val cutoff = app.letsdive.core.workflow.ActivityExport
            .retentionCutoff(System.currentTimeMillis(), retentionDays)
        if (cutoff > 0) dao.pruneOlderThan(cutoff)
    }
}

val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `activity_events` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`taskId` TEXT NOT NULL, `kind` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                "`detail` TEXT NOT NULL, `skillId` TEXT NOT NULL, `providerId` TEXT NOT NULL, " +
                "`atMillis` INTEGER NOT NULL, `success` INTEGER)",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `task_todos` (`taskId` TEXT NOT NULL, " +
                "`todoEncoded` TEXT NOT NULL, `workflowState` TEXT NOT NULL, " +
                "`updatedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`taskId`))",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `skill_invocations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`taskId` TEXT NOT NULL, `invocationId` TEXT NOT NULL, `skillId` TEXT NOT NULL, " +
                "`skillVersion` TEXT NOT NULL, `state` TEXT NOT NULL, " +
                "`startedAtMillis` INTEGER NOT NULL, `endedAtMillis` INTEGER NOT NULL, " +
                "`evidence` TEXT NOT NULL, `error` TEXT NOT NULL)",
        )
    }
}
