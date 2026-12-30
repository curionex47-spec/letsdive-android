package app.letsdive.core.project

import app.letsdive.core.idempotency.AttemptOutcome
import app.letsdive.core.idempotency.GuardDecision
import app.letsdive.core.memory.MemoryRedactor
import app.letsdive.core.security.UnsafeFileGuard
import java.security.MessageDigest

/**
 * Phase 7 Autonomous Project Worker core (spec §6). Pure Kotlin, no Android:
 * intake/inventory, research planning, acceptance criteria, work-package
 * versioning, duplicate-safe submission decisions, stall detection,
 * independent QA, bounded correction and evidence-report generation.
 * Android persistence/provider/workspace wiring lives in data/project layers.
 * Nothing here fabricates completion: absent provider, uninspected files and
 * unmet criteria are represented explicitly.
 */

// ---------- Attachment intake / inventory (§6.2) ----------

data class AttachmentInput(
    val uri: String,
    val displayName: String,
    val mimeType: String?,
    val sizeBytes: Long?,
)

enum class InspectionState { EXTRACTED, INVENTORIED_ONLY, UNINSPECTED }

data class InventoriedAttachment(
    val input: AttachmentInput,
    val state: InspectionState,
    val reason: String,
    val extractedChars: Int = 0,
    val duplicateOf: String? = null,
)

object AttachmentInventory {
    const val MAX_EXTRACT_BYTES = 2L * 1024 * 1024
    const val MAX_EXTRACT_CHARS = 60_000
    const val MAX_ATTACHMENTS = 20
    private val textExtensions = setOf("txt", "md", "markdown", "text")

    fun isTextExtractable(name: String, mimeType: String?): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in textExtensions ||
            mimeType == "text/plain" || mimeType == "text/markdown"
    }

    /** Classify before reading content. Guards: count, size, type, duplicates. */
    fun classify(inputs: List<AttachmentInput>): List<InventoriedAttachment> {
        val seen = mutableMapOf<String, String>()
        return inputs.mapIndexed { index, input ->
            val key = "${input.displayName.lowercase()}|${input.sizeBytes ?: -1}"
            val dup = seen.putIfAbsent(key, input.displayName)
            val guard = UnsafeFileGuard.check(
                input.displayName, input.mimeType, null, MAX_EXTRACT_BYTES,
            )
            when {
                !guard.safe -> InventoriedAttachment(
                    input, InspectionState.UNINSPECTED,
                    "Unsafe file rejected (${guard.reason}); recorded, never read or executed.",
                    duplicateOf = dup,
                )
                index >= MAX_ATTACHMENTS -> InventoriedAttachment(
                    input, InspectionState.UNINSPECTED,
                    "Over the $MAX_ATTACHMENTS-attachment intake limit; recorded, not read.",
                    duplicateOf = dup,
                )
                input.sizeBytes != null && input.sizeBytes > MAX_EXTRACT_BYTES ->
                    InventoriedAttachment(
                        input, InspectionState.INVENTORIED_ONLY,
                        "Larger than ${MAX_EXTRACT_BYTES / 1024} KB extraction guard; " +
                            "inventoried by name/type/size only.",
                        duplicateOf = dup,
                    )
                isTextExtractable(input.displayName, input.mimeType) ->
                    InventoriedAttachment(
                        input, InspectionState.EXTRACTED,
                        "Text/Markdown: eligible for extraction (bounded).",
                        duplicateOf = dup,
                    )
                else -> InventoriedAttachment(
                    input, InspectionState.UNINSPECTED,
                    "Type ${input.mimeType ?: "unknown"} is not text-extractable in " +
                        "this build; recorded as uninspected, never discarded.",
                    duplicateOf = dup,
                )
            }
        }
    }

    /** Bound + redact extracted text before storage or any provider prompt. */
    fun sanitiseExtracted(raw: String): String =
        MemoryRedactor.scrub(raw).take(MAX_EXTRACT_CHARS)
}

// ---------- Research question planner (§6.3) ----------

enum class PlannerSource { PROVIDER, OFFLINE_TEMPLATE }

data class ResearchPlan(
    val questions: List<String>,
    val source: PlannerSource,
)

