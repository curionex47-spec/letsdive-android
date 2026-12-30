package app.letsdive.core.provider

/**
 * Owner master fallback sequence + routing policy (Phase 11 follow-up).
 * Spend protection is ON permanently and invisible (no UI chips/toggles
 * for it): only verified-free exact models auto-route, an owner key is
 * always required, paid/unknown never auto-route, no credit purchase.
 * Unverified/research/trial providers: manual Test allowed; a recorded
 * Test pass is the verification gate for joining the auto chain.
 * Trial providers additionally need the owner's explicit per-provider
 * enable (default off). Capability routing (voice/OCR/embeddings) is
 * separate from this general-LLM sequence.
 */
object MasterSequence {
    /**
     * Exact default general-LLM order (18). Order is NOT permission:
     * research-only/trial/unverified entries auto-skip until
     * verified/test-passed (and trial explicitly enabled).
     */
    val AUTO_ORDER: List<String> = listOf(
        "gemini",            // 1
        "groq",              // 2
        "requesty",          // 3
        "openrouter",        // 4
        "cloudflare-workers-ai", // 5
        "zai-glm",           // 6 research-only gate
        "sambanova",         // 7
        "cerebras",          // 8 trial-gated
        "nvidia-nim",        // 9 trial-gated
        "alibaba-model-studio", // 10 trial, registry-only adapter
        "cohere",            // 11 trial-gated
        "opentyphoon",       // 12
        "scaleway",          // 13 trial-gated
        "anyapi",            // 14 research-only gate
        "llm7",              // 15 research-only gate
        "merkium",           // 16 research-only gate
        "api-airforce",      // 17 research-only gate
        "unorouter",         // 18 research-only gate
    )

    /** No auto-routing until the 9-point verification is complete. */
    val RESEARCH_ONLY: Set<String> = setOf(
        "zai-glm", "llm7", "anyapi", "merkium", "api-airforce", "unorouter",
    )

    /** Trial-credit providers: disabled unless owner explicitly enables. */
    val TRIAL_ONLY: Set<String> = setOf(
        "cerebras", "alibaba-model-studio", "nvidia-nim", "scaleway",
        "cohere", "deepgram", "deepgram-aura-tts", "assemblyai",
        "gladia", "sarvam",
    )

    fun sequenceIndex(providerId: String): Int =
        AUTO_ORDER.indexOf(providerId).takeIf { it >= 0 } ?: Int.MAX_VALUE
}

enum class VerificationState(val plainWords: String) {
    /** Exact model verified free (or free-with-limits) officially. */
    VERIFIED_FREE_EXACT("Free"),
    /** Free tier exists but exact quota unverifiable officially. */
    UNVERIFIED_QUOTA("Free — exact limit not confirmed"),
    RESEARCH_ONLY("Being checked — manual test only"),
    TRIAL("Free trial credit"),
    UNKNOWN("Cost not confirmed yet"),
    PAID("Paid"),
    /**
     * Phase 13: provider the owner added themselves (custom base URL
     * + key + model), tested green before saving. Cost stays honestly
     * unconfirmed, but the owner's explicit setup + test is consent
     * to route to it at their chosen chain position.
     */
    OWNER_CUSTOM("Added by you — cost depends on your account"),
}

object Verification {
    fun of(provider: ProviderProfile): VerificationState = when {
        provider.providerId.startsWith("custom-") ->
            VerificationState.OWNER_CUSTOM
        provider.providerId in MasterSequence.RESEARCH_ONLY ->
            VerificationState.RESEARCH_ONLY
        // Gemini/Groq: free tier real, exact free quota not officially
        // verifiable (per-project / conflicting reads). Honest gate:
        // auto-route only after an owner Test pass is recorded.
        provider.providerId == "gemini" || provider.providerId == "groq" ->
            VerificationState.UNVERIFIED_QUOTA
        provider.providerId in MasterSequence.TRIAL_ONLY ||
            provider.freeStatus == FreeStatus.TRIAL ->
            VerificationState.TRIAL
        provider.freeStatus == FreeStatus.PAID -> VerificationState.PAID
        provider.freeStatus == FreeStatus.UNKNOWN -> VerificationState.UNKNOWN
        else -> VerificationState.VERIFIED_FREE_EXACT
    }

    /**
     * Auto-route eligibility by verification. [testPassed] is a
     * recorded owner Test pass; [trialEnabled] the owner's explicit
     * per-trial-provider enable. Paid/unknown never auto-route.
     */
    fun autoEligible(
        provider: ProviderProfile,
        testPassed: Boolean,
        trialEnabled: Boolean,
    ): Boolean = when (of(provider)) {
        VerificationState.VERIFIED_FREE_EXACT -> true
        VerificationState.UNVERIFIED_QUOTA -> testPassed
        VerificationState.RESEARCH_ONLY -> testPassed
        VerificationState.TRIAL -> trialEnabled && testPassed
        VerificationState.OWNER_CUSTOM -> testPassed
        VerificationState.UNKNOWN, VerificationState.PAID -> false
    }

