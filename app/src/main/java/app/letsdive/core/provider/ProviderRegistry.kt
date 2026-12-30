package app.letsdive.core.provider

import app.letsdive.core.zerospend.PricingState
import app.letsdive.core.zerospend.Route

/**
 * Typed provider catalogue (51 entries) + routing policy.
 * Roadmap v6 §9 / Ultra Master Prompt §8, with the owner's later
 * directives applied: saving a key is the owner's consent to use that
 * provider, any keyed provider with an adapter is usable (Gemini
 * included), free models are preferred, a provider is never called
 * without a key, and a local daily limit pauses or falls back instead
 * of ever surprising the owner. The mechanism is invisible in the UI;
 * details state cost in plain words. See docs/PROVIDER_REGISTRY.md and
 * docs/ZERO_SPEND_FIREWALL.md (internal name only).
 *
 * Every entry was checked against official docs/pricing on
 * [ProviderRegistry.LAST_CHECKED]. Endpoints/models are recorded only
 * where verified; anything unverified is null/UNKNOWN, never guessed.
 * Pure Kotlin: no Android, no network.
 */

enum class Capability {
    TEXT, REASONING, VISION, TOOL_CALLING, STRUCTURED_OUTPUT, STREAMING,
    EMBEDDINGS, RERANK, TRANSCRIPTION, TTS, REALTIME_VOICE, OCR,
    VAD, WAKE_WORD, SEARCH,
}

/** How much trust a route's data handling has earned. */
enum class PrivacyClass {
    /** Provider states prompts are not used to improve/train models. */
    NO_TRAINING,
    /** Free/unpaid tier: content may be used to improve products. */
    MAY_TRAIN,
    /** Varies by underlying provider, on-device, or not verified. */
    UNKNOWN,
}

enum class DataSensitivity { PUBLIC, PERSONAL, SENSITIVE }

enum class ProviderCategory(val label: String) {
    GENERAL_AI("General AI"),
    SPEECH("Speech"),
    EMBEDDINGS_SEARCH("Embeddings & search"),
    OCR_DOCUMENTS("OCR & documents"),
    LOCAL_OFFLINE("On this phone"),
}

/** Cost truth, in the words the UI shows. */
enum class FreeStatus(val plainWords: String) {
    VERIFIED_FREE("Free"),
    FREE_LIMITED("Free with limits"),
    TRIAL("Free trial credit"),
    PAID("Paid"),
    UNKNOWN("Cost not confirmed yet"),
}

enum class IntegrationStatus(val plainWords: String) {
    /** Chat adapter implemented; usable with a saved key. */
    CHAT_ADAPTER("Ready — add your key"),
    /** Simple REST adapter implemented (speech/embeddings/OCR). */
    REST_ADAPTER("Ready — add your key"),
    /** Works on-device, no key (sibling wires the voice surface). */
    LOCAL_WORKING("Works on this phone"),
    /** Catalogued honestly; no adapter in this build. */
    REGISTRY_ONLY("Not connected in this version yet"),
    /** Local engine evaluated; binary/model not bundled. */
    NOT_BUNDLED("Not included in this version yet"),
}

data class ModelProfile(
    val modelId: String,
    val displayName: String,
    val capabilities: Set<Capability>,
    val pricingState: PricingState,
    val freeStatus: FreeStatus = FreeStatus.UNKNOWN,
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
    /** Official HTTPS host; adapters refuse any other host. "" = local. */
    val apiHost: String,
    val docsUrl: String,
    val pricingUrl: String,
    val consoleUrl: String,
    val privacyClass: PrivacyClass,
    val privacySummary: String,
    /** True only when an official source says a card is needed for free use. */
    val cardRequiredForFree: Boolean?,
    val regionNote: String,
    val lastVerifiedDate: String,
    val models: List<ModelProfile>,
    /** Whether a real chat adapter is implemented in this build. */
    val adapterImplemented: Boolean,
    val category: ProviderCategory = ProviderCategory.GENERAL_AI,
    val freeStatus: FreeStatus = FreeStatus.UNKNOWN,
    val integration: IntegrationStatus = IntegrationStatus.REGISTRY_ONLY,
    /** Verified endpoint URL; null when not verified / not applicable. */
    val endpoint: String? = null,
    /** SecureKeyStore id holding this entry's key (shared for families). */
    val keyProviderId: String = providerId,
    val needsKey: Boolean = true,
    /** One plain-words line for the card/details. */
    val plainNote: String = "",
    val authNote: String = "API key in Authorization header",
) {
    val defaultModel: ModelProfile? get() = models.firstOrNull()
    val isChatUsable: Boolean
        get() = adapterImplemented && integration == IntegrationStatus.CHAT_ADAPTER
}