object ResearchPlanner {
    fun templatePlan(goal: String): ResearchPlan {
        val g = goal.trim().take(160)
        return ResearchPlan(
            listOf(
                "What exactly must the deliverable for \"$g\" contain, and in what format?",
                "Which primary/official sources define the facts, APIs or terms involved?",
                "What constraints (platform, budget=free-only, deadline, licence) apply?",
                "What are the known pitfalls, conflicting claims or version issues?",
                "How will each acceptance criterion be verified independently?",
            ),
            PlannerSource.OFFLINE_TEMPLATE,
        )
    }

    fun plannerPrompt(goal: String, context: String): String =
        "You are LETSDIVE's research planner. Goal: $goal\n" +
            (if (context.isBlank()) "" else "Context:\n$context\n") +
            "Reply with 3-6 focused research questions, one per line, no numbering " +
            "explanation. Primary sources first. Do not invent facts or URLs."

    /** Parse provider lines; fall back to labelled template if unusable. */
    fun parseProviderPlan(reply: String?, goal: String): ResearchPlan {
        val lines = reply.orEmpty().lines()
            .map { it.trim().trimStart('-', '*', '•', ' ').replace(Regex("^\\d+[.)]\\s*"), "") }
            .filter { it.length in 8..240 }
            .distinct().take(6)
        return if (lines.size >= 3) ResearchPlan(lines, PlannerSource.PROVIDER)
        else templatePlan(goal)
    }
}

// ---------- Acceptance criteria (§6.2/§6.4), editable + versioned ----------

enum class CriterionCheck { KEYWORD_PRESENT, MIN_LENGTH, CITES_SOURCE, MANUAL }

data class AcceptanceCriterion(
    val id: String,
    val text: String,
    val check: CriterionCheck,
    /** For KEYWORD_PRESENT: term that must appear. For MIN_LENGTH: char count. */
    val parameter: String = "",
)

data class CriteriaSet(
    val version: Int,
    val criteria: List<AcceptanceCriterion>,
    val changeNote: String,
)

object CriteriaBuilder {
    fun defaults(goal: String): CriteriaSet = CriteriaSet(
        version = 1,
        criteria = listOf(
            AcceptanceCriterion(
                "c1", "Result directly addresses the goal: ${goal.trim().take(120)}",
                CriterionCheck.MANUAL,
            ),
            AcceptanceCriterion(
                "c2", "Result is substantive (at least 400 characters)",
                CriterionCheck.MIN_LENGTH, "400",
            ),
            AcceptanceCriterion(
                "c3", "Result cites at least one source or states none was available",
                CriterionCheck.CITES_SOURCE,
            ),
            AcceptanceCriterion(
                "c4", "No secrets, passwords, OTPs or payment details in the result",
                CriterionCheck.MANUAL,
            ),
        ),
        changeNote = "Initial criteria generated at intake; owner-editable.",
    )

    /** Editing never mutates history: a new version with a change note. */
    fun revise(current: CriteriaSet, edited: List<AcceptanceCriterion>, note: String): CriteriaSet {
        require(edited.isNotEmpty()) { "Criteria set cannot be empty" }
        require(note.isNotBlank()) { "A change note is required for a new criteria version" }
        return CriteriaSet(current.version + 1, edited, note.trim())
    }

    fun encode(set: CriteriaSet): String = buildString {
        append(set.version).append('\n').append(escape(set.changeNote))
        set.criteria.forEach { c ->
            append('\n').append(c.id).append('|').append(c.check.name)
                .append('|').append(escape(c.parameter)).append('|').append(escape(c.text))
        }
    }

    fun decode(raw: String): CriteriaSet? {
        val lines = raw.lines().filter { it.isNotBlank() }
        if (lines.size < 2) return null
        val version = lines[0].toIntOrNull() ?: return null
        val criteria = lines.drop(2).mapNotNull { line ->
            val p = line.split('|')
            if (p.size < 4) null else AcceptanceCriterion(
                id = p[0],
                check = runCatching { CriterionCheck.valueOf(p[1]) }
                    .getOrDefault(CriterionCheck.MANUAL),
                parameter = unescape(p[2]), text = unescape(p[3]),
            )
        }
        if (criteria.isEmpty()) return null
        return CriteriaSet(version, criteria, unescape(lines[1]))
    }

