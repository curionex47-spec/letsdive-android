package app.letsdive.core.provider

/**
 * Self-throttling + unlimited wait-and-resume (owner directive
 * 2026-12-30, v1.5.1):
 *
 * 1. When a key is connected (Test) and on EVERY response, LETSDIVE
 *    learns that key's real request limits from the provider's own
 *    rate-limit headers — no invented quotas, no extra endpoint.
 * 2. Before each model call it acquires a permit from a per-provider
 *    sliding window seeded with the catalogue's published RPM and
 *    tightened by learned limits, so it works INSIDE the RPM limit
 *    and rarely eats a 429. Window full = wait for a slot, never
 *    fire-and-hope.
 * 3. On 429 anyway: honour Retry-After/cooldown, switch to the next
 *    fallback provider. If every route is cooling down, wait
 *    until the earliest reset and retry the whole
 *    chain — unlimited rounds, until success or the owner stops.
 *    Permanent errors (auth/bad request/refusal/safety/local block)
 *    are never retried or bypassed by waiting.
 *
 * Pure Kotlin, simulated-clock tested. No Android, no network.
 */

/** Limits one response taught us about this key. Null = not told. */
data class RateLimitSnapshot(
    /** Requests allowed in the provider's current window. */
    val limitRequests: Int? = null,
    /** Requests left in that window after this response. */
    val remainingRequests: Int? = null,
    /** Epoch millis when the window resets, when known. */
    val resetAtMillis: Long? = null,
    /** Retry-After in millis, when the provider sent one. */
    val retryAfterMillis: Long? = null,
    /** Inferred per-minute limit (short reset window). */
    val learnedRpm: Int? = null,
    /** Inferred per-day limit (long reset window). */
    val learnedRpd: Int? = null,
) {
    val isEmpty: Boolean
        get() = limitRequests == null && remainingRequests == null &&
            resetAtMillis == null && retryAfterMillis == null
}

object RateLimitHeaders {

    /**
     * Parse rate-limit headers (case-insensitive names). Variants
     * covered are the documented ones for the providers LETSDIVE
     * already talks to: OpenAI-compatible `x-ratelimit-*` (OpenAI,
     * Groq, OpenRouter, Cerebras, SambaNova, NVIDIA NIM gateways),
     * Anthropic `anthropic-ratelimit-requests-*`, RFC-style
     * `ratelimit-*`, and `Retry-After`. Unknown headers are ignored;
     * nothing is invented when a provider sends none.
     */
    fun parse(headers: Map<String, String>, nowMillis: Long): RateLimitSnapshot {
        val h = headers.entries.associate { it.key.lowercase() to it.value.trim() }
        fun first(vararg names: String): String? =
            names.firstNotNullOfOrNull { h[it]?.takeIf { v -> v.isNotBlank() } }

        val limit = first(
            "x-ratelimit-limit-requests",
            "anthropic-ratelimit-requests-limit",
            "x-ratelimit-limit",
            "ratelimit-limit",
        )?.let { parseCount(it)?.takeIf { v -> v > 0 } }
        val remaining = first(
            "x-ratelimit-remaining-requests",
            "anthropic-ratelimit-requests-remaining",
            "x-ratelimit-remaining",
            "ratelimit-remaining",
        )?.let { parseCount(it) }
        val resetRaw = first(
            "x-ratelimit-reset-requests",
            "anthropic-ratelimit-requests-reset",
            "x-ratelimit-reset",
            "ratelimit-reset",
        )
        val resetAt = resetRaw?.let { parseResetAt(it, nowMillis) }
            ?.coerceAtMost(nowMillis + MAX_RESET_AHEAD_MILLIS)
        val retryAfter = first("retry-after")
            ?.let { parseRetryAfter(it, nowMillis) }
            ?.coerceAtMost(MAX_RESET_AHEAD_MILLIS)

        // Infer the window size from how far away the reset is: a
        // reset about a minute out means the limit is per-minute; a
        // reset many hours out means per-day. In between we keep the
        // raw limit/reset and let remaining/reset drive throttling
        // without guessing a unit.
        var rpm: Int? = null
        var rpd: Int? = null
        if (limit != null && limit > 0 && resetAt != null) {
            val windowMs = resetAt - nowMillis
            when {
                windowMs in 1..150_000L -> rpm = limit
                windowMs >= 6 * 3_600_000L -> rpd = limit
            }
        }
        return RateLimitSnapshot(
            limitRequests = limit,
            remainingRequests = remaining,
            resetAtMillis = resetAt,
            retryAfterMillis = retryAfter,
            learnedRpm = rpm,
            learnedRpd = rpd,
        )
    }

    /** "20", "20.0", "20;window=60" -> 20. Negative/garbage -> null. */
    fun parseCount(raw: String): Int? {
        val cleaned = raw.trim().substringBefore(';').trim()
        val value = cleaned.toIntOrNull()
            ?: cleaned.toDoubleOrNull()?.let {
                if (it.isFinite()) it.toInt() else null
            }
        return value?.takeIf { it >= 0 }
    }