    fun skipReason(
        provider: ProviderProfile,
        testPassed: Boolean,
        trialEnabled: Boolean,
    ): String? = when {
        autoEligible(provider, testPassed, trialEnabled) -> null
        of(provider) == VerificationState.TRIAL && !trialEnabled ->
            "trial is off — enable it in Providers if you want it used"
        of(provider) == VerificationState.PAID -> "paid routes never auto-run"
        of(provider) == VerificationState.UNKNOWN ->
            "cost not confirmed — never auto-runs"
        else -> "needs a successful Test first"
    }
}

/** Permanent failures quarantine the route until key re-save/Test pass. */
object Quarantine {
    val PERMANENT_KINDS = setOf(
        ProviderErrorKind.AUTH,
        ProviderErrorKind.BAD_REQUEST,
        ProviderErrorKind.MALFORMED_RESPONSE,
    )

    fun isQuarantined(health: ProviderHealth?): Boolean =
        health?.lastErrorKind?.let { kind ->
            PERMANENT_KINDS.any { it.name == kind }
        } == true
}

/**
 * Circuit breaker: opens after [FAILURE_THRESHOLD] consecutive failures,
 * half-open probe allowed after [OPEN_MILLIS] (route rejoins in its
 * sequence position; one success closes it via health reset).
 */
object CircuitBreaker {
    const val FAILURE_THRESHOLD = 3
    const val OPEN_MILLIS = 5 * 60_000L

    enum class State { CLOSED, OPEN, HALF_OPEN }

    fun state(health: ProviderHealth?, nowMillis: Long): State {
        if (health == null || health.consecutiveFailures < FAILURE_THRESHOLD) {
            return State.CLOSED
        }
        val last = health.lastCheckMillis ?: return State.OPEN
        return if (nowMillis - last >= OPEN_MILLIS) State.HALF_OPEN
        else State.OPEN
    }

    fun allows(health: ProviderHealth?, nowMillis: Long): Boolean =
        state(health, nowMillis) != State.OPEN
}

/** Refusals/safety stops are never bypassed by switching providers. */
object RefusalDetector {
    private val patterns = listOf(
        "i can't help with that", "i cannot help with that",
        "i can't assist", "i cannot assist", "i'm not able to help",
        "i am not able to help", "i won't be able to help",
        "against my safety", "safety policy",
    )

    fun isRefusal(text: String): Boolean {
        val lower = text.lowercase()
        return patterns.any { it in lower }
    }
}

/**
 * Upstream dedup for gateways (Requesty/OpenRouter): record the
 * upstream model family actually attempted/returned in this task and
 * do not re-try the same upstream family via another gateway.
 */
object UpstreamDedup {
    val GATEWAYS = setOf("requesty", "openrouter", "anyapi", "unorouter")

    /** Normalised family token, e.g. "gpt-oss-120b", "gemma-4-31b". */
    fun familyOf(modelId: String): String =
        modelId.lowercase()
            .substringAfterLast('/')
            .removeSuffix(":free")
            .removeSuffix("-it")
            .removeSuffix("-instruct")

    fun shouldSkip(
        candidateProviderId: String,
        candidateModelId: String,
        attemptedFamilies: Set<String>,
    ): Boolean =
        candidateProviderId in GATEWAYS &&
            familyOf(candidateModelId) in attemptedFamilies
}

enum class TaskType {
    GENERAL, REASONING, UI, CODING, TOOLS, JSON, RESEARCH,
    LONG_CONTEXT, ENGLISH, HINDI, HINGLISH, LATENCY, RELIABILITY,
    VISION,
}

/**
 * Data-driven model ranking within a provider for a task type.
 * Score = capability fit + context + cost + published quota +
 * reliability/latency from health. Higher is better. Documented in
 * docs/PROVIDER_ROUTING_POLICY.md.
 */