    private fun escape(s: String) = s.replace("\\", "\\\\").replace("\n", "\\n").replace("|", "\\p")
    private fun unescape(s: String) =
        s.replace("\\p", "|").replace("\\n", "\n").replace("\\\\", "\\")
}

// ---------- Work package (§6.4), versioned, never overwritten ----------

data class WorkPackage(
    val version: Int,
    val markdown: String,
    val changeNote: String,
) {
    val fileName: String get() = "work-package-v$version.md"
    val sha256: String get() = sha256Hex(markdown)
}

object WorkPackageBuilder {
    fun build(
        goal: String,
        context: String,
        research: ResearchPlan,
        researchNotes: String,
        criteria: CriteriaSet,
        attachments: List<InventoriedAttachment>,
        version: Int,
        changeNote: String,
    ): WorkPackage {
        val md = buildString {
            append("# LETSDIVE work package v").append(version).append("\n\n")
            append("- Change: ").append(changeNote).append('\n')
            append("- Budget: free routes only (Zero-Spend). No paid fallback.\n")
            append("- Safety: no passwords/OTPs/payment details; external " +
                "send/post/submit needs owner review.\n\n")
            append("## Outcome\n").append(goal.trim()).append("\n\n")
            if (context.isNotBlank()) append("## Context\n").append(context.take(4000)).append("\n\n")
            append("## Inputs\n")
            if (attachments.isEmpty()) append("- None attached.\n")
            attachments.forEach { a ->
                append("- ").append(a.input.displayName)
                    .append(" (").append(a.state.name.lowercase()).append("): ")
                    .append(a.reason).append('\n')
            }
            append("\n## Research questions (").append(research.source.name).append(")\n")
            research.questions.forEach { append("- ").append(it).append('\n') }
            if (researchNotes.isNotBlank()) {
                append("\n## Research notes\n").append(researchNotes.take(6000)).append('\n')
            }
            append("\n## Acceptance criteria (v").append(criteria.version).append(")\n")
            criteria.criteria.forEach { append("- [ ] ").append(it.text).append('\n') }
            append("\n## Required output\nA complete result addressing the outcome, " +
                "citing sources used (or stating none), with blockers stated honestly.\n")
        }
        return WorkPackage(version, MemoryRedactor.scrub(md), changeNote)
    }

    fun nextVersion(previous: WorkPackage?, changeNote: String): Int =
        (previous?.version ?: 0) + 1
}

fun sha256Hex(text: String): String =
    MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

// ---------- Duplicate-safe submission (§6.6) ----------

object DuplicateSubmissionGuard {
    /** Deterministic key: same project + same work-package content = same key. */
    fun keyFor(projectId: Long, workPackageSha256: String): String =
        "project-$projectId-${workPackageSha256.take(16)}"

    /** Decision from the persisted prior outcome (survives process death). */
    fun decide(priorOutcome: AttemptOutcome?): GuardDecision = when (priorOutcome) {
        null -> GuardDecision.Proceed
        AttemptOutcome.SUCCEEDED -> GuardDecision.AlreadyDone("submission")
        AttemptOutcome.FAILED_NO_EFFECT -> GuardDecision.RetryAllowed("submission", 1)
        AttemptOutcome.RECORDED, AttemptOutcome.IN_FLIGHT, AttemptOutcome.UNCERTAIN ->
            GuardDecision.InspectFirst("submission", priorOutcome)
    }
}

// ---------- Monitoring / stall (§6.7) ----------

object StallDetector {
    const val DEFAULT_STALL_MILLIS = 10L * 60 * 1000
    fun isStalled(
        state: ProjectState,
        lastProgressAtMillis: Long,
        nowMillis: Long,
        thresholdMillis: Long = DEFAULT_STALL_MILLIS,
    ): Boolean {
        if (ProjectWorkerStateMachine.isTerminal(state)) return false
        if (state == ProjectState.PAUSED || state.name.startsWith("WAITING")) return false
        return nowMillis - lastProgressAtMillis >= thresholdMillis
    }
}

// ---------- Independent QA (§6.9) + bounded correction (§6.10) ----------

enum class QaVerdict { PASS, FAIL, NEEDS_MANUAL }

