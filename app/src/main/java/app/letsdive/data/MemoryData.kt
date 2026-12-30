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
import app.letsdive.core.memory.AgentCheckpoint
import app.letsdive.core.memory.BackupArchive
import app.letsdive.core.memory.ContextAssembler
import app.letsdive.core.memory.HandoffGenerator
import app.letsdive.core.memory.MemoryEntry
import app.letsdive.core.memory.MemoryKind
import app.letsdive.core.memory.MemoryRedactor
import app.letsdive.core.memory.MemorySearch
import app.letsdive.core.provider.ChatJson
import app.letsdive.core.provider.JsonParser
import kotlinx.coroutines.flow.Flow

/**
 * Phase 6 persistence (spec §7.3/§7.4): memory entries, agent checkpoints,
 * source ledger, provider handoffs and projects in Room. Secrets are
 * scrubbed before insert and never stored here; API keys stay in the
 * Keystore-backed store. Search is the documented LIKE-fallback: SQL LIKE
 * narrows, [MemorySearch] ranks (see docs/DATA_AND_MEMORY.md).
 */

@Entity(tableName = "memory_entries", indices = [Index(value = ["kind"]), Index(value = ["updatedAtMillis"])])
data class MemoryEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: String,
    val title: String,
    val body: String,
    val project: String,
    val provenance: String,
    val confidence: Float,
    val userConfirmed: Boolean,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

@Entity(tableName = "task_checkpoints", indices = [Index(value = ["updatedAtMillis"])])
data class TaskCheckpointEntity(
    @PrimaryKey val runId: String,
    val task: String,
    val status: String,
    val step: Int,
    /** History lines joined by \n, redacted and bounded before storage. */
    val historyEncoded: String,
    val providerId: String,
    val modelId: String,
    val checksum: String,
    val updatedAtMillis: Long,
)

@Entity(tableName = "source_ledger", indices = [Index(value = ["accessedAtMillis"])])
data class SourceLedgerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val title: String,
    val publisher: String,
    val claim: String,
    val confidence: Float,
    val accessedAtMillis: Long,
)

@Entity(tableName = "provider_handoffs", indices = [Index(value = ["createdAtMillis"])])
data class ProviderHandoffEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val task: String,
    val fromProvider: String,
    val toProvider: String,
    val summary: String,
    val createdAtMillis: Long,
)

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String,
    val status: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

@Dao
interface MemoryDao {
    @Query("SELECT * FROM memory_entries ORDER BY updatedAtMillis DESC")
    fun observeEntries(): Flow<List<MemoryEntryEntity>>

    @Query(
        "SELECT * FROM memory_entries WHERE title LIKE '%' || :q || '%' " +
            "OR body LIKE '%' || :q || '%' OR project LIKE '%' || :q || '%' " +
            "ORDER BY updatedAtMillis DESC LIMIT 200",
    )
    suspend fun likeSearch(q: String): List<MemoryEntryEntity>

    @Query("SELECT * FROM memory_entries ORDER BY updatedAtMillis DESC LIMIT 500")
    suspend fun recentEntries(): List<MemoryEntryEntity>

    @Insert
    suspend fun insertEntry(entry: MemoryEntryEntity): Long

    @Update
    suspend fun updateEntry(entry: MemoryEntryEntity)

