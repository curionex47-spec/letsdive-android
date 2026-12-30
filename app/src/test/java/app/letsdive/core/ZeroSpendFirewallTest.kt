package app.letsdive.core

import app.letsdive.core.zerospend.BlockReason
import app.letsdive.core.zerospend.Decision
import app.letsdive.core.zerospend.PricingState
import app.letsdive.core.zerospend.Route
import app.letsdive.core.zerospend.ZeroSpendFirewall
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ZeroSpendFirewallTest {
    private val now = 1_700_000_000_000L

    private fun route(
        state: PricingState,
        expiry: Long? = null,
        balance: Boolean = false,
    ) = Route("provider", "model", state, expiry, balance)

    @Test fun verifiedFreeIsAllowed() {
        assertEquals(
            Decision.Allow,
            ZeroSpendFirewall.evaluate(route(PricingState.VERIFIED_FREE), true, now),
        )
    }

    @Test fun paidRouteBlockedWhenZeroSpendOn() {
        val d = ZeroSpendFirewall.evaluate(route(PricingState.PAID), true, now)
        assertTrue(d is Decision.Block && d.reason == BlockReason.PAID_ROUTE)
    }

    @Test fun paidRouteAllowedOnlyWhenOwnerTurnedZeroSpendOff() {
        assertEquals(Decision.Allow, ZeroSpendFirewall.evaluate(route(PricingState.PAID), false, now))
    }

    @Test fun unknownPriceBlockedInBothModes() {
        for (zeroSpend in listOf(true, false)) {
            val d = ZeroSpendFirewall.evaluate(route(PricingState.UNKNOWN), zeroSpend, now)
            assertTrue(d is Decision.Block && d.reason == BlockReason.UNKNOWN_PRICE)
        }
    }

    @Test fun expiredTrialBlocked() {
        val d = ZeroSpendFirewall.evaluate(
            route(PricingState.TRIAL, expiry = now - 1, balance = true), true, now,
        )
        assertTrue(d is Decision.Block && d.reason == BlockReason.TRIAL_EXPIRED)
    }

    @Test fun trialWithUnverifiedExpiryBlocked() {
        val d = ZeroSpendFirewall.evaluate(
            route(PricingState.TRIAL, expiry = null, balance = true), true, now,
        )
        assertTrue(d is Decision.Block && d.reason == BlockReason.TRIAL_EXPIRED)
    }

    @Test fun trialWithUnconfirmedBalanceBlocked() {
        val d = ZeroSpendFirewall.evaluate(
            route(PricingState.TRIAL, expiry = now + 86_400_000, balance = false), true, now,
        )
        assertTrue(d is Decision.Block && d.reason == BlockReason.TRIAL_BALANCE_UNCONFIRMED)
    }

    @Test fun liveConfirmedTrialAllowed() {
        assertEquals(
            Decision.Allow,
            ZeroSpendFirewall.evaluate(
                route(PricingState.TRIAL, expiry = now + 86_400_000, balance = true),
                true, now,
            ),
        )
    }

    @Test fun noAppRequestCapInFirewall() {
        // v1.6.0: repeated evaluation never blocks on request count;
        // provider limits are throttle/cooldown/fallback territory.
        repeat(1_000) {
            assertEquals(
                Decision.Allow,
                ZeroSpendFirewall.evaluate(
                    route(PricingState.VERIFIED_FREE), true, now,
                ),
            )
        }
    }

    @Test fun unavailableRouteBlocked() {
        val d = ZeroSpendFirewall.evaluate(route(PricingState.UNAVAILABLE), false, now)
        assertTrue(d is Decision.Block && d.reason == BlockReason.ROUTE_UNAVAILABLE)
    }
}