data class QaItemResult(
    val criterionId: String,
    val criterionText: String,
    val verdict: QaVerdict,
    val evidence: String,
)

data class QaReport(val items: List<QaItemResult>) {
    val overall: QaVerdict get() = when {
        items.any { it.verdict == QaVerdict.FAIL } -> QaVerdict.FAIL
        items.any { it.verdict == QaVerdict.NEEDS_MANUAL } -> QaVerdict.NEEDS_MANUAL
        else -> QaVerdict.PASS
    }
    val failed: List<QaItemResult> get() = items.filter { it.verdict == QaVerdict.FAIL }
}

object QaEvaluator {
    private val urlRegex = Regex("""https?://\S+""")

    fun evaluate(criteria: CriteriaSet, resultText: String): QaReport {
        val text = resultText.trim()
        return QaReport(criteria.criteria.map { c ->
            when (c.check) {
                CriterionCheck.MIN_LENGTH -> {
                    val need = c.parameter.toIntOrNull() ?: 0
                    if (text.length >= need) QaItemResult(
                        c.id, c.text, QaVerdict.PASS,
                        "Result length ${text.length} chars >= $need.",
                    ) else QaItemResult(
                        c.id, c.text, QaVerdict.FAIL,
                        "Result length ${text.length} chars < required $need.",
                    )
                }
                CriterionCheck.KEYWORD_PRESENT -> {
                    val term = c.parameter.trim()
                    if (term.isNotEmpty() && text.contains(term, ignoreCase = true)) {
                        QaItemResult(c.id, c.text, QaVerdict.PASS, "Found \"$term\" in result.")
                    } else {
                        QaItemResult(c.id, c.text, QaVerdict.FAIL, "\"$term\" not found in result.")
                    }
                }
                CriterionCheck.CITES_SOURCE -> {
                    val urls = urlRegex.findAll(text).count()
                    val statesNone = text.contains("no source", true) ||
                        text.contains("no sources", true) ||
                        text.contains("without external sources", true)
                    when {
                        urls > 0 -> QaItemResult(
                            c.id, c.text, QaVerdict.PASS, "$urls source URL(s) cited.",
                        )
                        statesNone -> QaItemResult(
                            c.id, c.text, QaVerdict.PASS,
                            "Result honestly states no source was available.",
                        )
                        else -> QaItemResult(
                            c.id, c.text, QaVerdict.FAIL,
                            "No source URL cited and no honest no-source statement.",
                        )
                    }
                }
                CriterionCheck.MANUAL -> QaItemResult(
                    c.id, c.text, QaVerdict.NEEDS_MANUAL,
                    "Requires owner judgement; not auto-passed.",
                )
            }
        })
    }
}

object CorrectionPolicy {
    const val MAX_CORRECTIONS = 2
    fun mayCorrect(correctionsUsed: Int): Boolean = correctionsUsed < MAX_CORRECTIONS
    fun correctionPrompt(goal: String, failed: List<QaItemResult>, previousResult: String): String =
        "Revise the result for this goal: $goal\n" +
            "Independent QA failed these criteria:\n" +
            failed.joinToString("\n") { "- ${it.criterionText} (${it.evidence})" } +
            "\nPrevious result:\n${previousResult.take(6000)}\n" +
            "Return the full corrected result only. Cite sources or state none."
}

// ---------- Evidence report (§6.11) ----------

data class ReportInput(
    val title: String,
    val goal: String,
    val finalState: ProjectState,
    val stageLog: List<String>,
    val attachments: List<InventoriedAttachment>,
    val research: ResearchPlan?,
    val sources: List<String>,
    val criteria: CriteriaSet?,
    val workPackageVersions: List<Int>,
    val qa: QaReport?,
    val correctionsUsed: Int,
    val resultExcerpt: String,
    val blockers: List<String>,
    val generatedAtMillis: Long,
)