data class ProviderHealth(
    val providerId: String,
    val lastCheckMillis: Long? = null,
    val lastSuccessMillis: Long? = null,
    val lastLatencyMs: Long? = null,
    val consecutiveFailures: Int = 0,
    /** Epoch millis until which the route is cooling down after a 429. */
    val cooldownUntilMillis: Long = 0,
    val lastErrorKind: String? = null,
    /** v1.5.1: limits learned from this key's own response headers. */
    val learnedRpm: Int? = null,
    val learnedRpd: Int? = null,
    val limitResetAtMillis: Long? = null,
    val remainingRequests: Int? = null,
) {
    /** Auth failure marks the provider; skipped until the key is re-saved. */
    val authFailed: Boolean get() = lastErrorKind == ProviderErrorKind.AUTH.name
}

/** Local usage snapshot the router/fallback reason about. */
data class RouteUsage(
    /** Requests recorded locally today (local estimate, labelled as such). */
    val requestsToday: Int,
    /** Owner-configured conservative local daily cap. */
    val localDailyCap: Int,
    /** Requests held back for essential operations. */
    val reserveRequests: Int = 0,
) {
    /**
     * Effective daily ceiling: the smaller of the published free RPD
     * (when known) and the local cap, minus the reserve. Null when
     * neither bound is known (no local cap set and no published quota):
     * the owner's saved key is then the consent boundary.
     */
    fun effectiveLimit(publishedFreeRpd: Int?): Int? {
        val bounds = listOfNotNull(publishedFreeRpd, localDailyCap.takeIf { it > 0 })
        if (bounds.isEmpty()) return null
        return (bounds.min() - reserveRequests).coerceAtLeast(0)
    }

    fun exhausted(publishedFreeRpd: Int?): Boolean {
        val limit = effectiveLimit(publishedFreeRpd) ?: return false
        return requestsToday >= limit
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

    /** No route may be used right now; the task pauses honestly. */
    data class Paused(val reasons: List<String>) : RoutingDecision
}

object ProviderRouter {

    /**
     * First choice of the fallback chain. A provider is eligible only
     * when it has a chat adapter, a saved key ([keyedProviderIds]),
     * the required capabilities, privacy allows the sensitivity, it is
     * not auth-failed, not cooling down, and not past its daily limit.
     * Owner-selected first; then free models before trial/unknown,
     * healthier and faster first. [zeroSpendEnabled] is retained for
     * source compatibility; the protective mechanism is now key-consent
     * + free preference + local daily limit (see docs), so the flag no
     * longer blocks a provider the owner deliberately keyed.
     */
    fun route(
        request: RoutingRequest,
        providers: List<ProviderProfile>,
        usageByProvider: Map<String, RouteUsage>,
        healthByProvider: Map<String, ProviderHealth>,
        zeroSpendEnabled: Boolean,
        nowMillis: Long,
        keyedProviderIds: Set<String> = emptySet(),
        testPassedIds: Set<String> = emptySet(),
        trialEnabledIds: Set<String> = emptySet(),
        accountIdPresent: Boolean = false,
        manualOrder: List<String> = emptyList(),
    ): RoutingDecision {
        val chain = FallbackChain.order(
            candidates = providers.map { provider ->
                ChainCandidate(
                    provider = provider,
                    model = provider.defaultModel,
                    hasKey = provider.keyProviderId in keyedProviderIds ||
                        provider.providerId in keyedProviderIds,
                    usage = usageByProvider[provider.providerId]
                        ?: RouteUsage(requestsToday = 0, localDailyCap = 0),
                    health = healthByProvider[provider.providerId],
                    testPassed = provider.providerId in testPassedIds,
                    trialEnabled = provider.providerId in trialEnabledIds,
                    accountIdPresent = accountIdPresent,
                    manualRank = manualOrder.indexOf(provider.providerId)
                        .takeIf { it >= 0 },
                )
            },
            preferredProviderId = request.preferredProviderId,
            requiredCapabilities = request.requiredCapabilities,
            sensitivity = request.sensitivity,
            nowMillis = nowMillis,
        )
        val first = chain.firstOrNull()
            ?: return RoutingDecision.Paused(
                listOf(
                    "No connected AI is ready right now. Add a key in " +
                        "Providers, or wait for a daily limit to reset.",
                ),
            )
        return RoutingDecision.Selected(
            provider = first.provider,
            model = first.model!!,
            reasons = listOf(
                "Capabilities ${request.requiredCapabilities} satisfied.",
                "Cost: ${first.model.freeStatus.plainWords.lowercase()}; " +
                    "key saved by owner; daily limit not reached.",
                "Privacy class ${first.provider.privacyClass} allows " +
                    "${request.sensitivity}.",
            ),
        )
    }

    fun privacyAllows(privacy: PrivacyClass, sensitivity: DataSensitivity): Boolean =
        when (sensitivity) {
            DataSensitivity.PUBLIC -> true
            // Personal content may go to a provider the owner keyed; the
            // details disclose may-train terms. Sensitive content only
            // to a verified no-training route.
            DataSensitivity.PERSONAL -> true
            DataSensitivity.SENSITIVE -> privacy == PrivacyClass.NO_TRAINING
        }
}
