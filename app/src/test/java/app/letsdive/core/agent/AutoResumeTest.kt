package app.letsdive.core.agent

import app.letsdive.core.memory.AgentCheckpoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoResumeTest {

    private val now = 10_000_000_000L
    private val allGrants = ResumeGrants(true, true, true, true)

    private fun cp(status: String, ageMillis: Long = 60_000) = AgentCheckpoint(
        runId = "run-1", task = "Open Clock and show alarms", status = status,
        step = 3, history = listOf("Step 1: ok"), providerId = "openrouter",
        modelId = "openrouter/free", updatedAtMillis = now - ageMillis,
    )

    @Test fun interruptedRunningResumes() {
        assertEquals(
            AutoResumeDecision.Resume,
            AutoResumePolicy.decide(cp("RUNNING"), now, allGrants),
        )
    }

    @Test fun ownerPauseAndStopNeverAutoResume() {
        for (status in listOf("PAUSED_BY_OWNER", "PAUSED", "STOPPED_BY_OWNER", "STOPPED")) {
            val decision = AutoResumePolicy.decide(cp(status), now, allGrants)
            assertTrue("$status must not auto-resume", decision is AutoResumeDecision.NoAutoResume)
        }
    }

    @Test fun completedFailedStaleDoNotResume() {
        for (status in listOf("DONE", "COMPLETED", "FAILED", "STEP_LIMIT", "STALE")) {
            assertTrue(
                AutoResumePolicy.decide(cp(status), now, allGrants)
                    is AutoResumeDecision.NoAutoResume,
            )
        }
        assertTrue(
            AutoResumePolicy.decide(null, now, allGrants)
                is AutoResumeDecision.NoAutoResume,
        )
    }

    @Test fun staleWindowMarksStale() {
        val decision = AutoResumePolicy.decide(
            cp("RUNNING", ageMillis = 25L * 3_600_000), now, allGrants,
            windowHours = 24,
        )
        assertTrue(decision is AutoResumeDecision.MarkStale)
        // Inside a wider configured window it resumes.
        assertEquals(
            AutoResumeDecision.Resume,
            AutoResumePolicy.decide(
                cp("RUNNING", ageMillis = 25L * 3_600_000), now, allGrants,
                windowHours = 48,
            ),
        )
    }

    @Test fun missingGrantDefersWithExactList() {
        val decision = AutoResumePolicy.decide(
            cp("RUNNING"), now,
            ResumeGrants(
                overlayGranted = false, accessibilityConnected = false,
                providerKeyPresent = false, quotaAvailable = false,
            ),
        )
        assertTrue(decision is AutoResumeDecision.Defer)
        val missing = (decision as AutoResumeDecision.Defer).missing
        assertEquals(4, missing.size)
        assertTrue(missing.any { it.contains("Accessibility") })
        assertTrue(missing.any { it.contains("API key") })
        assertTrue(missing.any { it.contains("quota") })
    }

    @Test fun uncertainSubmissionInspectOnly() {
        assertEquals(
            AutoResumeDecision.InspectOnly,
            AutoResumePolicy.decide(
                cp("RUNNING"), now, allGrants, uncertainSubmission = true,
            ),
        )
    }

    @Test fun disabledNeverResumes() {
        assertTrue(
            AutoResumePolicy.decide(cp("RUNNING"), now, allGrants, enabled = false)
                is AutoResumeDecision.NoAutoResume,
        )
    }

    @Test fun classifierDistinguishesOwnerStates() {
        assertEquals(
            CheckpointKind.RUNNING_INTERRUPTED,
            CheckpointClassifier.classify("RUNNING"),
        )
        assertEquals(
            CheckpointKind.PAUSED_BY_OWNER,
            CheckpointClassifier.classify("PAUSED_BY_OWNER"),
        )
        assertEquals(
            CheckpointKind.STOPPED_BY_OWNER,
            CheckpointClassifier.classify("STOPPED_BY_OWNER"),
        )
    }
}
