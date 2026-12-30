package app.letsdive.core.provider

/**
 * Sequential, capability-aware fallback in the owner's master sequence
 * (see [MasterSequence]). Recoverable failures (429/quota, 5xx,
 * timeout/network) move to the next provider; permanent failures
 * (auth/model/endpoint/schema) quarantine the route; refusal,
 * cancellation and safety stops are NEVER bypassed by switching.
 * Bounded attempts + circuit breaker. Pure logic, unit-tested.
 */
data class ChainCandidate(
    val provider: ProviderProfile,
    val model: ModelProfile?,
    val hasKey: Boolean,
    val usage: RouteUsage,
    val health: ProviderHealth? = null,
    /** Recorded owner Test pass (verification gate). */
    val testPassed: Boolean = false,
    /** Owner explicitly enabled this trial provider (default off). */
    val trialEnabled: Boolean = false,
    /** Cloudflare account ID saved (position 5 needs it). */
    val accountIdPresent: Boolean = false,
    /** Owner manual rank override; null = master sequence position. */
    val manualRank: Int? = null,
)

data class SkippedRoute(val providerId: String, val reason: String)

data class ChainResult(
    val chain: List<ChainCandidate>,
    val skipped: List<SkippedRoute>,
) {
    /** Plain-words routing explanation for the owner. */
    fun explanation(): String = buildString {
        if (chain.isEmpty()) {
            append("No AI is ready to auto-run right now.")
        } else {
            append("Primary: ${chain.first().provider.displayName}")
            chain.drop(1).firstOrNull()?.let {
                append(". Next fallback: ${it.provider.displayName}")
            }
            append(". Order: ")
            append(chain.joinToString(" → ") { it.provider.displayName })
            append(".")
        }
        if (skipped.isNotEmpty()) {
            append(" Skipped: ")
            append(skipped.joinToString("; ") {
                "${it.providerId} (${it.reason})"
            })
            append(".")
        }
    }
}

object FallbackChain {
    const val MAX_ATTEMPTS = 5

    fun order(
        candidates: List<ChainCandidate>,
        preferredProviderId: String?,
        requiredCapabilities: Set<Capability> = setOf(Capability.TEXT),
        sensitivity: DataSensitivity = DataSensitivity.PERSONAL,
        nowMillis: Long,
    ): List<ChainCandidate> = orderWithReasons(
        candidates, preferredProviderId, requiredCapabilities,
        sensitivity, nowMillis,
    ).chain

    fun orderWithReasons(
        candidates: List<ChainCandidate>,
        preferredProviderId: String?,
        requiredCapabilities: Set<Capability> = setOf(Capability.TEXT),
        sensitivity: DataSensitivity = DataSensitivity.PERSONAL,
        nowMillis: Long,
    ): ChainResult {
        val skipped = mutableListOf<SkippedRoute>()
        val eligible = mutableListOf<ChainCandidate>()
        for (c in candidates) {
            val reason = skipReason(
                c, requiredCapabilities, sensitivity, nowMillis,
            )
            if (reason == null) eligible += c
            else skipped += SkippedRoute(c.provider.providerId, reason)
        }
        // Owner manual order wins where set; otherwise the exact master
        // sequence. A manually chosen, test-passed non-sequence provider
        // may lead (manual use), then the sequence continues.
        val sorted = eligible.sortedWith(
            compareBy<ChainCandidate> {
                it.manualRank ?: MasterSequence.sequenceIndex(it.provider.providerId)
            }.thenBy { it.provider.displayName },
        )
        val manualPrimary = sorted.firstOrNull {
            it.provider.providerId == preferredProviderId &&
                it.manualRank == null
        }
        val ordered = if (manualPrimary != null) {
            listOf(manualPrimary) + sorted.filter { it !== manualPrimary }
        } else {
            sorted
        }
        return ChainResult(ordered.take(MAX_ATTEMPTS), skipped)
    }

