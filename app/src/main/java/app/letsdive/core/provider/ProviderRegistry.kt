package app.letsdive.core.provider

import app.letsdive.core.zerospend.Decision
import app.letsdive.core.zerospend.PricingState
import app.letsdive.core.zerospend.Route
import app.letsdive.core.zerospend.ZeroSpendFirewall

/**
 * Typed provider/model registry + routing policy (spec §8.1, §8.4, Phase 5).
 * Pure Kotlin: no Android, no network. Every route must still pass
 * [ZeroSpendFirewall.evaluate] immediately before a request is sent; the
 * router only *selects*, it never authorises spending.
 *
 * Registry entries are data verified against official sources on the date in
 * [ProviderProfile.lastVerifiedDate]. See docs/PROVIDER_REGISTRY.md for the
 * source table. Anything not verified free is [PricingState.UNKNOWN] and
 * therefore blocked by the firewall in both modes.
 */

enum class Capability {
    TEXT, REASONING, VISION, TOOL_CALLING, STRUCTURED_OUTPUT, STREAMING,
    EMBEDDINGS, TRANSCRIPTION, TTS,
}

/** How much trust a route's data handling has earned (§8.4, §13). */
enum class PrivacyClass {
    /** Provider states prompts are not used to improve/train models. */
    NO_TRAINING,
    /** Free/unpaid tier: content may be used to improve products, human review possible. */
    MAY_TRAIN,
    /** Data handling varies by underlying provider or is not verified. */
    UNKNOWN,
}

enum class DataSensitivity { PUBLIC, PERSONAL, SENSITIVE }

data class ModelProfile(
    val modelId: String,
    val displayName: String,
    val capabilities: Set<Capability>,
    val pricingState: PricingState,
    /** Officially published free requests/day; null = not reliably published. */
    val publishedFreeRpd: Int? = null,
    val publishedFreeRpm: Int? = null,
    val contextTokens: Int? = null,
    val trialExpiresAtMillis: Long? = null,
    val note: String = "",
)

data class ProviderProfile(
    val providerId: String,
    val displayName: String,
    /** Official HTTPS host; the adapter refuses any other host. */
    val apiHost: String,
    val docsUrl: String,
    val pricingUrl: String,
    val consoleUrl: String,
    val privacyClass: PrivacyClass,
    val privacySummary: String,
    /** True only when an official source says no card/payment is needed for the free route. */
    val cardRequiredForFree: Boolean?,
    val regionNote: String,
    val lastVerifiedDate: String,
    val models: List<ModelProfile>,
    /** Whether a real adapter is implemented for this provider in this build. */
    val adapterImplemented: Boolean,
)

data class ProviderHealth(
    val providerId: String,
    val lastCheckMillis: Long? = null,
    val lastSuccessMillis: Long? = null,
    val lastLatencyMs: Long? = null,
    val consecutiveFailures: Int = 0,
    /** Epoch millis until which the route is cooling down after a 429. */
    val cooldownUntilMillis: Long = 0,
    val lastErrorKind: String? = null,
)

object ProviderRegistry {
    const val VERIFIED_DATE = "2026-12-19"

    val OPENROUTER = ProviderProfile(
        providerId = "openrouter",
        displayName = "OpenRouter (free routes)",
        apiHost = "openrouter.ai",
        docsUrl = "https://openrouter.ai/docs/guides/routing/routers/free-router",
        pricingUrl = "https://openrouter.ai/collections/free-models",
        consoleUrl = "https://openrouter.ai/keys",
        privacyClass = PrivacyClass.UNKNOWN,
        privacySummary = "Prompts are forwarded to the underlying model provider; " +
            "data handling varies by provider and is not verified per-route. " +
            "Treat as non-sensitive content only.",
        cardRequiredForFree = false,
        regionNote = "No India-specific restriction found in official docs checked; " +
            "account eligibility is confirmed only at signup.",
        lastVerifiedDate = VERIFIED_DATE,
        models = listOf(
            ModelProfile(
                modelId = "openrouter/free",
                displayName = "Free Models Router",
                capabilities = setOf(Capability.TEXT, Capability.REASONING),
                pricingState = PricingState.VERIFIED_FREE,
                publishedFreeRpd = 50,
                publishedFreeRpm = 20,
                note = "Routes each request to a currently-available free model; " +
                    "response names the actual model. :free variants are capped " +
                    "at 20 RPM / 50 RPD without a credit purchase (official " +
                    "free-models page). Failed attempts count toward the cap.",
            ),
        ),
        adapterImplemented = true,
    )