    /** Sanity cap: a reset/retry further out than this is clamped. */
    const val MAX_RESET_AHEAD_MILLIS = 7L * 24 * 3_600_000L

    /**
     * Reset values in the wild: duration strings ("6m0s", "1m30.5s",
     * "500ms" — OpenAI/Groq style), plain seconds-from-now, epoch
     * seconds, epoch millis, and ISO-8601 instants (Anthropic).
     */
    fun parseResetAt(raw: String, nowMillis: Long): Long? {
        val v = raw.trim()
        parseDurationMillis(v)?.let { return nowMillis + it }
        v.toLongOrNull()?.let { n ->
            return when {
                n > 100_000_000_000L -> n // epoch millis
                n > 1_000_000_000L -> n * 1000L // epoch seconds
                n >= 0 -> nowMillis + n * 1000L // seconds from now
                else -> null
            }
        }
        // ISO-8601 instant/offset, e.g. 2026-12-30T19:40:00Z
        // (Anthropic) or with +00:00 offset.
        return runCatching {
            java.time.Instant.parse(v).toEpochMilli()
        }.getOrElse {
            runCatching {
                java.time.OffsetDateTime.parse(v).toInstant().toEpochMilli()
            }.getOrNull()
        }
    }

    /** Retry-After: delta-seconds or an HTTP date. */
    fun parseRetryAfter(raw: String, nowMillis: Long): Long? {
        val v = raw.trim()
        v.toLongOrNull()?.let { return (it * 1000L).coerceAtLeast(0L) }
        parseDurationMillis(v)?.let { return it }
        return runCatching {
            val at = java.time.ZonedDateTime.parse(
                v, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME,
            ).toInstant().toEpochMilli()
            (at - nowMillis).coerceAtLeast(0L)
        }.getOrNull()
    }

    /** "1h2m3.5s", "6m0s", "500ms", "90s" -> millis. Null otherwise. */
    fun parseDurationMillis(raw: String): Long? {
        val v = raw.trim().lowercase()
        if (!v.matches(Regex("""(\d+(\.\d+)?(ms|s|m|h))+"""))) return null
        var total = 0.0
        val part = Regex("""(\d+(?:\.\d+)?)(ms|s|m|h)""")
        for (m in part.findAll(v)) {
            val amount = m.groupValues[1].toDouble()
            total += amount * when (m.groupValues[2]) {
                "ms" -> 1.0
                "s" -> 1_000.0
                "m" -> 60_000.0
                else -> 3_600_000.0
            }
        }
        return total.toLong()
    }
}

/**
 * Per-provider sliding-window limiter. Seeded with the catalogue's
 * published RPM; learned header limits tighten (or, when the provider
 * itself reports a higher real limit for this key, replace) the seed.
 * The provider's own remaining/reset, when known, is honoured too:
 * remaining == 0 blocks until reset even if our local window has room.
 */
class RateLimiter(
    catalogueRpm: Int? = null,
) {
    private val callTimes = ArrayDeque<Long>()
    var effectiveRpm: Int? = catalogueRpm?.takeIf { it > 0 }
        private set
    var remainingRequests: Int? = null
        private set
    var resetAtMillis: Long? = null
        private set

    /** Fold one response's headers into what we know about this key. */
    @Synchronized
    fun learn(snapshot: RateLimitSnapshot, nowMillis: Long) {
        snapshot.learnedRpm?.takeIf { it > 0 }?.let { effectiveRpm = it }
        if (snapshot.remainingRequests != null) {
            remainingRequests = snapshot.remainingRequests
        }
        if (snapshot.resetAtMillis != null) {
            resetAtMillis = snapshot.resetAtMillis
        }
        if (snapshot.retryAfterMillis != null && snapshot.retryAfterMillis > 0) {
            val until = nowMillis + snapshot.retryAfterMillis
            if (until > (resetAtMillis ?: 0L)) resetAtMillis = until
            if (remainingRequests == null) remainingRequests = 0
        }
    }

    /**
     * Millis to wait before the next call may fire; 0 = fire now.
     * Pure check — call [recordCall] when the call actually fires.
     */
    @Synchronized
    fun waitMillis(nowMillis: Long): Long {
        var wait = 0L
        // Provider says the window is empty: wait for its reset.
        val remaining = remainingRequests
        val resetAt = resetAtMillis
        if (remaining != null && remaining <= 0 && resetAt != null &&
            resetAt > nowMillis
        ) {
            wait = maxOf(wait, resetAt - nowMillis)
        }
        // Local sliding window (60 s) at the effective RPM.
        val rpm = effectiveRpm
        if (rpm != null && rpm > 0) {
            prune(nowMillis)
            if (callTimes.size >= rpm) {
                val freesAt = callTimes.first() + WINDOW_MILLIS
                if (freesAt > nowMillis) {
                    // Cap at one window: a backwards clock jump must
                    // not turn this into an hours-long wait.
                    wait = maxOf(
                        wait,
                        minOf(freesAt - nowMillis, WINDOW_MILLIS),
                    )
                }
            }
        }
        return wait
    }

    /**
     * Atomic permit: 0 = permit granted AND call recorded (safe under
     * concurrent commands); >0 = wait that long, nothing recorded.
     */
    @Synchronized
    fun tryAcquire(nowMillis: Long): Long {
        val wait = waitMillis(nowMillis)
        if (wait == 0L) recordCall(nowMillis)
        return wait
    }

    /** Restore persisted call times after process death. */
    @Synchronized
    fun seedCallTimes(times: List<Long>, nowMillis: Long) {
        callTimes.clear()
        times.filter { it > nowMillis - WINDOW_MILLIS && it <= nowMillis }
            .sorted()
            .forEach { callTimes.addLast(it) }
    }

    /** Current window call times, for persistence. */
    @Synchronized
    fun callTimesSnapshot(nowMillis: Long): List<Long> {
        prune(nowMillis)
        return callTimes.toList()
    }

    /** Record a fired call in the local window. */
    @Synchronized
    fun recordCall(nowMillis: Long) {
        prune(nowMillis)
        callTimes.addLast(nowMillis)
        remainingRequests?.let { if (it > 0) remainingRequests = it - 1 }
    }

    private fun prune(nowMillis: Long) {
        while (callTimes.isNotEmpty() &&
            callTimes.first() <= nowMillis - WINDOW_MILLIS
        ) {
            callTimes.removeFirst()
        }
    }

    companion object {
        const val WINDOW_MILLIS = 60_000L
    }
}

