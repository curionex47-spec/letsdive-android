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
import app.letsdive.core.idempotency.AttemptOutcome
import app.letsdive.core.memory.MemoryRedactor
import app.letsdive.core.project.AcceptanceCriterion
import app.letsdive.core.project.AttachmentInput
import app.letsdive.core.project.CriteriaBuilder
import app.letsdive.core.project.InspectionState
import app.letsdive.core.project.InventoriedAttachment
import app.letsdive.core.project.PlannerSource
import app.letsdive.core.project.ProjectAssignment
import app.letsdive.core.project.ProjectState
import app.letsdive.core.project.QaEvaluator
import app.letsdive.core.project.ResearchPlan
import kotlinx.coroutines.flow.Flow

/**
 * Phase 7 persistence (spec §6.1: every transition persisted/auditable).
 * Room v6 additive MIGRATION_5_6: project_work, project_events (audit),
 * project_submissions (idempotency keys survive process death).
 * All free text is redacted before storage; no API keys ever land here.
 */

@Entity(tableName = "project_work", indices = [Index(value = ["updatedAtMillis"])])
data class ProjectWorkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val goal: String,
    val state: String,
    val pausedFrom: String?,
    val context: String,
    /** Lines: name|mime|size|state|reason|uri (escaped). */
    val attachmentsEncoded: String,
    val extractedContext: String,
    val researchSource: String?,
    val researchQuestionsEncoded: String,
    val researchNotes: String,
    val criteriaEncoded: String,
    val workPackageVersion: Int,
    val resultText: String,
    val correctionsUsed: Int,
    val manualQaApproved: Boolean,
    val reportMarkdown: String,
    val blocker: String,
    val stageLogEncoded: String,
    val lastProgressAtMillis: Long,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

@Entity(
    tableName = "project_events",
    indices = [Index(value = ["projectId"]), Index(value = ["createdAtMillis"])],
)
data class ProjectEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val message: String,
    val createdAtMillis: Long,
)

@Entity(tableName = "project_submissions")
data class ProjectSubmissionEntity(
    @PrimaryKey val idempotencyKey: String,
    val outcome: String,
    val detail: String,
    val updatedAtMillis: Long,
)

@Dao
interface ProjectDao {
    @Query("SELECT * FROM project_work ORDER BY updatedAtMillis DESC")
    fun observeAll(): Flow<List<ProjectWorkEntity>>

    @Query("SELECT * FROM project_work WHERE id = :id")
    suspend fun byId(id: Long): ProjectWorkEntity?

    @Insert
    suspend fun insert(work: ProjectWorkEntity): Long

    @Update
    suspend fun update(work: ProjectWorkEntity)

    @Query("DELETE FROM project_work WHERE id = :id")
    suspend fun delete(id: Long)

    @Insert
    suspend fun insertEvent(event: ProjectEventEntity)

    @Query(
        "SELECT * FROM project_events WHERE projectId = :projectId " +
            "ORDER BY createdAtMillis ASC LIMIT 300",
    )
    fun observeEvents(projectId: Long): Flow<List<ProjectEventEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSubmission(submission: ProjectSubmissionEntity)

    @Query("SELECT * FROM project_submissions WHERE idempotencyKey = :key")
    suspend fun submission(key: String): ProjectSubmissionEntity?
}

private fun esc(s: String) = s.replace("\\", "\\\\").replace("\n", "\\n").replace("|", "\\p")
private fun unesc(s: String) = s.replace("\\p", "|").replace("\\n", "\n").replace("\\\\", "\\")

