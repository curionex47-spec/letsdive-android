package app.letsdive.core.workflow

import app.letsdive.core.memory.MemoryRedactor

/**
 * Phase D (§18, §20, §8.4): typed workflow lifecycle, persistent todo,
 * detailed checkpoints, append-only activity events, correction loop,
 * streaming continuity. Pure Kotlin; Room layer persists these shapes.
 */
enum class WorkflowState {
    RECEIVED, UNDERSTANDING, CLARIFICATION_REQUIRED, PLANNING,
    SKILL_DISCOVERY, SKILL_VALIDATION, READY, RUNNING,
    WAITING_FOR_PROVIDER, SWITCHING_PROVIDER, SWITCHING_SKILL,
    WAITING_FOR_EXTERNAL_RESULT, VERIFYING, CORRECTING,
    WAITING_FOR_OWNER_APPROVAL, PAUSED, RECOVERING, BLOCKED,
    COMPLETED, FAILED, CANCELLED,
}

object WorkflowTransitions {
    private val terminal = setOf(
        WorkflowState.COMPLETED, WorkflowState.FAILED, WorkflowState.CANCELLED,
    )
    private val allowed: Map<WorkflowState, Set<WorkflowState>> = mapOf(
        WorkflowState.RECEIVED to setOf(
            WorkflowState.UNDERSTANDING, WorkflowState.CANCELLED, WorkflowState.BLOCKED),
        WorkflowState.UNDERSTANDING to setOf(
            WorkflowState.CLARIFICATION_REQUIRED, WorkflowState.PLANNING,
            WorkflowState.CANCELLED, WorkflowState.BLOCKED),
        WorkflowState.CLARIFICATION_REQUIRED to setOf(
            WorkflowState.UNDERSTANDING, WorkflowState.PLANNING,
            WorkflowState.CANCELLED, WorkflowState.BLOCKED),
        WorkflowState.PLANNING to setOf(
            WorkflowState.SKILL_DISCOVERY, WorkflowState.READY,
            WorkflowState.BLOCKED, WorkflowState.CANCELLED),
        WorkflowState.SKILL_DISCOVERY to setOf(
            WorkflowState.SKILL_VALIDATION, WorkflowState.READY,
            WorkflowState.BLOCKED, WorkflowState.CANCELLED),
        WorkflowState.SKILL_VALIDATION to setOf(
            WorkflowState.READY, WorkflowState.BLOCKED, WorkflowState.CANCELLED),
        WorkflowState.READY to setOf(
            WorkflowState.RUNNING, WorkflowState.PAUSED, WorkflowState.CANCELLED),
        WorkflowState.RUNNING to setOf(
            WorkflowState.WAITING_FOR_PROVIDER, WorkflowState.SWITCHING_PROVIDER,
            WorkflowState.SWITCHING_SKILL, WorkflowState.WAITING_FOR_EXTERNAL_RESULT,
            WorkflowState.VERIFYING, WorkflowState.WAITING_FOR_OWNER_APPROVAL,
            WorkflowState.PAUSED, WorkflowState.BLOCKED, WorkflowState.FAILED,
            WorkflowState.CANCELLED, WorkflowState.COMPLETED),
        WorkflowState.WAITING_FOR_PROVIDER to setOf(
            WorkflowState.RUNNING, WorkflowState.SWITCHING_PROVIDER,
            WorkflowState.BLOCKED, WorkflowState.PAUSED, WorkflowState.CANCELLED),
        WorkflowState.SWITCHING_PROVIDER to setOf(
            WorkflowState.RUNNING, WorkflowState.BLOCKED, WorkflowState.PAUSED,
            WorkflowState.CANCELLED, WorkflowState.FAILED),
        WorkflowState.SWITCHING_SKILL to setOf(
            WorkflowState.RUNNING, WorkflowState.SKILL_DISCOVERY,
            WorkflowState.BLOCKED, WorkflowState.PAUSED, WorkflowState.CANCELLED),
        WorkflowState.WAITING_FOR_EXTERNAL_RESULT to setOf(
            WorkflowState.RUNNING, WorkflowState.VERIFYING, WorkflowState.BLOCKED,
            WorkflowState.PAUSED, WorkflowState.CANCELLED),
        WorkflowState.VERIFYING to setOf(
            WorkflowState.COMPLETED, WorkflowState.CORRECTING, WorkflowState.RUNNING,
            WorkflowState.BLOCKED, WorkflowState.FAILED),
        WorkflowState.CORRECTING to setOf(
            WorkflowState.RUNNING, WorkflowState.VERIFYING, WorkflowState.BLOCKED,
            WorkflowState.FAILED, WorkflowState.CANCELLED),
        WorkflowState.WAITING_FOR_OWNER_APPROVAL to setOf(
            WorkflowState.RUNNING, WorkflowState.PAUSED, WorkflowState.CANCELLED,
            WorkflowState.BLOCKED),
        WorkflowState.PAUSED to setOf(
            WorkflowState.READY, WorkflowState.RUNNING, WorkflowState.RECOVERING,
            WorkflowState.CANCELLED),
        WorkflowState.RECOVERING to setOf(
            WorkflowState.RUNNING, WorkflowState.READY, WorkflowState.BLOCKED,
            WorkflowState.PAUSED, WorkflowState.CANCELLED),
        WorkflowState.BLOCKED to setOf(
            WorkflowState.RECOVERING, WorkflowState.READY, WorkflowState.RUNNING,
            WorkflowState.PAUSED, WorkflowState.CANCELLED, WorkflowState.FAILED),
    )
    fun can(from: WorkflowState, to: WorkflowState): Boolean =
        from == to || (from !in terminal && to in (allowed[from] ?: emptySet()))
    fun isTerminal(s: WorkflowState) = s in terminal
    /** Plain-words label for UI. */
    fun label(s: WorkflowState): String = when (s) {
        WorkflowState.RECEIVED -> "Received"
        WorkflowState.UNDERSTANDING -> "Understanding your request"
        WorkflowState.CLARIFICATION_REQUIRED -> "Needs one answer from you"
        WorkflowState.PLANNING -> "Planning"
        WorkflowState.SKILL_DISCOVERY -> "Finding the right skills"
        WorkflowState.SKILL_VALIDATION -> "Checking skills are safe"
        WorkflowState.READY -> "Ready"
        WorkflowState.RUNNING -> "Working"
        WorkflowState.WAITING_FOR_PROVIDER -> "Waiting for AI"
        WorkflowState.SWITCHING_PROVIDER -> "Switching AI"
        WorkflowState.SWITCHING_SKILL -> "Switching approach"
        WorkflowState.WAITING_FOR_EXTERNAL_RESULT -> "Waiting for a result"
        WorkflowState.VERIFYING -> "Checking the result"
        WorkflowState.CORRECTING -> "Fixing a problem"
        WorkflowState.WAITING_FOR_OWNER_APPROVAL -> "Waiting for your OK"
        WorkflowState.PAUSED -> "Paused"
        WorkflowState.RECOVERING -> "Recovering"
        WorkflowState.BLOCKED -> "Blocked"
        WorkflowState.COMPLETED -> "Done"
        WorkflowState.FAILED -> "Failed"
        WorkflowState.CANCELLED -> "Stopped"
    }
}

