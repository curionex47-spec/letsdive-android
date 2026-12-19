package app.letsdive.core.automation

/**
 * Automation action state machine (spec §4.5). Pure Kotlin; the Phase 3
 * Accessibility engine will drive it, but the transition rules — including
 * rejection of illegal transitions — are fixed and tested now.
 *
 * Core invariant: an action is never COMPLETED merely because an input
 * event was dispatched. EXECUTING must pass through
 * WAITING_FOR_STATE_CHANGE and VERIFYING first.
 */
enum class AutomationState {
    IDLE, OBSERVING, PLANNING, TARGET_VALIDATION, RISK_CHECK,
    AWAITING_APPROVAL, EXECUTING, WAITING_FOR_STATE_CHANGE, VERIFYING,
    CHECKPOINTING, COMPLETED,
    PAUSED, CANCELLED, BLOCKED, NEEDS_AUTHENTICATION,
    NEEDS_SYSTEM_PERMISSION, UNCERTAIN_OUTCOME, FAILED_RETRYABLE, FAILED_PERMANENT,
}

class IllegalTransitionException(val from: AutomationState, val to: AutomationState) :
    IllegalStateException("Illegal automation transition: $from -> $to")

object AutomationStateMachine {

    private val terminal = setOf(
        AutomationState.COMPLETED, AutomationState.CANCELLED, AutomationState.FAILED_PERMANENT,
    )

    private val allowed: Map<AutomationState, Set<AutomationState>> = mapOf(
        AutomationState.IDLE to setOf(AutomationState.OBSERVING, AutomationState.CANCELLED),
        AutomationState.OBSERVING to setOf(
            AutomationState.PLANNING, AutomationState.BLOCKED,
            AutomationState.NEEDS_AUTHENTICATION, AutomationState.NEEDS_SYSTEM_PERMISSION,
            AutomationState.PAUSED, AutomationState.CANCELLED, AutomationState.FAILED_RETRYABLE,
        ),
        AutomationState.PLANNING to setOf(
            AutomationState.TARGET_VALIDATION, AutomationState.PAUSED,
            AutomationState.CANCELLED, AutomationState.BLOCKED, AutomationState.FAILED_PERMANENT,
        ),
        AutomationState.TARGET_VALIDATION to setOf(
            AutomationState.RISK_CHECK, AutomationState.OBSERVING,
            AutomationState.BLOCKED, AutomationState.PAUSED, AutomationState.CANCELLED,
        ),
        AutomationState.RISK_CHECK to setOf(
            AutomationState.AWAITING_APPROVAL, AutomationState.EXECUTING,
            AutomationState.BLOCKED, AutomationState.CANCELLED,
        ),
        AutomationState.AWAITING_APPROVAL to setOf(
            AutomationState.EXECUTING, AutomationState.CANCELLED, AutomationState.PAUSED,
        ),
        AutomationState.EXECUTING to setOf(
            AutomationState.WAITING_FOR_STATE_CHANGE, AutomationState.UNCERTAIN_OUTCOME,
            AutomationState.FAILED_RETRYABLE, AutomationState.FAILED_PERMANENT,
            AutomationState.BLOCKED, AutomationState.NEEDS_AUTHENTICATION,
        ),
        AutomationState.WAITING_FOR_STATE_CHANGE to setOf(
            AutomationState.VERIFYING, AutomationState.UNCERTAIN_OUTCOME,
            AutomationState.FAILED_RETRYABLE, AutomationState.BLOCKED,
        ),
        AutomationState.VERIFYING to setOf(
            AutomationState.CHECKPOINTING, AutomationState.UNCERTAIN_OUTCOME,
            AutomationState.FAILED_RETRYABLE, AutomationState.FAILED_PERMANENT,
        ),
        AutomationState.CHECKPOINTING to setOf(
            AutomationState.OBSERVING, // next action in the same task
            AutomationState.COMPLETED, AutomationState.PAUSED, AutomationState.CANCELLED,
        ),
        AutomationState.PAUSED to setOf(
            AutomationState.OBSERVING, AutomationState.CANCELLED,
        ),
        AutomationState.BLOCKED to setOf(
            AutomationState.OBSERVING, AutomationState.PAUSED, AutomationState.CANCELLED,
            AutomationState.FAILED_PERMANENT,
        ),
        AutomationState.NEEDS_AUTHENTICATION to setOf(
            AutomationState.OBSERVING, AutomationState.CANCELLED, AutomationState.FAILED_PERMANENT,
        ),
        AutomationState.NEEDS_SYSTEM_PERMISSION to setOf(
            AutomationState.OBSERVING, AutomationState.CANCELLED, AutomationState.BLOCKED,
        ),
        // An uncertain outcome must be inspected (OBSERVING) before any
        // retry; it can never jump straight back to EXECUTING (spec §4.8).
        AutomationState.UNCERTAIN_OUTCOME to setOf(
            AutomationState.OBSERVING, AutomationState.CHECKPOINTING,
            AutomationState.PAUSED, AutomationState.CANCELLED, AutomationState.FAILED_PERMANENT,
        ),
        AutomationState.FAILED_RETRYABLE to setOf(
            AutomationState.OBSERVING, AutomationState.PAUSED,
            AutomationState.CANCELLED, AutomationState.FAILED_PERMANENT,
        ),
        AutomationState.COMPLETED to emptySet(),
        AutomationState.CANCELLED to emptySet(),
        AutomationState.FAILED_PERMANENT to emptySet(),
    )

    fun canTransition(from: AutomationState, to: AutomationState): Boolean =
        to in allowed.getValue(from)

    fun isTerminal(state: AutomationState): Boolean = state in terminal

    /** Returns [to] if legal; throws [IllegalTransitionException] otherwise. */
    fun transition(from: AutomationState, to: AutomationState): AutomationState {
        if (!canTransition(from, to)) throw IllegalTransitionException(from, to)
        return to
    }
}