    fun skipReason(
        c: ChainCandidate,
        requiredCapabilities: Set<Capability>,
        sensitivity: DataSensitivity,
        nowMillis: Long,
    ): String? {
        val provider = c.provider
        val model = c.model ?: return "no model catalogued"
        if (!provider.isChatUsable) return "not connected in this version yet"
        if (provider.providerId == "cloudflare-workers-ai" &&
            !c.accountIdPresent
        ) {
            return "needs account ID setup"
        }
        if (!c.hasKey) return "no key saved"
        if (!model.capabilities.containsAll(requiredCapabilities)) {
            return "missing capability"
        }
        if (!ProviderRouter.privacyAllows(provider.privacyClass, sensitivity)) {
            return "privacy class does not allow this content"
        }
        Verification.skipReason(provider, c.testPassed, c.trialEnabled)
            ?.let { return it }
        if (Quarantine.isQuarantined(c.health)) {
            return "quarantined after a permanent failure — re-save the " +
                "key or run Test"
        }
        if (!CircuitBreaker.allows(c.health, nowMillis)) {
            return "resting after repeated failures"
        }
        if ((c.health?.cooldownUntilMillis ?: 0L) > nowMillis) {
            return "cooling down after a rate limit"
        }
        if (c.usage.exhausted(model.publishedFreeRpd) ||
            (c.health?.learnedRpd?.let { c.usage.requestsToday >= it } == true)
        ) {
            return "daily limit reached"
        }
        return null
    }

    /**
     * Recoverable -> next provider. Permanent -> quarantine + next.
     * Refusal/safety/local-block -> stop, never bypass.
     */
    fun shouldSwitch(failure: ProviderFailure): Boolean = when (failure.kind) {
        ProviderErrorKind.RATE_LIMITED,
        ProviderErrorKind.TRANSIENT,
        ProviderErrorKind.AUTH,
        ProviderErrorKind.BAD_REQUEST,
        ProviderErrorKind.MALFORMED_RESPONSE,
        -> true
        ProviderErrorKind.SAFETY_REFUSAL,
        ProviderErrorKind.BLOCKED_LOCALLY,
        -> false
    }

    fun switchMessage(next: ProviderProfile): String =
        "Switching to ${next.displayName}…"

    /**
     * v1.5.1 wait-and-resume: if this candidate is otherwise eligible
     * but blocked only by something time heals (429 cooldown, circuit
     * rest, daily limit), the epoch millis it may work again. Null
     * when eligible now OR permanently ineligible (no key, missing
     * capability, privacy, verification, quarantine) — waiting never
     * bypasses those.
     */
    fun waitableReadyAt(c: ChainCandidate, nowMillis: Long): Long? {
        val provider = c.provider
        val model = c.model ?: return null
        if (!provider.isChatUsable || !c.hasKey) return null
        if (provider.providerId == "cloudflare-workers-ai" &&
            !c.accountIdPresent
        ) {
            return null
        }
        if (Verification.skipReason(provider, c.testPassed, c.trialEnabled) != null) {
            return null
        }
        if (Quarantine.isQuarantined(c.health)) return null
        var readyAt: Long? = null
        val cooldown = c.health?.cooldownUntilMillis ?: 0L
        if (cooldown > nowMillis) readyAt = cooldown
        if (!CircuitBreaker.allows(c.health, nowMillis)) {
            val restUntil = (c.health?.lastCheckMillis ?: nowMillis) +
                CircuitBreaker.OPEN_MILLIS
            readyAt = maxOf(readyAt ?: 0L, restUntil)
        }
        val dailyExhausted = c.usage.exhausted(model.publishedFreeRpd) ||
            (c.health?.learnedRpd?.let { c.usage.requestsToday >= it } == true)
        if (dailyExhausted) {
            val reset = c.health?.limitResetAtMillis
                ?.takeIf { it > nowMillis }
                ?: (QuotaMath.dayStartMillis(QuotaMath.epochDay(nowMillis)) +
                    QuotaMath.DAY_MILLIS)
            readyAt = maxOf(readyAt ?: 0L, reset)
        }
        return readyAt
    }
}