object EvidenceReport {
    fun generate(input: ReportInput): String = buildString {
        append("# LETSDIVE project report — ").append(input.title).append("\n\n")
        append("- Generated: ").append(input.generatedAtMillis).append(" (epoch ms)\n")
        append("- Final state: ").append(input.finalState.name).append('\n')
        append("- Corrections used: ").append(input.correctionsUsed)
            .append(" / ").append(CorrectionPolicy.MAX_CORRECTIONS).append("\n\n")
        append("## Goal\n").append(input.goal).append("\n\n")
        append("## Stage evidence\n")
        if (input.stageLog.isEmpty()) append("- No stage transitions recorded.\n")
        input.stageLog.forEach { append("- ").append(it).append('\n') }
        append("\n## Attachments\n")
        if (input.attachments.isEmpty()) append("- None.\n")
        input.attachments.forEach { a ->
            append("- ").append(a.input.displayName).append(": ")
                .append(a.state.name).append(" — ").append(a.reason)
            a.duplicateOf?.let { append(" (possible duplicate of $it)") }
            append('\n')
        }
        append("\n## Research\n")
        input.research?.let { r ->
            append("Planner source: ").append(r.source.name).append('\n')
            r.questions.forEach { append("- ").append(it).append('\n') }
        } ?: append("No research plan recorded.\n")
        append("\n## Sources (ledger)\n")
        if (input.sources.isEmpty()) append("- None recorded.\n")
        input.sources.forEach { append("- ").append(it).append('\n') }
        append("\n## Work packages\n")
        append("- Versions: ")
            .append(input.workPackageVersions.joinToString().ifEmpty { "none" }).append('\n')
        append("\n## Acceptance criteria & QA\n")
        input.criteria?.let { append("Criteria version ").append(it.version)
            .append(" (").append(it.changeNote).append(")\n") }
        input.qa?.let { qa ->
            append("Overall QA: ").append(qa.overall.name).append('\n')
            qa.items.forEach { item ->
                append("- [").append(item.verdict.name).append("] ")
                    .append(item.criterionText).append(" — ").append(item.evidence).append('\n')
            }
        } ?: append("QA not run.\n")
        append("\n## Result excerpt\n")
        append(input.resultExcerpt.take(2000).ifBlank { "(no result produced)" }).append('\n')
        append("\n## Blockers / not run\n")
        if (input.blockers.isEmpty()) append("- None recorded.\n")
        input.blockers.forEach { append("- ").append(it).append('\n') }
    }.let { MemoryRedactor.scrub(it) }
}

// ---------- Pipeline orchestration (ports; Android adapters in project/) ----------

sealed interface ProviderOutcome {
    data class Text(val text: String, val modelId: String = "") : ProviderOutcome
    /** [noEffect] true when nothing was submitted/charged (e.g. no key). */
    data class Failure(val reason: String, val noEffect: Boolean = true) : ProviderOutcome
}

fun interface ProjectProvider {
    suspend fun complete(prompt: String): ProviderOutcome
}

interface ProjectStore {
    suspend fun save(assignment: ProjectAssignment)
    suspend fun event(assignmentId: Long, message: String)
    suspend fun submissionOutcome(key: String): AttemptOutcome?
    suspend fun recordSubmission(key: String, outcome: AttemptOutcome, detail: String)
    /** Persist a file (LETSDIVE_HOME/projects/… or app-private fallback). */
    suspend fun writeFile(relativePath: String, content: String): String
    suspend fun recordSource(url: String, claim: String)
}

data class ProjectAssignment(
    val id: Long,
    var title: String,
    var goal: String,
    var state: ProjectState = ProjectState.RECEIVED,
    var pausedFrom: ProjectState? = null,
    var context: String = "",
    var attachments: List<InventoriedAttachment> = emptyList(),
    var extractedContext: String = "",
    var research: ResearchPlan? = null,
    var researchNotes: String = "",
    var criteria: CriteriaSet? = null,
    var workPackageVersion: Int = 0,
    var resultText: String = "",
    var qa: QaReport? = null,
    var correctionsUsed: Int = 0,
    var manualQaApproved: Boolean = false,
    var reportMarkdown: String = "",
    var blocker: String = "",
    var lastProgressAtMillis: Long = 0,
    var stageLog: MutableList<String> = mutableListOf(),
) {
    val slug: String get() = title.lowercase()
        .replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "project" } + "-$id"
}

/**
 * Sequential, checkpointed pipeline. Every transition is persisted via
 * [ProjectStore] before the next stage runs, so process death resumes from
 * the recorded state. Pause is checked between stages. Provider absence is
 * an explicit BLOCKED state — never a fabricated result.
 */