fun ProjectAssignment.toEntity(createdAtMillis: Long): ProjectWorkEntity {
    val now = System.currentTimeMillis()
    return ProjectWorkEntity(
        id = id,
        title = MemoryRedactor.scrub(title).take(160),
        goal = MemoryRedactor.scrub(goal).take(4000),
        state = state.name,
        pausedFrom = pausedFrom?.name,
        context = MemoryRedactor.scrub(context).take(8000),
        attachmentsEncoded = attachments.joinToString("\n") { a ->
            listOf(
                esc(a.input.displayName), esc(a.input.mimeType ?: ""),
                (a.input.sizeBytes ?: -1).toString(), a.state.name,
                esc(a.reason), esc(a.input.uri), a.extractedChars.toString(),
                esc(a.duplicateOf ?: ""),
            ).joinToString("|")
        },
        extractedContext = MemoryRedactor.scrub(extractedContext).take(60_000),
        researchSource = research?.source?.name,
        researchQuestionsEncoded = research?.questions.orEmpty()
            .joinToString("\n") { esc(it) },
        researchNotes = MemoryRedactor.scrub(researchNotes).take(8000),
        criteriaEncoded = criteria?.let { CriteriaBuilder.encode(it) } ?: "",
        workPackageVersion = workPackageVersion,
        resultText = MemoryRedactor.scrub(resultText).take(60_000),
        correctionsUsed = correctionsUsed,
        manualQaApproved = manualQaApproved,
        reportMarkdown = MemoryRedactor.scrub(reportMarkdown).take(60_000),
        blocker = MemoryRedactor.scrub(blocker).take(1000),
        stageLogEncoded = stageLog.takeLast(200).joinToString("\n") { esc(it) },
        lastProgressAtMillis = lastProgressAtMillis,
        createdAtMillis = if (createdAtMillis > 0) createdAtMillis else now,
        updatedAtMillis = now,
    )
}

fun ProjectWorkEntity.toAssignment(): ProjectAssignment {
    val criteria = criteriaEncoded.takeIf { it.isNotBlank() }
        ?.let { CriteriaBuilder.decode(it) }
    val assignment = ProjectAssignment(
        id = id,
        title = title,
        goal = goal,
        state = runCatching { ProjectState.valueOf(state) }
            .getOrDefault(ProjectState.BLOCKED),
        pausedFrom = pausedFrom?.let {
            runCatching { ProjectState.valueOf(it) }.getOrNull()
        },
        context = context,
        attachments = attachmentsEncoded.lines().filter { it.isNotBlank() }
            .mapNotNull { line ->
                val p = line.split('|')
                if (p.size < 6) null else InventoriedAttachment(
                    input = AttachmentInput(
                        uri = unesc(p[5]), displayName = unesc(p[0]),
                        mimeType = unesc(p[1]).ifEmpty { null },
                        sizeBytes = p[2].toLongOrNull()?.takeIf { it >= 0 },
                    ),
                    state = runCatching { InspectionState.valueOf(p[3]) }
                        .getOrDefault(InspectionState.UNINSPECTED),
                    reason = unesc(p[4]),
                    extractedChars = p.getOrNull(6)?.toIntOrNull() ?: 0,
                    duplicateOf = p.getOrNull(7)?.let { unesc(it) }?.ifEmpty { null },
                )
            },
        extractedContext = extractedContext,
        research = researchSource?.let { source ->
            ResearchPlan(
                questions = researchQuestionsEncoded.lines()
                    .filter { it.isNotBlank() }.map { unesc(it) },
                source = runCatching { PlannerSource.valueOf(source) }
                    .getOrDefault(PlannerSource.OFFLINE_TEMPLATE),
            )
        },
        researchNotes = researchNotes,
        criteria = criteria,
        workPackageVersion = workPackageVersion,
        resultText = resultText,
        correctionsUsed = correctionsUsed,
        manualQaApproved = manualQaApproved,
        reportMarkdown = reportMarkdown,
        blocker = blocker,
        lastProgressAtMillis = lastProgressAtMillis,
        stageLog = stageLogEncoded.lines().filter { it.isNotBlank() }
            .map { unesc(it) }.toMutableList(),
    )
    // QA is deterministic from criteria + result; recompute, never store stale.
    if (criteria != null && resultText.isNotBlank()) {
        assignment.qa = QaEvaluator.evaluate(criteria, resultText)
    }
    return assignment
}

class ProjectRepository(private val dao: ProjectDao) {
    fun observeAll(): Flow<List<ProjectWorkEntity>> = dao.observeAll()
    fun observeEvents(projectId: Long): Flow<List<ProjectEventEntity>> =
        dao.observeEvents(projectId)