    @Query("DELETE FROM memory_entries WHERE id = :id")
    suspend fun deleteEntry(id: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCheckpoint(cp: TaskCheckpointEntity)

    @Query("SELECT * FROM task_checkpoints ORDER BY updatedAtMillis DESC LIMIT 20")
    fun observeCheckpoints(): Flow<List<TaskCheckpointEntity>>

    @Query("SELECT * FROM task_checkpoints ORDER BY updatedAtMillis DESC LIMIT 1")
    suspend fun latestCheckpoint(): TaskCheckpointEntity?

    @Query("DELETE FROM task_checkpoints WHERE runId = :runId")
    suspend fun deleteCheckpoint(runId: String)

    @Insert
    suspend fun insertSource(source: SourceLedgerEntity): Long

    @Query("SELECT * FROM source_ledger ORDER BY accessedAtMillis DESC LIMIT 200")
    suspend fun sources(): List<SourceLedgerEntity>

    @Insert
    suspend fun insertHandoff(handoff: ProviderHandoffEntity): Long

    @Query("SELECT * FROM provider_handoffs ORDER BY createdAtMillis DESC LIMIT 50")
    fun observeHandoffs(): Flow<List<ProviderHandoffEntity>>

    @Insert
    suspend fun insertProject(project: ProjectEntity): Long

    @Query("SELECT * FROM projects ORDER BY updatedAtMillis DESC")
    fun observeProjects(): Flow<List<ProjectEntity>>
}

fun MemoryEntryEntity.toDomain(): MemoryEntry = MemoryEntry(
    id = id,
    kind = runCatching { MemoryKind.valueOf(kind) }.getOrDefault(MemoryKind.SEMANTIC),
    title = title, body = body, project = project, provenance = provenance,
    confidence = confidence, userConfirmed = userConfirmed,
    createdAtMillis = createdAtMillis, updatedAtMillis = updatedAtMillis,
)

fun TaskCheckpointEntity.toDomain(): AgentCheckpoint = AgentCheckpoint(
    runId = runId, task = task, status = status, step = step,
    history = if (historyEncoded.isBlank()) emptyList()
    else historyEncoded.split('\n'),
    providerId = providerId, modelId = modelId, updatedAtMillis = updatedAtMillis,
)

class MemoryRepository(private val dao: MemoryDao) {

    fun observeEntries(): Flow<List<MemoryEntryEntity>> = dao.observeEntries()
    fun observeCheckpoints(): Flow<List<TaskCheckpointEntity>> = dao.observeCheckpoints()
    fun observeHandoffs(): Flow<List<ProviderHandoffEntity>> = dao.observeHandoffs()
    fun observeProjects(): Flow<List<ProjectEntity>> = dao.observeProjects()

    suspend fun saveEntry(entry: MemoryEntry): Long {
        val clean = MemoryRedactor.sanitise(entry)
        val now = System.currentTimeMillis()
        return if (clean.id == 0L) {
            dao.insertEntry(
                MemoryEntryEntity(
                    kind = clean.kind.name, title = clean.title, body = clean.body,
                    project = clean.project, provenance = clean.provenance,
                    confidence = clean.confidence.coerceIn(0f, 1f),
                    userConfirmed = clean.userConfirmed,
                    createdAtMillis = if (clean.createdAtMillis > 0) clean.createdAtMillis else now,
                    updatedAtMillis = now,
                ),
            )
        } else {
            dao.updateEntry(
                MemoryEntryEntity(
                    id = clean.id, kind = clean.kind.name, title = clean.title,
                    body = clean.body, project = clean.project,
                    provenance = clean.provenance,
                    confidence = clean.confidence.coerceIn(0f, 1f),
                    userConfirmed = clean.userConfirmed,
                    createdAtMillis = clean.createdAtMillis, updatedAtMillis = now,
                ),
            )
            clean.id
        }
    }

    suspend fun deleteEntry(id: Long) = dao.deleteEntry(id)

    /** LIKE narrows per token; pure ranker orders. Falls back to recent. */
    suspend fun search(query: String): List<MemoryEntry> {
        val all = dao.recentEntries().map { it.toDomain() }
        return MemorySearch.search(query, all)
    }

    suspend fun contextForTask(task: String): String =
        ContextAssembler.assemble(task, dao.recentEntries().map { it.toDomain() })

    suspend fun saveCheckpoint(cp: AgentCheckpoint) {
        val bounded = cp.copy(
            task = MemoryRedactor.scrub(cp.task).take(500),
            history = cp.history.takeLast(40)
                .map { MemoryRedactor.scrub(it).replace('\n', ' ').take(240) },
        )
        dao.upsertCheckpoint(
            TaskCheckpointEntity(
                runId = bounded.runId, task = bounded.task, status = bounded.status,
                step = bounded.step, historyEncoded = bounded.history.joinToString("\n"),
                providerId = bounded.providerId, modelId = bounded.modelId,
                checksum = bounded.checksum, updatedAtMillis = bounded.updatedAtMillis,
            ),
        )
    }