enum class TodoState { PENDING, READY, RUNNING, COMPLETED, BLOCKED, SKIPPED, FAILED }

data class TodoItem(
    val stepId: String,
    val description: String,
    val dependsOn: List<String> = emptyList(),
    val skillId: String = "",
    val state: TodoState = TodoState.PENDING,
    val evidence: String = "",
    val retryCount: Int = 0,
    val idempotencyKey: String = "",
    val verification: String = "",
)

object TodoEngine {
    fun ready(items: List<TodoItem>): List<TodoItem> {
        val done = items.filter {
            it.state == TodoState.COMPLETED || it.state == TodoState.SKIPPED
        }.map { it.stepId }.toSet()
        return items.filter {
            (it.state == TodoState.PENDING || it.state == TodoState.READY) &&
                it.dependsOn.all { d -> d in done }
        }
    }
    fun progress(items: List<TodoItem>): Pair<Int, Int> =
        items.count { it.state == TodoState.COMPLETED } to items.size
    fun transition(items: List<TodoItem>, stepId: String, to: TodoState,
                   evidence: String = ""): List<TodoItem> =
        items.map {
            if (it.stepId == stepId) it.copy(
                state = to,
                evidence = evidence.ifBlank { it.evidence },
                retryCount = it.retryCount + if (to == TodoState.RUNNING &&
                    it.state == TodoState.FAILED) 1 else 0,
            ) else it
        }
    /** Encode for Room/checkpoint (unit-separator fields, RS rows). */
    fun encode(items: List<TodoItem>): String = items.joinToString("\u001E") { t ->
        listOf(t.stepId, t.description.replace("\u001F", " "), t.dependsOn.joinToString(","),
            t.skillId, t.state.name, t.evidence.replace("\u001F", " "),
            t.retryCount.toString(), t.idempotencyKey, t.verification.replace("\u001F", " "))
            .joinToString("\u001F")
    }
    fun decode(text: String): List<TodoItem> =
        if (text.isBlank()) emptyList() else text.split("\u001E").mapNotNull { row ->
            val f = row.split("\u001F")
            if (f.size < 9) null else TodoItem(
                f[0], f[1], if (f[2].isBlank()) emptyList() else f[2].split(","),
                f[3], runCatching { TodoState.valueOf(f[4]) }.getOrDefault(TodoState.PENDING),
                f[5], f[6].toIntOrNull() ?: 0, f[7], f[8],
            )
        }
}