/**
 * Wait-and-resume policy: unlimited rounds, never a retry storm.
 * Each round waits at least [MIN_WAIT_MILLIS], honours the earliest
 * known reset/cooldown, caps a single sleep at [MAX_RECHECK_MILLIS]
 * (so an unknown daily reset is rechecked periodically and Stop
 * stays responsive), and adds deterministic jitter so providers are
 * not hit in lockstep. There is deliberately NO round limit.
 */
object WaitResumePolicy {
    const val MIN_WAIT_MILLIS = 5_000L
    const val MAX_RECHECK_MILLIS = 15 * 60_000L

    /** Only these may enter wait-and-resume. Everything else is final. */
    fun isWaitable(failure: ProviderFailure): Boolean = when (failure.kind) {
        ProviderErrorKind.RATE_LIMITED,
        ProviderErrorKind.TRANSIENT,
        -> true
        ProviderErrorKind.AUTH,
        ProviderErrorKind.BAD_REQUEST,
        ProviderErrorKind.MALFORMED_RESPONSE,
        ProviderErrorKind.BLOCKED_LOCALLY,
        ProviderErrorKind.SAFETY_REFUSAL,
        -> false
    }

    /**
     * Wait before round [round] (1-based) retries the chain.
     * [earliestReadyAtMillis] is the soonest any route may work again
     * (cooldown/reset/circuit), or null when unknown (provider limit
     * with no published reset): then back off exponentially to the
     * recheck cap and keep going, unlimited.
     */
    fun waitMillis(
        round: Int,
        earliestReadyAtMillis: Long?,
        nowMillis: Long,
        jitterSeed: Long = 0L,
    ): Long {
        val untilReady = earliestReadyAtMillis
            ?.let { it - nowMillis }
            ?.takeIf { it > 0 }
        val base = untilReady ?: backoffMillis(round)
        val jitter = ((round * 7919L + jitterSeed) % 2_000L).coerceAtLeast(0L)
        return (base + jitter).coerceIn(MIN_WAIT_MILLIS, MAX_RECHECK_MILLIS)
    }

    /** Unknown-reset backoff: 30s, 1m, 2m, 4m … capped at recheck. */
    fun backoffMillis(round: Int): Long {
        var wait = 30_000L
        repeat((round - 1).coerceIn(0, 10)) {
            wait = minOf(wait * 2, MAX_RECHECK_MILLIS)
        }
        return wait
    }

    /** Plain-words bubble/Activity status for a wait. */
    fun statusLine(providerName: String, waitMillis: Long, round: Int): String {
        val seconds = (waitMillis + 999) / 1000
        val whenText = when {
            seconds < 90 -> "resumes in ${seconds}s"
            seconds < 5400 -> "resumes in about ${(seconds + 59) / 60} min"
            else -> "resumes in about ${(seconds + 3599) / 3600}h"
        }
        val roundText = if (round > 1) " (round $round, still trying)" else ""
        return "Waiting for $providerName limit, $whenText$roundText"
    }

    /** Plain-words learned-limit line for Provider Center. */
    fun learnedLine(learnedRpm: Int?, learnedRpd: Int?): String? = when {
        learnedRpm != null && learnedRpd != null ->
            "Limit learned from your key: $learnedRpm per minute, " +
                "$learnedRpd per day (provider limit; if the " +
                "provider says no, LETSDIVE switches or waits)."
        learnedRpm != null ->
            "Limit learned from your key: $learnedRpm requests per " +
                "minute. LETSDIVE stays inside it."
        learnedRpd != null ->
            "Provider limit learned from your key: $learnedRpd " +
                "requests per day. No app cap; LETSDIVE switches " +
                "or waits if the provider says no."
        else -> null
    }
}