    suspend fun latestCheckpoint(): AgentCheckpoint? =
        dao.latestCheckpoint()?.toDomain()

    suspend fun deleteCheckpoint(runId: String) = dao.deleteCheckpoint(runId)

    suspend fun recordSource(url: String, title: String, claim: String) {
        dao.insertSource(
            SourceLedgerEntity(
                url = MemoryRedactor.scrub(url).take(500),
                title = MemoryRedactor.scrub(title).take(200),
                publisher = "", claim = MemoryRedactor.scrub(claim).take(500),
                confidence = 0.5f, accessedAtMillis = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun generateHandoff(
        task: String, fromProvider: String, toProvider: String,
        history: List<String>,
    ): String {
        val summary = HandoffGenerator.generate(
            task, fromProvider, toProvider, history,
            dao.recentEntries().map { it.toDomain() },
            emptyList(), System.currentTimeMillis(),
        )
        dao.insertHandoff(
            ProviderHandoffEntity(
                task = MemoryRedactor.scrub(task).take(500),
                fromProvider = fromProvider, toProvider = toProvider,
                summary = summary, createdAtMillis = System.currentTimeMillis(),
            ),
        )
        return summary
    }

    suspend fun addProject(name: String, description: String) {
        val now = System.currentTimeMillis()
        dao.insertProject(
            ProjectEntity(
                name = MemoryRedactor.scrub(name).take(120),
                description = MemoryRedactor.scrub(description).take(500),
                status = "ACTIVE", createdAtMillis = now, updatedAtMillis = now,
            ),
        )
    }

    /**
     * Backup payload: user-readable markdown + machine-readable JSON for
     * restore. No secrets, no API keys, no settings credentials — ever.
     */
    suspend fun exportFiles(tasksMarkdown: String): Map<String, String> {
        val entries = dao.recentEntries().map { it.toDomain() }
        val checkpoints = dao.latestCheckpoint()?.toDomain()
        val sources = dao.sources()
        val memoryJson = buildString {
            append('[')
            entries.forEachIndexed { i, e ->
                if (i > 0) append(',')
                append("{\"kind\":").append(ChatJson.quote(e.kind.name))
                append(",\"title\":").append(ChatJson.quote(e.title))
                append(",\"body\":").append(ChatJson.quote(e.body))
                append(",\"project\":").append(ChatJson.quote(e.project))
                append(",\"provenance\":").append(ChatJson.quote(e.provenance))
                append(",\"confidence\":").append(e.confidence)
                append(",\"confirmed\":").append(e.userConfirmed)
                append(",\"createdAt\":").append(e.createdAtMillis)
                append('}')
            }
            append(']')
        }
        val memoryMd = buildString {
            append("# LETSDIVE memory export\n\n")
            entries.forEach { e ->
                append("## ").append(e.title).append("\n")
                append("- kind: ").append(e.kind.name.lowercase())
                append(" · source: ").append(e.provenance)
                append(if (e.userConfirmed) " · owner-confirmed\n" else " · inferred\n")
                if (e.project.isNotBlank()) append("- project: ").append(e.project).append('\n')
                append('\n').append(e.body).append("\n\n")
            }
        }
        val sourcesMd = buildString {
            append("# Source ledger\n\n")
            sources.forEach { s ->
                append("- ").append(s.title).append(" — ").append(s.url)
                append(" (accessed ").append(s.accessedAtMillis).append(")\n")
                if (s.claim.isNotBlank()) append("  claim: ").append(s.claim).append('\n')
            }
        }
        val checkpointMd = checkpoints?.let { cp ->
            "# Latest agent checkpoint\n\nTask: ${cp.task}\nStatus: ${cp.status}\n" +
                "Step: ${cp.step}\nProvider: ${cp.providerId}/${cp.modelId}\n" +
                "Checksum: ${cp.checksum}\n\n" +
                cp.history.joinToString("\n") { "- $it" } + "\n"
        } ?: "# Latest agent checkpoint\n\nNone.\n"
        return mapOf(
            "01_MEMORY/memory.md" to memoryMd,
            "01_MEMORY/memory.json" to memoryJson,
            "03_TASKS/tasks.md" to tasksMarkdown,
            "03_TASKS/checkpoints/latest.md" to checkpointMd,
            "07_KNOWLEDGE/references/sources.md" to sourcesMd,
            "README.md" to "# LETSDIVE backup\n\nRestore via Memory screen. " +
                "Contains no API keys or secrets. Verify manifest.json checksums.\n",
        )
    }

    suspend fun createBackup(tasksMarkdown: String): ByteArray =
        BackupArchive.create(exportFiles(tasksMarkdown), System.currentTimeMillis())

    /** Applies a verified backup's memory.json. Returns imported count. */
    suspend fun restoreFrom(files: Map<String, String>): Int {
        val raw = files["01_MEMORY/memory.json"] ?: return 0
        val parsed = runCatching { JsonParser(raw).parseValue() }.getOrNull()
            as? List<*> ?: return 0
        var count = 0
        for (item in parsed) {
            val m = item as? Map<*, *> ?: continue
            val title = m["title"] as? String ?: continue
            val body = m["body"] as? String ?: continue
            saveEntry(
                MemoryEntry(
                    kind = runCatching {
                        MemoryKind.valueOf(m["kind"] as? String ?: "SEMANTIC")
                    }.getOrDefault(MemoryKind.SEMANTIC),
                    title = title, body = body,
                    project = m["project"] as? String ?: "",
                    provenance = (m["provenance"] as? String ?: "import") + " (restored)",
                    confidence = ((m["confidence"] as? Number)?.toFloat() ?: 0.5f).coerceIn(0f, 0.9f),
                    // A backup file cannot confirm its own contents:
                    // restored entries are unconfirmed until the
                    // owner reviews them in Memory.
                    userConfirmed = false,
                    createdAtMillis = (m["createdAt"] as? Number)?.toLong() ?: 0,
                ),
            )
            count++
        }
        return count
    }
}

val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `memory_entries` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`kind` TEXT NOT NULL, `title` TEXT NOT NULL, `body` TEXT NOT NULL, " +
                "`project` TEXT NOT NULL, `provenance` TEXT NOT NULL, `confidence` REAL NOT NULL, " +
                "`userConfirmed` INTEGER NOT NULL, `createdAtMillis` INTEGER NOT NULL, " +
                "`updatedAtMillis` INTEGER NOT NULL)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_memory_entries_kind` ON `memory_entries` (`kind`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_memory_entries_updatedAtMillis` ON `memory_entries` (`updatedAtMillis`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `task_checkpoints` (`runId` TEXT NOT NULL, `task` TEXT NOT NULL, " +
                "`status` TEXT NOT NULL, `step` INTEGER NOT NULL, `historyEncoded` TEXT NOT NULL, " +
                "`providerId` TEXT NOT NULL, `modelId` TEXT NOT NULL, `checksum` TEXT NOT NULL, " +
                "`updatedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`runId`))",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_task_checkpoints_updatedAtMillis` ON `task_checkpoints` (`updatedAtMillis`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `source_ledger` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`url` TEXT NOT NULL, `title` TEXT NOT NULL, `publisher` TEXT NOT NULL, " +
                "`claim` TEXT NOT NULL, `confidence` REAL NOT NULL, `accessedAtMillis` INTEGER NOT NULL)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_source_ledger_accessedAtMillis` ON `source_ledger` (`accessedAtMillis`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `provider_handoffs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`task` TEXT NOT NULL, `fromProvider` TEXT NOT NULL, `toProvider` TEXT NOT NULL, " +
                "`summary` TEXT NOT NULL, `createdAtMillis` INTEGER NOT NULL)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_provider_handoffs_createdAtMillis` ON `provider_handoffs` (`createdAtMillis`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `projects` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL, `description` TEXT NOT NULL, `status` TEXT NOT NULL, " +
                "`createdAtMillis` INTEGER NOT NULL, `updatedAtMillis` INTEGER NOT NULL)",
        )
    }
}