    val GEMINI = ProviderProfile(
        providerId = "gemini",
        displayName = "Google Gemini API",
        apiHost = "generativelanguage.googleapis.com",
        docsUrl = "https://aistudio.google.com/docs/pricing",
        pricingUrl = "https://aistudio.google.com/docs/pricing",
        consoleUrl = "https://aistudio.google.com/api-keys",
        privacyClass = PrivacyClass.MAY_TRAIN,
        privacySummary = "Free (unpaid) tier: Google states content is used to " +
            "improve products and human reviewers may read input/output. " +
            "Official terms: do not submit sensitive/confidential/personal " +
            "information to unpaid services.",
        cardRequiredForFree = false,
        regionNote = "Free tier exists for new AI Studio projects; some projects " +
            "may need verification. Exact per-project limits are shown only " +
            "inside AI Studio, not published as a public table.",
        lastVerifiedDate = VERIFIED_DATE,
        models = listOf(
            ModelProfile(
                modelId = "gemini-3.5-flash-lite",
                displayName = "Gemini 3.5 Flash-Lite",
                capabilities = setOf(Capability.TEXT, Capability.VISION, Capability.REASONING),
                // Free input/output verified on the official pricing page, but
                // the exact free RPM/RPD is not published there (per-project in
                // AI Studio). Until the owner confirms their project's limits,
                // the route stays UNKNOWN = blocked, never guessed.
                pricingState = PricingState.UNKNOWN,
                note = "Free-tier input/output verified 2026-12-19; exact free " +
                    "quota unpublished, so disabled in Zero-Spend until verified " +
                    "from the owner's AI Studio rate-limit page.",
            ),
        ),
        adapterImplemented = false,
    )

    val GROQ = ProviderProfile(
        providerId = "groq",
        displayName = "Groq",
        apiHost = "api.groq.com",
        docsUrl = "https://console.groq.com/docs/rate-limits",
        pricingUrl = "https://console.groq.com/docs/billing-faqs",
        consoleUrl = "https://console.groq.com/keys",
        privacyClass = PrivacyClass.UNKNOWN,
        privacySummary = "Data-retention/training terms for the free tier were " +
            "not verified from an official source in this pass.",
        cardRequiredForFree = false,
        regionNote = "Official billing FAQ confirms a Free tier exists and a " +
            "payment method is needed only to upgrade to Developer; India " +
            "billing thresholds are documented for the paid tier.",
        lastVerifiedDate = VERIFIED_DATE,
        models = listOf(
            ModelProfile(
                modelId = "openai/gpt-oss-20b",
                displayName = "GPT-OSS 20B (Groq)",
                capabilities = setOf(Capability.TEXT, Capability.REASONING, Capability.TOOL_CALLING),
                // The official rate-limits page fetched 2026-12-19 labels its
                // table as Developer-plan base limits; free-tier per-model
                // limits could not be confirmed from that page. UNKNOWN =
                // blocked until verified from the owner's console limits page.
                pricingState = PricingState.UNKNOWN,
                contextTokens = 131_072,
                note = "Free tier exists (official billing FAQ); exact free " +
                    "per-model quota unverified, so disabled in Zero-Spend.",
            ),
        ),
        adapterImplemented = true,
    )

    val ALL: List<ProviderProfile> = listOf(OPENROUTER, GEMINI, GROQ)

    fun provider(id: String): ProviderProfile? = ALL.firstOrNull { it.providerId == id }

    fun model(providerId: String, modelId: String): ModelProfile? =
        provider(providerId)?.models?.firstOrNull { it.modelId == modelId }
}

/** Local usage snapshot the router/firewall reason about. */
data class RouteUsage(
    /** Requests recorded locally today (local estimate, labelled as such). */
    val requestsToday: Int,
    /** Owner-configured conservative local daily cap. */
    val localDailyCap: Int,
    /** Requests held back for essential operations (§8.3 reserve). */
    val reserveRequests: Int = 0,
) {
    /**
     * Effective ceiling for the firewall: the smaller of the published free
     * RPD (when known) and the local cap, minus the reserve. Null when
     * neither bound is known — the firewall then blocks (QUOTA_UNKNOWN).
     */
    fun effectiveLimit(publishedFreeRpd: Int?): Int? {
        val bounds = listOfNotNull(publishedFreeRpd, localDailyCap.takeIf { it > 0 })
        if (bounds.isEmpty()) return null
        return (bounds.min() - reserveRequests).coerceAtLeast(0)
    }
}

