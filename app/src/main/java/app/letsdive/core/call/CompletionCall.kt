package app.letsdive.core.call

/**
 * Task-complete "call" (owner add, v2): when a task ends, LETSDIVE
 * rings like an incoming call so the owner can Answer and talk
 * about what it did and did not do, Decline, or Snooze. Pure state
 * machine + summary builder; Android notification/activity wiring
 * lives in app.letsdive.completion. Nothing here invents facts:
 * every line comes from the real run result, step records and
 * journal lines handed in.
 */
enum class CompletionOutcome { DONE, FAILED, STALLED, LOOP_DETECTED, STEP_LIMIT }

enum class CallState { IDLE, RINGING, BANNER, ANSWERED, DECLINED, SNOOZED, ENDED }

enum class CallPresentation { FULL_SCREEN, SILENT_BANNER, NONE }

data class CompletionSummary(
    val task: String,
    val outcome: CompletionOutcome,
    val summary: String,
    /** Step captions that succeeded, in order (real records only). */
    val didSteps: List<String> = emptyList(),
    /** Step captions that failed/were refused, in order. */
    val didNotSteps: List<String> = emptyList(),
    /** Redacted journal/history lines for this run. */
    val journalLines: List<String> = emptyList(),
    val providerId: String = "",
    val modelId: String = "",
    val finishedAtMillis: Long = 0,
    val taskId: Long? = null,
) {
    val headline: String get() = when (outcome) {
        CompletionOutcome.DONE -> "Task done"
        CompletionOutcome.FAILED -> "Task could not finish"
        CompletionOutcome.STALLED -> "Task got stuck"
        CompletionOutcome.LOOP_DETECTED -> "Task stopped — it was repeating"
        CompletionOutcome.STEP_LIMIT -> "Task stopped at its limit"
    }

    /** What LETSDIVE says first when the owner answers. Short, human. */
    fun spokenGreeting(): String {
        val base = when (outcome) {
            CompletionOutcome.DONE ->
                "Hi, it's LETSDIVE. Your task is done."
            else -> "Hi, it's LETSDIVE. I could not fully finish your task."
        }
        val detail = summary.trim().takeIf { it.isNotBlank() }
            ?.let { " $it" } ?: ""
        return (base + detail +
            " Ask me anything about what I did, or what I couldn't do.")
            .take(600)
    }

    /** Did / didn't lines for the call screen. Honest when empty. */
    fun didLines(): List<String> =
        didSteps.ifEmpty { listOf("No completed steps were recorded.") }

    fun didNotLines(): List<String> = when {
        didNotSteps.isNotEmpty() -> didNotSteps
        outcome == CompletionOutcome.DONE ->
            listOf("Nothing was left unfinished that I recorded.")
        else -> listOf("The final step did not complete; see the summary.")
    }

    /**
     * Grounding context for the answer-call conversation. The model
     * must answer only from this; unknown = say so. No keys, no
     * screen content, no invented connector/account info.
     */
    fun conversationContext(): String = buildString {
        appendLine("You are LETSDIVE on a short voice call with your owner,")
        appendLine("just after a task ended. Talk like a helpful human:")
        appendLine("1-3 short sentences, simple words, no lists unless asked.")
        appendLine("Answer ONLY from the task record below. If the record")
        appendLine("does not say, say you don't have that recorded — never")
        appendLine("invent steps, results, accounts or connector details.")
        appendLine("If asked to do a new task, say to give it as a normal")
        appendLine("command after this call; do not claim you started it.")
        appendLine()
        appendLine("Task: ${task.take(500)}")
        appendLine("Outcome: ${outcome.name} — $headline")
        if (summary.isNotBlank()) appendLine("Summary: ${summary.take(800)}")
        if (providerId.isNotBlank()) {
            appendLine("AI used: $providerId" +
                if (modelId.isNotBlank()) " / $modelId" else "")
        }
        appendLine("Steps that worked:")
        didLines().take(20).forEach { appendLine("- ${it.take(200)}") }
        appendLine("Steps that did not work / left undone:")
        didNotLines().take(20).forEach { appendLine("- ${it.take(200)}") }
        if (journalLines.isNotEmpty()) {
            appendLine("Journal (redacted):")
            journalLines.take(30).forEach { appendLine("- ${it.take(240)}") }
        }
    }

    /** Local answer for the commonest questions (no model needed). */
    fun localAnswer(question: String): String? {
        val q = question.lowercase()
        return when {
            "what did you do" in q || "kya kiya" in q ->
                if (didSteps.isEmpty()) {
                    "I don't have completed steps recorded for this task. " +
                        summary
                } else {
                    "I did: " + didSteps.take(5).joinToString("; ") + "."
                }
            "didn't" in q || "did not" in q || "fail" in q ||
                "nahi" in q || "left" in q ->
                didNotLines().joinToString(" ")
            "done" in q || "finish" in q || "complete" in q ||
                "ho gaya" in q ->
                if (outcome == CompletionOutcome.DONE) {
                    "Yes, it's done. $summary"
                } else {
                    "Not fully. $headline. $summary"
                }
            else -> null
        }
    }
}

object CompletionCallPolicy {
    const val SNOOZE_MINUTES = 5L

    /**
     * Permission-honest presentation:
     * - setting off -> NONE (bubble/task record still show result)
     * - Quiet mode + quiet-banner option on -> SILENT_BANNER
     * - full-screen intent not allowed by Android / notifications
     *   off -> SILENT_BANNER when notifications allowed, else NONE
     * - otherwise FULL_SCREEN incoming-call style.
     */
    fun presentation(
        enabled: Boolean,
        quietMode: Boolean,
        quietBanner: Boolean,
        canUseFullScreenIntent: Boolean,
        notificationsAllowed: Boolean,
    ): CallPresentation = when {
        !enabled -> CallPresentation.NONE
        !notificationsAllowed -> CallPresentation.NONE
        quietMode && quietBanner -> CallPresentation.SILENT_BANNER
        !canUseFullScreenIntent -> CallPresentation.SILENT_BANNER
        else -> CallPresentation.FULL_SCREEN
    }

    /** Only real endings ring; owner stop/pause never rings. */
    fun shouldRing(outcomeName: String): CompletionOutcome? =
        CompletionOutcome.entries.firstOrNull { it.name == outcomeName }
}

/** Call state machine. Invalid moves keep the current state. */
object CompletionCallMachine {
    fun onRing(presentation: CallPresentation): CallState = when (presentation) {
        CallPresentation.FULL_SCREEN -> CallState.RINGING
        CallPresentation.SILENT_BANNER -> CallState.BANNER
        CallPresentation.NONE -> CallState.IDLE
    }

    fun onAnswer(state: CallState): CallState =
        if (state == CallState.RINGING || state == CallState.BANNER) {
            CallState.ANSWERED
        } else {
            state
        }

    fun onDecline(state: CallState): CallState =
        if (state == CallState.RINGING || state == CallState.BANNER) {
            CallState.DECLINED
        } else {
            state
        }

    fun onSnooze(state: CallState): CallState =
        if (state == CallState.RINGING || state == CallState.BANNER) {
            CallState.SNOOZED
        } else {
            state
        }

    fun onSnoozeDue(state: CallState, presentation: CallPresentation): CallState =
        if (state == CallState.SNOOZED) onRing(presentation) else state

    fun onEnd(state: CallState): CallState =
        if (state == CallState.ANSWERED) CallState.ENDED else state

    fun snoozeUntilMillis(nowMillis: Long): Long =
        nowMillis + CompletionCallPolicy.SNOOZE_MINUTES * 60_000L
}
