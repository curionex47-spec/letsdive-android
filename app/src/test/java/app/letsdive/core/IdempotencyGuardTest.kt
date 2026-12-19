package app.letsdive.core

import app.letsdive.core.idempotency.AttemptOutcome
import app.letsdive.core.idempotency.GuardDecision
import app.letsdive.core.idempotency.IdempotencyGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class IdempotencyGuardTest {
    @Test fun firstAttemptProceeds() {
        assertEquals(GuardDecision.Proceed, IdempotencyGuard().check("submit-1"))
    }

    @Test fun succeededAttemptIsNeverRepeated() {
        val guard = IdempotencyGuard()
        guard.recordIntent("submit-1")
        guard.markInFlight("submit-1")
        guard.markSucceeded("submit-1")
        assertTrue(guard.check("submit-1") is GuardDecision.AlreadyDone)
        assertThrows(IllegalStateException::class.java) { guard.recordIntent("submit-1") }
    }

    @Test fun uncertainOutcomeRequiresInspectionNotRetry() {
        val guard = IdempotencyGuard()
        guard.recordIntent("upload-1")
        guard.markUncertain("upload-1")
        val decision = guard.check("upload-1")
        assertTrue(decision is GuardDecision.InspectFirst)
        assertEquals(AttemptOutcome.UNCERTAIN, (decision as GuardDecision.InspectFirst).outcome)
        assertThrows(IllegalStateException::class.java) { guard.recordIntent("upload-1") }
    }

    @Test fun inFlightAttemptBlocksDuplicate() {
        val guard = IdempotencyGuard()
        guard.recordIntent("msg-1")
        guard.markInFlight("msg-1")
        assertTrue(guard.check("msg-1") is GuardDecision.InspectFirst)
    }

    @Test fun verifiedNoEffectFailureAllowsCountedRetry() {
        val guard = IdempotencyGuard()
        guard.recordIntent("commit-1")
        guard.markFailedNoEffect("commit-1")
        val decision = guard.check("commit-1")
        assertTrue(decision is GuardDecision.RetryAllowed)
        assertEquals(1, (decision as GuardDecision.RetryAllowed).previousAttempts)
        guard.recordIntent("commit-1")
        assertEquals(2, guard.attemptsOf("commit-1"))
    }

    @Test fun outcomeWithoutIntentIsAnError() {
        assertThrows(IllegalStateException::class.java) {
            IdempotencyGuard().markSucceeded("never-recorded")
        }
    }
}
