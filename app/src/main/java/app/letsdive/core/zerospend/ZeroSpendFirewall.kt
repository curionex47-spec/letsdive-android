package app.letsdive.core.zerospend

/**
 * Zero-Spend Firewall decision logic (spec §8.3). Pure Kotlin, no Android
 * or network dependency, so every rule is unit-testable on the JVM.
 *
 * This is the *policy* layer only. No provider is integrated in Phase 0/1;
 * when one is (Phase 5), every route must pass through [evaluate] before a
 * request is submitted, and a [Decision.Block] must stop the request.
 */

/** What is known about the billing consequence of a provider route. */
enum class PricingState {
    /** Officially verified free route (free tier / free model), checked recently. */
    VERIFIED_FREE,

    /** Trial credit or temporary promotion; free only until [Route.trialExpiresAtMillis]. */
    TRIAL,

    /** The route costs money. */
    PAID,

    /** Price or billing consequence not verified. Treated as paid. */
    UNKNOWN,

    /** Route withdrawn or not currently available. */
    UNAVAILABLE,
}

/** A candidate provider/model route as known to the registry. */
data class Route(
    val providerId: String,
    val modelId: String,
    val pricingState: PricingState,
    /** Epoch millis when a trial stops being free; null if not a trial. */
    val trialExpiresAtMillis: Long? = null,
    /** Whether remaining trial/free balance can be confirmed right now. */
    val balanceConfirmed: Boolean = false,
)

sealed interface Decision {
    data object Allow : Decision
    data class Block(val reason: BlockReason, val explanation: String) : Decision
}

enum class BlockReason {
    PAID_ROUTE,
    UNKNOWN_PRICE,
    TRIAL_EXPIRED,
    TRIAL_BALANCE_UNCONFIRMED,
    ROUTE_UNAVAILABLE,
}

object ZeroSpendFirewall {

    /**
     * Decide whether [route] may be used at [nowMillis].
     *
     * When [zeroSpendEnabled] is true (the default, spec §8.3) only a
     * verified-free route — or an unexpired
     * trial with a confirmed balance — is allowed. There is no paid
     * fallback, no auto-upgrade and no auto-top-up anywhere in this logic.
     *
     * When the owner has explicitly turned Zero-Spend off, paid routes are
     * allowed, but unknown-price and unavailable routes stay blocked: the
     * app must never spend an amount it cannot state.
     */
    fun evaluate(route: Route, zeroSpendEnabled: Boolean, nowMillis: Long): Decision {
        when (route.pricingState) {
            PricingState.UNAVAILABLE -> return Decision.Block(
                BlockReason.ROUTE_UNAVAILABLE,
                "${route.providerId}/${route.modelId} is not currently available.",
            )
            PricingState.UNKNOWN -> return Decision.Block(
                BlockReason.UNKNOWN_PRICE,
                "The price of ${route.providerId}/${route.modelId} is not verified, " +
                    "so it cannot be used. Unknown price is treated as paid.",
            )
            PricingState.PAID -> {
                if (zeroSpendEnabled) return Decision.Block(
                    BlockReason.PAID_ROUTE,
                    "${route.providerId}/${route.modelId} is a paid route and " +
                        "Zero-Spend is on. Paid fallback is never automatic.",
                )
            }
            PricingState.TRIAL -> {
                val expiry = route.trialExpiresAtMillis
                if (expiry == null || nowMillis >= expiry) return Decision.Block(
                    BlockReason.TRIAL_EXPIRED,
                    "The trial for ${route.providerId}/${route.modelId} has expired " +
                        "or its expiry is unverified, so the route is blocked.",
                )
                if (!route.balanceConfirmed) return Decision.Block(
                    BlockReason.TRIAL_BALANCE_UNCONFIRMED,
                    "The remaining trial balance for ${route.providerId}/${route.modelId} " +
                        "cannot be confirmed, so the route is blocked.",
                )
            }
            PricingState.VERIFIED_FREE -> Unit
        }

        // No app-imposed request cap (v1.6.0): provider limits are
        // handled by throttle/cooldown/fallback, not local counting.
        return Decision.Allow
    }
}