    suspend fun create(assignment: ProjectAssignment): Long {
        val id = dao.insert(assignment.toEntity(0).copy(id = 0))
        dao.insertEvent(
            ProjectEventEntity(
                projectId = id,
                message = "Created assignment (RECEIVED).",
                createdAtMillis = System.currentTimeMillis(),
            ),
        )
        return id
    }

    suspend fun load(id: Long): ProjectAssignment? = dao.byId(id)?.toAssignment()

    suspend fun save(assignment: ProjectAssignment) {
        val existing = dao.byId(assignment.id)
        dao.update(assignment.toEntity(existing?.createdAtMillis ?: 0))
    }

    suspend fun event(projectId: Long, message: String) {
        dao.insertEvent(
            ProjectEventEntity(
                projectId = projectId,
                message = MemoryRedactor.scrub(message).take(500),
                createdAtMillis = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun delete(id: Long) = dao.delete(id)

    suspend fun submissionOutcome(key: String): AttemptOutcome? =
        dao.submission(key)?.let {
            runCatching { AttemptOutcome.valueOf(it.outcome) }.getOrNull()
        }

    suspend fun recordSubmission(key: String, outcome: AttemptOutcome, detail: String) {
        dao.upsertSubmission(
            ProjectSubmissionEntity(
                idempotencyKey = key, outcome = outcome.name,
                detail = MemoryRedactor.scrub(detail).take(500),
                updatedAtMillis = System.currentTimeMillis(),
            ),
        )
    }

    /** Owner edits criteria: new version, persisted, audited. */
    suspend fun reviseCriteria(
        assignment: ProjectAssignment,
        edited: List<AcceptanceCriterion>,
        note: String,
    ) {
        val current = assignment.criteria ?: CriteriaBuilder.defaults(assignment.goal)
        assignment.criteria = CriteriaBuilder.revise(current, edited, note)
        assignment.manualQaApproved = false
        save(assignment)
        event(
            assignment.id,
            "Criteria revised to v${assignment.criteria!!.version}: $note",
        )
    }
}

val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `project_work` (`id` INTEGER PRIMARY KEY " +
                "AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `goal` TEXT NOT NULL, " +
                "`state` TEXT NOT NULL, `pausedFrom` TEXT, `context` TEXT NOT NULL, " +
                "`attachmentsEncoded` TEXT NOT NULL, `extractedContext` TEXT NOT NULL, " +
                "`researchSource` TEXT, `researchQuestionsEncoded` TEXT NOT NULL, " +
                "`researchNotes` TEXT NOT NULL, `criteriaEncoded` TEXT NOT NULL, " +
                "`workPackageVersion` INTEGER NOT NULL, `resultText` TEXT NOT NULL, " +
                "`correctionsUsed` INTEGER NOT NULL, `manualQaApproved` INTEGER NOT NULL, " +
                "`reportMarkdown` TEXT NOT NULL, `blocker` TEXT NOT NULL, " +
                "`stageLogEncoded` TEXT NOT NULL, `lastProgressAtMillis` INTEGER NOT NULL, " +
                "`createdAtMillis` INTEGER NOT NULL, `updatedAtMillis` INTEGER NOT NULL)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_project_work_updatedAtMillis` " +
                "ON `project_work` (`updatedAtMillis`)",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `project_events` (`id` INTEGER PRIMARY KEY " +
                "AUTOINCREMENT NOT NULL, `projectId` INTEGER NOT NULL, " +
                "`message` TEXT NOT NULL, `createdAtMillis` INTEGER NOT NULL)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_project_events_projectId` " +
                "ON `project_events` (`projectId`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_project_events_createdAtMillis` " +
                "ON `project_events` (`createdAtMillis`)",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `project_submissions` " +
                "(`idempotencyKey` TEXT NOT NULL, `outcome` TEXT NOT NULL, " +
                "`detail` TEXT NOT NULL, `updatedAtMillis` INTEGER NOT NULL, " +
                "PRIMARY KEY(`idempotencyKey`))",
        )
    }
}
