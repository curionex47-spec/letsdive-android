package app.letsdive.core.learning

import app.letsdive.core.memory.MemoryEntry
import app.letsdive.core.memory.MemoryKind
import app.letsdive.core.memory.MemoryRedactor
import app.letsdive.core.skills.SkillDefinition
import app.letsdive.core.skills.SkillLearner

/**
 * AI learns from work (Phase 11 owner directive). After every task —
 * success or failure — LETSDIVE distils a short, redacted lesson:
 * what worked, which app/selector patterns held, and what went wrong.
 * Lessons land in memory under provenance [PROVENANCE] (the
 * "Learned from your work" feed) and, when enough steps worked, as a
 * DRAFT skill. Drafts do nothing until the owner approves them in
 * Skills; approved skills are then applied automatically by the
 * existing skill matcher. Secrets never persist: every line is
 * scrubbed, and any line still carrying a secret shape after
 * scrubbing is dropped entirely.
 */

const val LEARNED_PROVENANCE = "learned-from-work"

/** One executed step, as recorded by the agent loop. */
data class TraceStep(
    val caption: String,
    /** AgentAction signature `TYPE|index|direction|app|text…`. */
    val actionSignature: String = "-",
    val outcome: String = "",
)

/** A finished task, success or failure. */
data class TaskTrace(
    val task: String,
    val success: Boolean,
    val summary: String,
    val steps: List<TraceStep>,
)

data class DistilledLesson(
    /** Memory entry for the "Learned from your work" feed. */
    val memoryEntry: MemoryEntry,
    /** Draft skill proposal, or null when too little worked. */
    val draftSkill: SkillDefinition?,
    val worked: List<String>,
    val appPatterns: List<String>,
    val mistakes: List<String>,
)

object LessonDistiller {

    /**
     * Outcome texts the loop records for steps that did not work.
     * (Step records carry outcome text, not a success flag.)
     */
    private val failureMarkers = listOf(
        "not on screen", "refused", "not connected", "no keyboard",
        "unsupported", "failed", "could not", "blocked", "invalid",
        "not editable", "unlabelled", "declined", "exhausted",
        "not executable", "no search", "not found",
    )

    fun stepWorked(step: TraceStep): Boolean {
        val outcome = step.outcome.lowercase()
        return failureMarkers.none { it in outcome }
    }

    /** Scrub a line; return null if a secret shape survives scrubbing. */
    fun cleanLine(text: String, maxChars: Int = 200): String? {
        val scrubbed = MemoryRedactor.scrub(text).trim()
            .replace(Regex("\\s+"), " ")
        if (scrubbed.isBlank()) return null
        if (MemoryRedactor.containsSecret(scrubbed)) return null
        return scrubbed.take(maxChars)
    }

    /**
     * App/selector pattern from a signature. Only the action type and
     * app are kept — the trailing text segment (what was typed) is
     * deliberately dropped, it may be private.
     */
    fun appPattern(step: TraceStep): String? {
        val parts = step.actionSignature.split("|")
        if (parts.size < 4) return null
        val type = parts[0].trim()
        val app = parts[3].trim()
        if (type.isBlank() || type == "-" || app.isBlank()) return null
        return cleanLine("$type in $app", 120)
    }

    /**
     * Distil one finished task. Returns null only when there is
     * nothing truthful to learn (no steps and no summary).
     */
    fun distil(trace: TaskTrace, nowMillis: Long): DistilledLesson? {
        val worked = trace.steps.filter { stepWorked(it) }
            .mapNotNull { cleanLine(it.caption) }
            .distinct().take(12)
        val mistakes = trace.steps.filter { !stepWorked(it) }
            .mapNotNull { step ->
                val caption = cleanLine(step.caption, 120)
                val outcome = cleanLine(step.outcome, 160)
                when {
                    caption != null && outcome != null ->
                        "$caption — $outcome"
                    outcome != null -> outcome
                    else -> caption
                }
            }
            .distinct().take(8)
        val patterns = trace.steps.filter { stepWorked(it) }
            .mapNotNull { appPattern(it) }
            .groupingBy { it }.eachCount().entries
            .sortedByDescending { it.value }
            .map { if (it.value > 1) "${it.key} (×${it.value})" else it.key }
            .take(8)

        val taskLine = cleanLine(trace.task, 140) ?: "A task"
        val summaryLine = cleanLine(trace.summary, 240)
        if (worked.isEmpty() && mistakes.isEmpty() && summaryLine == null) {
            return null
        }

        val body = buildString {
            append(
                if (trace.success) {
                    "Finished: $taskLine."
                } else {
                    "Did not finish: $taskLine."
                },
            )
            summaryLine?.let { append("\nOutcome: $it") }
            if (worked.isNotEmpty()) {
                append("\nWhat worked:\n")
                worked.forEach { append("• $it\n") }
            }
            if (patterns.isNotEmpty()) {
                append("App patterns that held: ")
                append(patterns.joinToString("; "))
                append('\n')
            }
            if (mistakes.isNotEmpty()) {
                append("What went wrong (avoid next time):\n")
                mistakes.forEach { append("• $it\n") }
            }
            append(
                "Learned automatically from this task. " +
                    "Correct or delete it any time in Memory.",
            )
        }.trim()

        val entry = MemoryEntry(
            kind = MemoryKind.PROCEDURAL,
            title = (if (trace.success) "Learned: " else "Lesson: ") +
                taskLine.take(90),
            body = body.take(4_000),
            provenance = LEARNED_PROVENANCE,
            confidence = if (trace.success) 0.85f else 0.7f,
            userConfirmed = false,
            createdAtMillis = nowMillis,
            updatedAtMillis = nowMillis,
        )

        // Draft skill from the steps that worked — success or partial
        // progress. It stays DRAFT until the owner approves it; only
        // then does the matcher apply it automatically.
        val draft = SkillLearner.draftFromTrace(
            trace.task,
            trace.steps.filter { stepWorked(it) }.map { it.caption },
            nowMillis,
        )?.let { skill ->
            val extraRecovery = mistakes.take(3).map {
                "Avoid repeating: $it"
            }
            skill.copy(
                // Triggers come from task words; never keep a
                // secret-shaped or overlong token as a trigger.
                triggers = skill.triggers.filter {
                    it.length <= 24 && !MemoryRedactor.containsSecret(it)
                }.ifEmpty { listOf("learned task") },
                provenance = "learned from your work " +
                    "(approve in Skills to use it automatically)",
                failureRecovery = (skill.failureRecovery + extraRecovery)
                    .distinct().take(6),
            )
        }

        return DistilledLesson(entry, draft, worked, patterns, mistakes)
    }
}

/** Feed helpers for the Memory screen. */
object LearnedFeed {
    fun isLearned(entry: MemoryEntry): Boolean =
        entry.provenance == LEARNED_PROVENANCE ||
            entry.provenance == "agent-task"

    /** Newest first; the owner can correct or delete every item. */
    fun feed(entries: List<MemoryEntry>, limit: Int = 30): List<MemoryEntry> =
        entries.filter { it.provenance == LEARNED_PROVENANCE }
            .sortedByDescending { it.updatedAtMillis }
            .take(limit)
}