/** Detailed checkpoint (§18.3): everything needed to resume exactly. */
data class DetailedCheckpoint(
    val taskId: String,
    val goal: String,
    val state: WorkflowState,
    val todoEncoded: String,
    val completedEvidence: List<String>,
    val skillChain: List<String>,
    val providerId: String,
    val modelId: String,
    val nextAction: String,
    val acceptanceCriteria: List<String>,
    val idempotencyKeys: List<String>,
    val approvalState: String,
    val artifactRefs: List<String>,
    val savedAtMillis: Long,
    val reason: String,
)

enum class ActivityKind {
    TASK_RECEIVED, INTENT_UNDERSTOOD, PLAN_CREATED, SKILL_SELECTED,
    SKILL_SWITCHED, PROVIDER_SELECTED, PROVIDER_SWITCHED, ACTION_DONE,
    ACTION_FAILED, CHECKPOINT_SAVED, APPROVAL_ASKED, APPROVAL_GIVEN,
    FILE_CREATED, SECURITY_CHECK, QA_STARTED, QA_DEFECT, CORRECTION,
    VERIFICATION, TASK_COMPLETED, TASK_BLOCKED, TASK_PAUSED, TASK_RESUMED,
    TASK_CANCELLED, SKILL_IMPORTED, PLUGIN_EVENT, NOTE,
}

data class ActivityEvent(
    val id: Long = 0,
    val taskId: String,
    val kind: ActivityKind,
    val title: String,
    val detail: String = "",
    val skillId: String = "",
    val providerId: String = "",
    val atMillis: Long,
    val success: Boolean? = null,
) {
    fun redacted(): ActivityEvent = copy(
        title = MemoryRedactor.scrub(title).take(200),
        detail = MemoryRedactor.scrub(detail).take(1000),
    )
    fun markdownLine(): String =
        "- ${java.time.Instant.ofEpochMilli(atMillis)} **${kind.name}** $title" +
            if (detail.isBlank()) "" else " — $detail"
}

object ActivityExport {
    fun markdown(taskTitle: String, events: List<ActivityEvent>): String = buildString {
        append("# Activity — $taskTitle\n\n")
        events.sortedBy { it.atMillis }.forEach { append(it.redacted().markdownLine() + "\n") }
    }
    fun retentionCutoff(nowMillis: Long, retentionDays: Int): Long =
        if (retentionDays <= 0) 0 else nowMillis - retentionDays * 86_400_000L
}

/** Correction loop (§18.6): bounded, evidence-first. */
data class CorrectionState(
    val failedCriteria: List<String>,
    val attempt: Int = 0,
    val maxAttempts: Int = 3,
    val lastEvidence: String = "",
) {
    val exhausted: Boolean get() = attempt >= maxAttempts
    fun next(evidence: String): CorrectionState =
        copy(attempt = attempt + 1, lastEvidence = evidence)
}

/** Streaming continuity (§8.4): keep only complete validated segments. */
object StreamingContinuity {
    data class Result(val kept: String, val partial: String, val summary: String)
    fun onFailure(streamed: String): Result {
        val cut = streamed.lastIndexOfAny(listOf(". ", ".\n", "! ", "? "))
        return if (cut < 0) Result("", streamed, "No complete sentence received yet.")
        else {
            val kept = streamed.substring(0, cut + 1).trim()
            Result(kept, streamed.substring(cut + 1).trim(),
                "Already said: ${kept.take(300)} Continue from there, do not repeat.")
        }
    }
    fun merge(kept: String, continuation: String): String {
        val c = continuation.trim()
        if (kept.isBlank()) return c
        if (c.startsWith(kept.takeLast(40))) return c // provider repeated; dedupe
        return "$kept $c"
    }
}
