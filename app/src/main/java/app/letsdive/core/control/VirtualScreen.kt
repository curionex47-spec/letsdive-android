package app.letsdive.core.control

import app.letsdive.core.helper.HelperPrimitive
import app.letsdive.core.helper.HelperStatus

/**
 * v2 background virtual screen — feasibility-gated model only.
 *
 * Honest status: NOT RUN on the owner's device. No virtual
 * display is created by this code, no shell command exists in
 * this surface, and nothing here may be presented as working
 * until a device probe proves, on the owner's phone: display
 * creation, app launch on that display, accessibility tree
 * reading there, input routing by display, secure-screen
 * behaviour, and battery cost.
 *
 * What this module does own (pure, tested):
 *  - the feasibility checklist and its verdict,
 *  - route selection with consent semantics (a detached
 *    background session NEVER falls back to the owner's real
 *    screen),
 *  - lease semantics for open/close races,
 *  - the fixed-primitive-only action surface (same primitives
 *    as the Shizuku helper; no shell, no text injection).
 */
enum class VirtualScreenProbe {
    DISPLAY_CREATE,
    APP_LAUNCH_ON_DISPLAY,
    A11Y_TREE_ON_DISPLAY,
    INPUT_ROUTING,
    SECURE_SCREEN_REFUSAL,
    BATTERY_ACCEPTABLE,
}

enum class ProbeOutcome { NOT_RUN, PASS, FAIL }

data class VirtualScreenFeasibility(
    val outcomes: Map<VirtualScreenProbe, ProbeOutcome> =
        VirtualScreenProbe.entries.associateWith { ProbeOutcome.NOT_RUN },
) {
    /** Ready only when every probe passed on this device. */
    val ready: Boolean
        get() = outcomes.values.all { it == ProbeOutcome.PASS }

    val anyFailed: Boolean
        get() = outcomes.values.any { it == ProbeOutcome.FAIL }

    fun plainWords(): String = when {
        ready -> "Background screen proved on this phone."
        anyFailed ->
            "Background screen is not available on this phone; " +
                "LETSDIVE keeps working on the visible screen."
        else ->
            "Background screen has not been tested on this phone yet " +
                "(NOT RUN). Visible-screen mode is the working mode."
    }

    fun withOutcome(
        probe: VirtualScreenProbe,
        outcome: ProbeOutcome,
    ): VirtualScreenFeasibility =
        copy(outcomes = outcomes + (probe to outcome))
}

enum class ControlRoute { ACCESSIBILITY, SHIZUKU_REAL, SHIZUKU_VIRTUAL }

data class RouteChoice(
    val route: ControlRoute?,
    val reason: String,
)

object ControlRoutePolicy {
    /**
     * Pick a route inside the owner's allowed set only.
     * [detached] = background session: it may use the virtual
     * route or nothing — silently landing on the owner's real
     * screen is the one outcome that must never happen.
     */
    fun choose(
        allowed: Set<ControlRoute>,
        accessibilityReady: Boolean,
        helperStatus: HelperStatus,
        feasibility: VirtualScreenFeasibility,
        detached: Boolean,
    ): RouteChoice {
        if (detached) {
            return if (ControlRoute.SHIZUKU_VIRTUAL in allowed &&
                helperStatus == HelperStatus.READY && feasibility.ready
            ) {
                RouteChoice(
                    ControlRoute.SHIZUKU_VIRTUAL,
                    "Background screen (proved on this phone).",
                )
            } else {
                RouteChoice(
                    null,
                    "Background screen is not ready; the task will not " +
                        "be moved to your real screen without you.",
                )
            }
        }
        if (ControlRoute.ACCESSIBILITY in allowed && accessibilityReady) {
            return RouteChoice(
                ControlRoute.ACCESSIBILITY,
                "Visible screen via accessibility.",
            )
        }
        if (ControlRoute.SHIZUKU_REAL in allowed &&
            helperStatus == HelperStatus.READY
        ) {
            return RouteChoice(
                ControlRoute.SHIZUKU_REAL,
                "Visible screen via the optional helper.",
            )
        }
        return RouteChoice(
            null,
            "No allowed control route is ready. " +
                "Turn on accessibility (or the helper) and try again.",
        )
    }
}

/**
 * Lease for a virtual display session: close-before-open and
 * double-open races resolve to one owner, and a stale lease can
 * never inject input after takeover/close.
 */
class VirtualScreenLease {
    enum class State { CLOSED, OPENING, OPEN, CLOSING }

    var state: State = State.CLOSED
        private set
    private var generation = 0L
    private var ownerRunId: String? = null

    @Synchronized
    fun beginOpen(runId: String): Long? {
        if (state != State.CLOSED) return null
        state = State.OPENING
        ownerRunId = runId
        return ++generation
    }

    @Synchronized
    fun markOpen(generation: Long): Boolean {
        if (state != State.OPENING || generation != this.generation) {
            return false
        }
        state = State.OPEN
        return true
    }

    /** Close wins over a still-opening session. */
    @Synchronized
    fun close(): Long {
        state = State.CLOSED
        ownerRunId = null
        return ++generation
    }

    @Synchronized
    fun mayInject(runId: String, generation: Long): Boolean =
        state == State.OPEN && ownerRunId == runId &&
            generation == this.generation
}

/**
 * The only actions a virtual-screen session may ever request:
 * the same fixed primitives as the helper. There is deliberately
 * no shell/string-command type here to misuse.
 */
object VirtualScreenActions {
    fun isAllowed(primitive: HelperPrimitive): Boolean = when (primitive) {
        is HelperPrimitive.Tap,
        is HelperPrimitive.LongPress,
        is HelperPrimitive.Swipe,
        is HelperPrimitive.Key,
        is HelperPrimitive.Screenshot,
        is HelperPrimitive.LaunchApp -> true
    }
}