fun ModelProfile.toRoute(providerId: String, usage: RouteUsage): Route = Route(
    providerId = providerId,
    modelId = modelId,
    pricingState = pricingState,
    trialExpiresAtMillis = trialExpiresAtMillis,
    balanceConfirmed = false,
    quotaUsed = usage.requestsToday,
    quotaLimit = usage.effectiveLimit(publishedFreeRpd),
)

data class RoutingRequest(
    val requiredCapabilities: Set<Capability> = setOf(Capability.TEXT),
    val sensitivity: DataSensitivity = DataSensitivity.PERSONAL,
    val preferredProviderId: String? = null,
)

sealed interface RoutingDecision {
    data class Selected(
        val provider: ProviderProfile,
        val model: ModelProfile,
        val reasons: List<String>,
    ) : RoutingDecision

    /** No route may be used. The task pauses; there is no paid fallback. */
    data class Paused(val reasons: List<String>) : RoutingDecision
}

object ProviderRouter {

    /**
     * Select a route by: capability → adapter present → privacy class vs
     * sensitivity → Zero-Spend firewall (pricing + quota) → cooldown →
     * health/latency → owner preference. Deterministic and unit-tested.
     */
    fun route(
        request: RoutingRequest,
        providers: List<ProviderProfile>,
        usageByProvider: Map<String, RouteUsage>,
        healthByProvider: Map<String, ProviderHealth>,
        zeroSpendEnabled: Boolean,
        nowMillis: Long,
    ): RoutingDecision {
        val rejections = mutableListOf<String>()
        data class Candidate(
            val provider: ProviderProfile,
            val model: ModelProfile,
            val score: Long,
        )
        val candidates = mutableListOf<Candidate>()

        for (provider in providers) {
            for (model in provider.models) {
                val label = "${provider.providerId}/${model.modelId}"
                if (!provider.adapterImplemented) {
                    rejections += "$label: no adapter in this build."
                    continue
                }
                if (!model.capabilities.containsAll(request.requiredCapabilities)) {
                    rejections += "$label: missing capability " +
                        (request.requiredCapabilities - model.capabilities).joinToString()
                    continue
                }
                if (!privacyAllows(provider.privacyClass, request.sensitivity)) {
                    rejections += "$label: privacy class ${provider.privacyClass} " +
                        "does not allow ${request.sensitivity} content."
                    continue
                }
                val usage = usageByProvider[provider.providerId]
                    ?: RouteUsage(requestsToday = 0, localDailyCap = 0)
                when (val d = ZeroSpendFirewall.evaluate(
                    model.toRoute(provider.providerId, usage), zeroSpendEnabled, nowMillis,
                )) {
                    is Decision.Block -> {
                        rejections += "$label: blocked (${d.reason})."
                        continue
                    }
                    Decision.Allow -> Unit
                }
                val health = healthByProvider[provider.providerId]
                if (health != null && health.cooldownUntilMillis > nowMillis) {
                    rejections += "$label: cooling down after rate limit."
                    continue
                }
                var score = 0L
                if (provider.providerId == request.preferredProviderId) score -= 1_000_000L
                score += (health?.consecutiveFailures ?: 0) * 10_000L
                score += (health?.lastLatencyMs ?: 5_000L).coerceIn(0, 60_000)
                candidates += Candidate(provider, model, score)
            }
        }

        val best = candidates.minByOrNull { it.score }
            ?: return RoutingDecision.Paused(
                listOf("No verified-free route is currently usable. The task " +
                    "pauses safely; LETSDIVE never falls back to a paid route.") +
                    rejections,
            )
        return RoutingDecision.Selected(
            provider = best.provider,
            model = best.model,
            reasons = listOf(
                "Capabilities ${request.requiredCapabilities} satisfied.",
                "Pricing ${best.model.pricingState}; local quota check passed.",
                "Privacy class ${best.provider.privacyClass} allows ${request.sensitivity}.",
            ) + rejections.map { "Not selected — $it" },
        )
    }

    fun privacyAllows(privacy: PrivacyClass, sensitivity: DataSensitivity): Boolean =
        when (sensitivity) {
            DataSensitivity.PUBLIC -> true
            // Personal content may go to a known may-train free tier only with
            // the owner's explicit route choice; the router default allows it
            // but the UI must disclose it. Sensitive content never leaves to
            // anything short of a verified no-training route.
            DataSensitivity.PERSONAL -> true
            DataSensitivity.SENSITIVE -> privacy == PrivacyClass.NO_TRAINING
        }
}
