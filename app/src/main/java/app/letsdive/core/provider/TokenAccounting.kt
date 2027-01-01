package app.letsdive.core.provider

/**
 * v2 token accounting aggregation (clean-room mechanism).
 *
 * Usage rows already record provider-reported vs labelled
 * -estimated tokens; this layer aggregates them per task, day,
 * provider and model for the owner. Honesty rules: reported and
 * estimated are never silently merged, cost is never invented
 * (free/trial state is shown instead), and Deepgram voice usage
 * (STT seconds / TTS characters) stays separate from tokens.
 * No limiter lives here — accounting is display, not a cap.
 */
data class UsageEvent(
    val taskId: String,
    val providerId: String,
    val modelId: String,
    /** Epoch day in the owner's timezone (caller computes). */
    val epochDay: Long,
    val inputTokens: Int,
    val outputTokens: Int,
    /** True when LETSDIVE estimated instead of provider reporting. */
    val estimated: Boolean,
    val atMillis: Long,
    val latencyMillis: Long? = null,
)

data class TokenTotals(
    val requests: Int = 0,
    val reportedInput: Long = 0,
    val reportedOutput: Long = 0,
    val estimatedInput: Long = 0,
    val estimatedOutput: Long = 0,
) {
    val reportedTotal: Long get() = reportedInput + reportedOutput
    val estimatedTotal: Long get() = estimatedInput + estimatedOutput
    val hasEstimated: Boolean get() = estimatedTotal > 0

    operator fun plus(event: UsageEvent): TokenTotals =
        if (event.estimated) {
            copy(
                requests = requests + 1,
                estimatedInput = estimatedInput + event.inputTokens,
                estimatedOutput = estimatedOutput + event.outputTokens,
            )
        } else {
            copy(
                requests = requests + 1,
                reportedInput = reportedInput + event.inputTokens,
                reportedOutput = reportedOutput + event.outputTokens,
            )
        }

    /** "12,340 tokens" or "12,340 tokens (+~800 estimated)". */
    fun plainWords(): String {
        val base = "${formatCount(reportedTotal)} tokens"
        return if (hasEstimated) {
            "$base (+~${formatCount(estimatedTotal)} estimated)"
        } else {
            base
        }
    }

    companion object {
        fun formatCount(value: Long): String =
            "%,d".format(java.util.Locale.US, value)
    }
}

object TokenAccounting {
    fun totals(events: List<UsageEvent>): TokenTotals =
        events.fold(TokenTotals()) { acc, e -> acc + e }

    fun byTask(events: List<UsageEvent>): Map<String, TokenTotals> =
        groupTotals(events) { it.taskId }

    fun byDay(events: List<UsageEvent>): Map<Long, TokenTotals> =
        groupTotals(events) { it.epochDay }

    fun byProvider(events: List<UsageEvent>): Map<String, TokenTotals> =
        groupTotals(events) { it.providerId }

    fun byModel(events: List<UsageEvent>): Map<String, TokenTotals> =
        groupTotals(events) { "${it.providerId}/${it.modelId}" }

    fun byDayAndProvider(
        events: List<UsageEvent>,
    ): Map<Pair<Long, String>, TokenTotals> =
        groupTotals(events) { it.epochDay to it.providerId }

    private fun <K> groupTotals(
        events: List<UsageEvent>,
        key: (UsageEvent) -> K,
    ): Map<K, TokenTotals> {
        val out = LinkedHashMap<K, TokenTotals>()
        for (event in events) {
            val k = key(event)
            out[k] = (out[k] ?: TokenTotals()) + event
        }
        return out
    }

    /**
     * Per-task one-line summary: duration, model round trips,
     * tokens, time-to-first-feedback. Missing pieces are omitted,
     * never invented.
     */
    fun taskSummaryLine(
        events: List<UsageEvent>,
        durationMillis: Long?,
        timeToFirstFeedbackMillis: Long?,
    ): String {
        val totals = totals(events)
        val parts = mutableListOf<String>()
        durationMillis?.let { parts += formatDuration(it) }
        if (totals.requests > 0) {
            parts += "${totals.requests} model " +
                if (totals.requests == 1) "call" else "calls"
            parts += totals.plainWords()
        }
        timeToFirstFeedbackMillis?.let {
            parts += "first reply ${formatDuration(it)}"
        }
        return parts.joinToString(" · ").ifEmpty { "No model calls" }
    }

    fun formatDuration(millis: Long): String = when {
        millis < 1_000 -> "${millis}ms"
        millis < 60_000 -> "%.1fs".format(java.util.Locale.US, millis / 1000.0)
        else -> "${millis / 60_000}m ${(millis % 60_000) / 1000}s"
    }
}

/** Deepgram voice usage, kept apart from token totals. */
data class VoiceUsage(
    val sttSeconds: Double = 0.0,
    val ttsCharacters: Long = 0,
) {
    operator fun plus(other: VoiceUsage): VoiceUsage = VoiceUsage(
        sttSeconds + other.sttSeconds,
        ttsCharacters + other.ttsCharacters,
    )

    fun plainWords(): String {
        val parts = mutableListOf<String>()
        if (sttSeconds > 0) {
            parts += "listened %.0fs".format(java.util.Locale.US, sttSeconds)
        }
        if (ttsCharacters > 0) {
            parts += "spoke ${TokenTotals.formatCount(ttsCharacters)} chars"
        }
        return parts.joinToString(" · ").ifEmpty { "No voice usage" }
    }
}
