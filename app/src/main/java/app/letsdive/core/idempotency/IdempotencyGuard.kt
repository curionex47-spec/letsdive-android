package app.letsdive.core.idempotency

/**
 * Idempotency / uncertain-outcome guard (spec §4.8, §6.6). Pure Kotlin.
 *
 * Every logical side-effecting action is registered with a unique
 * idempotency key *before* execution. A second attempt with the same key
 * is only permitted after the first attempt is known to have failed
 * cleanly; if the outcome is unknown, the caller must inspect first —
 * never blindly repeat a submission, upload, message or commit.
 */
enum class AttemptOutcome {
    /** Intent persisted, execution not yet confirmed started. */
    RECORDED,

    /** Execution started; result not yet known. */
    IN_FLIGHT,

    /** Verified to have taken effect. */
    SUCCEEDED,

    /** Verified to have had no effect; a retry is safe. */
    FAILED_NO_EFFECT,

    /** May or may not have taken effect. Inspect before any retry. */
    UNCERTAIN,
}

sealed interface GuardDecision {
    /** No prior attempt with this key; proceed (after recording intent). */
    data object Proceed : GuardDecision

    /** A previous attempt already succeeded; do not repeat it. */
    data class AlreadyDone(val key: String) : GuardDecision

    /** Previous attempt failed with verified no effect; retry is allowed. */
    data class RetryAllowed(val key: String, val previousAttempts: Int) : GuardDecision

    /** Outcome unknown or still in flight; inspect, do not repeat. */
    data class InspectFirst(val key: String, val outcome: AttemptOutcome) : GuardDecision
}

/**
 * In-memory decision core. Phase 3/7 will back this with the Room action
 * journal so the record survives process death; the rules stay identical.
 */
class IdempotencyGuard {
    private data class Record(var outcome: AttemptOutcome, var attempts: Int)

    private val records = mutableMapOf<String, Record>()

    /** Decide what may happen for [key] before executing anything. */
    fun check(key: String): GuardDecision {
        val record = records[key] ?: return GuardDecision.Proceed
        return when (record.outcome) {
            AttemptOutcome.SUCCEEDED -> GuardDecision.AlreadyDone(key)
            AttemptOutcome.FAILED_NO_EFFECT -> GuardDecision.RetryAllowed(key, record.attempts)
            AttemptOutcome.RECORDED, AttemptOutcome.IN_FLIGHT, AttemptOutcome.UNCERTAIN ->
                GuardDecision.InspectFirst(key, record.outcome)
        }
    }

    /** Persist intent before execution. Must be called before the side effect. */
    fun recordIntent(key: String) {
        val existing = records[key]
        if (existing == null) {
            records[key] = Record(AttemptOutcome.RECORDED, attempts = 1)
        } else {
            check(existing.outcome == AttemptOutcome.FAILED_NO_EFFECT) {
                "Cannot re-record intent for $key while outcome is ${existing.outcome}; inspect first."
            }
            existing.outcome = AttemptOutcome.RECORDED
            existing.attempts += 1
        }
    }

    fun markInFlight(key: String) = update(key, AttemptOutcome.IN_FLIGHT)
    fun markSucceeded(key: String) = update(key, AttemptOutcome.SUCCEEDED)
    fun markFailedNoEffect(key: String) = update(key, AttemptOutcome.FAILED_NO_EFFECT)
    fun markUncertain(key: String) = update(key, AttemptOutcome.UNCERTAIN)

    fun outcomeOf(key: String): AttemptOutcome? = records[key]?.outcome
    fun attemptsOf(key: String): Int = records[key]?.attempts ?: 0

    private fun update(key: String, outcome: AttemptOutcome) {
        val record = records[key]
            ?: error("No intent recorded for $key; record intent before execution.")
        record.outcome = outcome
    }
}