object ModelRanking {
    fun score(
        model: ModelProfile,
        taskType: TaskType,
        health: ProviderHealth?,
    ): Int {
        var score = 0
        when (taskType) {
            TaskType.GENERAL, TaskType.ENGLISH -> {
                if (Capability.REASONING in model.capabilities) score += 20
                if (Capability.TEXT in model.capabilities) score += 10
            }
            TaskType.REASONING, TaskType.RESEARCH, TaskType.CODING -> {
                if (Capability.REASONING in model.capabilities) score += 35
                if (Capability.TOOL_CALLING in model.capabilities) score += 5
            }
            TaskType.UI -> {
                if (Capability.VISION in model.capabilities) score += 25
                if (Capability.STRUCTURED_OUTPUT in model.capabilities) score += 15
            }
            TaskType.HINDI, TaskType.HINGLISH -> {
                // No verified per-model Hindi/Hinglish matrix exists;
                // score only on general text ability, honestly.
                if (Capability.TEXT in model.capabilities) score += 10
            }
            TaskType.LATENCY -> {
                val l = health?.lastLatencyMs
                if (l != null) score += (30 - (l / 200).toInt()).coerceAtLeast(0)
            }
            TaskType.RELIABILITY -> {
                score -= (health?.consecutiveFailures ?: 0) * 10
                if (health?.lastSuccessMillis != null) score += 15
            }
            TaskType.JSON -> {
                if (Capability.STRUCTURED_OUTPUT in model.capabilities) score += 40
                if (Capability.TEXT in model.capabilities) score += 10
            }
            TaskType.TOOLS -> {
                if (Capability.TOOL_CALLING in model.capabilities) score += 40
                if (Capability.REASONING in model.capabilities) score += 10
            }
            TaskType.VISION -> {
                if (Capability.VISION in model.capabilities) score += 40
            }
            TaskType.LONG_CONTEXT -> {
                score += ((model.contextTokens ?: 0) / 8192).coerceAtMost(40)
            }
        }
        score += when (model.freeStatus) {
            FreeStatus.VERIFIED_FREE -> 15
            FreeStatus.FREE_LIMITED -> 12
            FreeStatus.TRIAL -> 4
            FreeStatus.UNKNOWN -> 0
            FreeStatus.PAID -> -50
        }
        score += ((model.publishedFreeRpd ?: 0) / 50).coerceAtMost(10)
        score -= (health?.consecutiveFailures ?: 0) * 5
        val latency = health?.lastLatencyMs
        if (latency != null) score -= (latency / 2000).toInt().coerceAtMost(10)
        return score
    }

    fun best(
        models: List<ModelProfile>,
        taskType: TaskType,
        health: ProviderHealth?,
    ): ModelProfile? = models.maxByOrNull { score(it, taskType, health) }
}

/**
 * Bounded, redacted context-continuity handoff for a provider switch:
 * task/checkpoint/observation/criteria/journal/next steps are derived
 * from the messages already in the prompt, secrets scrubbed, with an
 * idempotency marker so completed external actions are not repeated.
 */
data class HandoffPackage(
    val text: String,
    val idempotencyMarker: String,
)

object Handoff {
    const val MAX_CHARS = 2_000

    fun build(
        messages: List<ChatMessage>,
        fromProvider: String,
        toProvider: String,
        completedActions: List<String> = emptyList(),
    ): HandoffPackage {
        val joined = messages.joinToString("\n") { "${it.role}: ${it.content}" }
        val marker = "handoff-" + joined.hashCode().toUInt().toString(16)
        val checkpoint = Redactor.scrub(joined).take(MAX_CHARS)
        val done = completedActions
            .map { Redactor.scrub(it).take(120) }
            .take(10)
        val text = buildString {
            append("Continuing the same task after switching AI ")
            append("($fromProvider -> $toProvider). ")
            append("Idempotency marker: $marker. ")
            append(
                "Do NOT repeat any external action already completed; " +
                    "continue from the checkpoint below.\n",
            )
            if (done.isNotEmpty()) {
                append("Already completed (do not repeat): ")
                append(done.joinToString("; "))
                append("\n")
            }
            append("Checkpoint (task, observations, criteria, journal, ")
            append("next steps as recorded so far):\n")
            append(checkpoint)
        }
        return HandoffPackage(Redactor.scrub(text), marker)
    }

    /** Messages for the next provider: handoff system note + originals. */
    fun messagesFor(
        messages: List<ChatMessage>,
        fromProvider: String,
        toProvider: String,
        completedActions: List<String> = emptyList(),
    ): List<ChatMessage> =
        listOf(
            ChatMessage(
                "system",
                build(messages, fromProvider, toProvider, completedActions).text,
            ),
        ) + messages
}

data class AttemptRecord(
    val providerId: String,
    val outcome: String,
    val latencyMs: Long?,
    val jsonValid: Boolean?,
)

/** Health metrics from ledger-style attempt records. */
data class HealthMetrics(
    val attempts: Int,
    val successes: Int,
    val successRate: Double,
    val rateLimited: Int,
    val timeouts: Int,
    val p50LatencyMs: Long?,
    val p95LatencyMs: Long?,
    val jsonValidityRate: Double?,
) {
    companion object {
        fun from(records: List<AttemptRecord>): HealthMetrics {
            val latencies = records.mapNotNull { it.latencyMs }.sorted()
            fun percentile(p: Double): Long? {
                if (latencies.isEmpty()) return null
                val index = ((latencies.size - 1) * p).toInt()
                return latencies[index]
            }
            val jsonRecords = records.mapNotNull { it.jsonValid }
            return HealthMetrics(
                attempts = records.size,
                successes = records.count { it.outcome == "SUCCESS" },
                successRate = if (records.isEmpty()) 0.0
                else records.count { it.outcome == "SUCCESS" }
                    .toDouble() / records.size,
                rateLimited = records.count { it.outcome == "RATE_LIMITED" },
                timeouts = records.count { it.outcome == "TRANSIENT" },
                p50LatencyMs = percentile(0.50),
                p95LatencyMs = percentile(0.95),
                jsonValidityRate = if (jsonRecords.isEmpty()) null
                else jsonRecords.count { it }.toDouble() / jsonRecords.size,
            )
        }
    }
}