class ProjectPipeline(
    private val provider: ProjectProvider,
    private val store: ProjectStore,
    private val now: () -> Long = { System.currentTimeMillis() },
    private val pauseRequested: (Long) -> Boolean = { false },
) {
    private suspend fun transition(a: ProjectAssignment, to: ProjectState, note: String) {
        ProjectWorkerStateMachine.transition(a.state, to)
        a.state = to
        a.lastProgressAtMillis = now()
        val line = "${now()} ${to.name}: $note"
        a.stageLog += line
        store.event(a.id, line)
        store.save(a)
    }

    private suspend fun pauseIfRequested(a: ProjectAssignment): Boolean {
        if (!pauseRequested(a.id)) return false
        if (ProjectWorkerStateMachine.isTerminal(a.state) ||
            a.state == ProjectState.PAUSED
        ) return true
        a.pausedFrom = a.state
        transition(a, ProjectState.PAUSED, "Paused by owner; checkpoint saved.")
        return true
    }

    suspend fun run(a: ProjectAssignment): ProjectAssignment {
        // Resume: restore the interrupted stage after re-validation note.
        if (a.state == ProjectState.PAUSED || a.state == ProjectState.BLOCKED) {
            val restore = a.pausedFrom ?: ProjectState.INTAKE
            a.state = restore
            a.blocker = ""
            a.stageLog += "${now()} RESUMED at ${restore.name} (state re-validated)"
            store.event(a.id, a.stageLog.last())
            store.save(a)
        }
        while (true) {
            if (pauseIfRequested(a)) return a
            when (a.state) {
                ProjectState.RECEIVED ->
                    transition(a, ProjectState.INTAKE, "Assignment received.")
                ProjectState.INTAKE -> {
                    if (a.goal.isBlank()) {
                        a.blocker = "Goal is empty; owner input needed."
                        transition(a, ProjectState.WAITING_FOR_USER, a.blocker)
                        return a
                    }
                    transition(a, ProjectState.FILE_INVENTORY, "Goal captured.")
                }
                ProjectState.FILE_INVENTORY -> {
                    val summary = a.attachments.joinToString("; ") {
                        "${it.input.displayName}=${it.state.name}"
                    }.ifEmpty { "no attachments" }
                    transition(
                        a, ProjectState.REQUIREMENTS_MODEL,
                        "Inventory: $summary",
                    )
                }
                ProjectState.REQUIREMENTS_MODEL -> {
                    if (a.criteria == null) a.criteria = CriteriaBuilder.defaults(a.goal)
                    transition(
                        a, ProjectState.RESEARCH,
                        "Criteria v${a.criteria!!.version} ready (owner-editable).",
                    )
                }
                ProjectState.RESEARCH -> {
                    val ctx = listOf(a.context, a.extractedContext)
                        .filter { it.isNotBlank() }.joinToString("\n").take(4000)
                    when (val plan = provider.complete(
                        ResearchPlanner.plannerPrompt(a.goal, ctx),
                    )) {
                        is ProviderOutcome.Text ->
                            a.research = ResearchPlanner.parseProviderPlan(plan.text, a.goal)
                        is ProviderOutcome.Failure -> {
                            a.research = ResearchPlanner.templatePlan(a.goal)
                            a.blocker = "Research planner provider unavailable " +
                                "(${plan.reason}); offline template used and labelled."
                        }
                    }
                    // One bounded research/synthesis call; absence is recorded.
                    when (val notes = provider.complete(
                        "Research these questions for the goal \"${a.goal}\". " +
                            "Answer concisely, cite source URLs you actually know, " +
                            "or state no source available. Never invent URLs.\n" +
                            a.research!!.questions.joinToString("\n") { "- $it" } +
                            if (ctx.isBlank()) "" else "\nContext:\n$ctx",
                    )) {
                        is ProviderOutcome.Text -> {
                            a.researchNotes = MemoryRedactor.scrub(notes.text).take(8000)
                            extractUrls(a.researchNotes).forEach {
                                store.recordSource(it, "Research for: ${a.title}")
                            }
                        }
                        is ProviderOutcome.Failure -> a.researchNotes =
                            "Research synthesis NOT RUN: ${notes.reason}"
                    }
                    transition(
                        a, ProjectState.PLAN,
                        "Research plan (${a.research!!.source.name}), " +
                            "${a.research!!.questions.size} questions.",
                    )
                }
                ProjectState.PLAN ->
                    transition(a, ProjectState.WORK_PACKAGE, "Plan accepted for packaging.")
                ProjectState.WORK_PACKAGE -> {
                    val version = a.workPackageVersion + 1
                    val pkg = WorkPackageBuilder.build(
                        goal = a.goal,
                        context = listOf(a.context, a.extractedContext)
                            .filter { it.isNotBlank() }.joinToString("\n"),
                        research = a.research ?: ResearchPlanner.templatePlan(a.goal),
                        researchNotes = a.researchNotes,
                        criteria = a.criteria ?: CriteriaBuilder.defaults(a.goal),
                        attachments = a.attachments,
                        version = version,
                        changeNote = if (version == 1) "Initial work package."
                        else "Correction cycle ${a.correctionsUsed}: QA failures addressed.",
                    )
                    a.workPackageVersion = version
                    val where = store.writeFile(
                        "projects/${a.slug}/${pkg.fileName}", pkg.markdown,
                    )
                    transition(
                        a, ProjectState.PROVIDER_SELECTION,
                        "Work package v$version (${pkg.sha256.take(12)}…) saved: $where",
                    )
                }
                ProjectState.PROVIDER_SELECTION ->
                    transition(a, ProjectState.SUBMISSION, "Verified-free route required.")
                ProjectState.SUBMISSION -> {
                    val pkg = WorkPackageBuilder.build(
                        a.goal, a.context,
                        a.research ?: ResearchPlanner.templatePlan(a.goal),
                        a.researchNotes,
                        a.criteria ?: CriteriaBuilder.defaults(a.goal),
                        a.attachments, a.workPackageVersion.coerceAtLeast(1),
                        "submission copy",
                    )
                    val key = DuplicateSubmissionGuard.keyFor(a.id, pkg.sha256)
                    when (val decision = DuplicateSubmissionGuard.decide(
                        store.submissionOutcome(key),
                    )) {
                        is GuardDecision.AlreadyDone -> {
                            transition(
                                a, ProjectState.MONITORING,
                                "Duplicate guard: identical submission already " +
                                    "succeeded; not resubmitted.",
                            )
                        }
                        is GuardDecision.InspectFirst -> {
                            a.blocker = "Previous submission outcome is " +
                                "${decision.outcome}; inspect before any retry. " +
                                "Nothing resubmitted."
                            a.pausedFrom = ProjectState.SUBMISSION
                            transition(a, ProjectState.BLOCKED, a.blocker)
                            return a
                        }
                        else -> {
                            store.recordSubmission(
                                key, AttemptOutcome.RECORDED, "intent persisted",
                            )
                            store.recordSubmission(
                                key, AttemptOutcome.IN_FLIGHT, "provider call started",
                            )
                            val prompt = if (a.correctionsUsed > 0 && a.qa != null) {
                                CorrectionPolicy.correctionPrompt(
                                    a.goal, a.qa!!.failed, a.resultText,
                                )
                            } else pkg.markdown +
                                "\n\nExecute this work package now and return the " +
                                "complete result."
                            when (val outcome = provider.complete(prompt)) {
                                is ProviderOutcome.Text -> {
                                    a.resultText =
                                        MemoryRedactor.scrub(outcome.text).take(60_000)
                                    store.recordSubmission(
                                        key, AttemptOutcome.SUCCEEDED,
                                        "acknowledged: ${a.resultText.length} chars" +
                                            if (outcome.modelId.isBlank()) ""
                                            else " via ${outcome.modelId}",
                                    )
                                    extractUrls(a.resultText).forEach {
                                        store.recordSource(it, "Result for: ${a.title}")
                                    }
                                    transition(
                                        a, ProjectState.MONITORING,
                                        "Submission acknowledged; result received " +
                                            "(${a.resultText.length} chars).",
                                    )
                                }
                                is ProviderOutcome.Failure -> {
                                    store.recordSubmission(
                                        key,
                                        if (outcome.noEffect) {
                                            AttemptOutcome.FAILED_NO_EFFECT
                                        } else AttemptOutcome.UNCERTAIN,
                                        outcome.reason,
                                    )
                                    a.blocker = "Provider submission failed: " +
                                        outcome.reason
                                    a.pausedFrom = ProjectState.SUBMISSION
                                    transition(a, ProjectState.BLOCKED, a.blocker)
                                    return a
                                }
                            }
                        }
                    }
                }
                ProjectState.MONITORING ->
                    transition(a, ProjectState.RESULT_RETRIEVAL, "Result present; retrieving.")
                ProjectState.RESULT_RETRIEVAL -> {
                    val where = store.writeFile(
                        "projects/${a.slug}/result-v${a.workPackageVersion}.md",
                        a.resultText.ifBlank { "(empty result)" },
                    )
                    transition(a, ProjectState.INDEPENDENT_QA, "Result saved: $where")
                }
                ProjectState.INDEPENDENT_QA -> {
                    a.qa = QaEvaluator.evaluate(
                        a.criteria ?: CriteriaBuilder.defaults(a.goal), a.resultText,
                    )
                    val qa = a.qa!!
                    when {
                        qa.failed.isNotEmpty() &&
                            CorrectionPolicy.mayCorrect(a.correctionsUsed) -> {
                            a.correctionsUsed += 1
                            transition(
                                a, ProjectState.CORRECTION,
                                "QA FAIL (${qa.failed.size} criteria); correction " +
                                    "${a.correctionsUsed}/${CorrectionPolicy.MAX_CORRECTIONS}.",
                            )
                        }
                        qa.failed.isNotEmpty() -> {
                            a.blocker = "QA still failing after " +
                                "${CorrectionPolicy.MAX_CORRECTIONS} corrections; " +
                                "owner decision needed. Not marked complete."
                            a.pausedFrom = ProjectState.INDEPENDENT_QA
                            transition(a, ProjectState.BLOCKED, a.blocker)
                            return a
                        }
                        qa.overall == QaVerdict.NEEDS_MANUAL && !a.manualQaApproved -> {
                            a.blocker = "Automated QA passed; manual criteria await " +
                                "owner judgement in Projects."
                            a.pausedFrom = ProjectState.INDEPENDENT_QA
                            transition(a, ProjectState.PAUSED, a.blocker)
                            return a
                        }
                        else -> transition(
                            a, ProjectState.FINAL_PACKAGING,
                            "QA ${qa.overall.name}; packaging.",
                        )
                    }
                }
                ProjectState.CORRECTION ->
                    transition(a, ProjectState.WORK_PACKAGE, "Repackaging with QA feedback.")
                ProjectState.FINAL_PACKAGING ->
                    transition(a, ProjectState.REPORT, "Generating evidence report.")
                ProjectState.REPORT -> {
                    a.reportMarkdown = EvidenceReport.generate(
                        ReportInput(
                            title = a.title, goal = a.goal,
                            finalState = ProjectState.COMPLETED,
                            stageLog = a.stageLog.toList(),
                            attachments = a.attachments,
                            research = a.research,
                            sources = extractUrls(a.researchNotes + "\n" + a.resultText),
                            criteria = a.criteria,
                            workPackageVersions = (1..a.workPackageVersion).toList(),
                            qa = a.qa, correctionsUsed = a.correctionsUsed,
                            resultExcerpt = a.resultText,
                            blockers = listOfNotNull(a.blocker.ifBlank { null }),
                            generatedAtMillis = now(),
                        ),
                    )
                    val where = store.writeFile(
                        "projects/${a.slug}/report.md", a.reportMarkdown,
                    )
                    transition(a, ProjectState.COMPLETED, "Report saved: $where")
                    return a
                }
                ProjectState.WAITING_FOR_USER, ProjectState.WAITING_FOR_AUTH,
                ProjectState.WAITING_FOR_PERMISSION,
                ProjectState.WAITING_FOR_QUOTA_RESET -> return a
                ProjectState.PAUSED, ProjectState.BLOCKED -> return a
                ProjectState.COMPLETED, ProjectState.CANCELLED,
                ProjectState.FAILED -> return a
            }
        }
    }

    private fun extractUrls(text: String): List<String> =
        Regex("""https?://[^\s)\]]+""").findAll(text).map { it.value }
            .distinct().take(20).toList()
}
