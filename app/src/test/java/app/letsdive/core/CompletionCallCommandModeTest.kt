package app.letsdive.core

import app.letsdive.core.agent.CommandMode
import app.letsdive.core.agent.CommandRoute
import app.letsdive.core.agent.SnapshotReuse
import app.letsdive.core.call.CallPresentation
import app.letsdive.core.call.CallState
import app.letsdive.core.call.CompletionCallMachine
import app.letsdive.core.call.CompletionCallPolicy
import app.letsdive.core.call.CompletionOutcome
import app.letsdive.core.call.CompletionSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CompletionCallCommandModeTest {

    private fun summary() = CompletionSummary(
        task = "Open YouTube and search lofi",
        outcome = CompletionOutcome.DONE,
        summary = "Searched YouTube for lofi.",
        didSteps = listOf("Opened YouTube", "Tapped Search"),
        didNotSteps = emptyList(),
        journalLines = listOf("Step 1: Opened YouTube -> ok"),
        providerId = "gemini", modelId = "gemini-flash",
    )

    @Test fun quietModeGetsSilentBannerByDefault() {
        assertEquals(
            CallPresentation.SILENT_BANNER,
            CompletionCallPolicy.presentation(
                enabled = true, quietMode = true, quietBanner = true,
                canUseFullScreenIntent = true,
                notificationsAllowed = true,
            ),
        )
    }

    @Test fun voiceModeRingsFullScreenWhenAllowed() {
        assertEquals(
            CallPresentation.FULL_SCREEN,
            CompletionCallPolicy.presentation(
                enabled = true, quietMode = false, quietBanner = true,
                canUseFullScreenIntent = true,
                notificationsAllowed = true,
            ),
        )
    }

    @Test fun quietBannerOffRingsEvenInQuiet() {
        assertEquals(
            CallPresentation.FULL_SCREEN,
            CompletionCallPolicy.presentation(
                enabled = true, quietMode = true, quietBanner = false,
                canUseFullScreenIntent = true,
                notificationsAllowed = true,
            ),
        )
    }

    @Test fun disabledOrNoPermissionNeverRings() {
        assertEquals(
            CallPresentation.NONE,
            CompletionCallPolicy.presentation(
                enabled = false, quietMode = false, quietBanner = false,
                canUseFullScreenIntent = true,
                notificationsAllowed = true,
            ),
        )
        assertEquals(
            CallPresentation.NONE,
            CompletionCallPolicy.presentation(
                enabled = true, quietMode = false, quietBanner = false,
                canUseFullScreenIntent = true,
                notificationsAllowed = false,
            ),
        )
        // Full-screen not granted by Android: banner, never fake ring.
        assertEquals(
            CallPresentation.SILENT_BANNER,
            CompletionCallPolicy.presentation(
                enabled = true, quietMode = false, quietBanner = true,
                canUseFullScreenIntent = false,
                notificationsAllowed = true,
            ),
        )
    }

    @Test fun onlyRealEndingsRingNeverOwnerStop() {
        assertEquals(
            CompletionOutcome.DONE,
            CompletionCallPolicy.shouldRing("DONE"),
        )
        assertNull(CompletionCallPolicy.shouldRing("STOPPED"))
        assertNull(CompletionCallPolicy.shouldRing("PAUSED"))
    }

    @Test fun callStateMachineAnswerDeclineSnoozeEnd() {
        val ringing = CompletionCallMachine.onRing(
            CallPresentation.FULL_SCREEN,
        )
        assertEquals(CallState.RINGING, ringing)
        assertEquals(
            CallState.ANSWERED, CompletionCallMachine.onAnswer(ringing),
        )
        assertEquals(
            CallState.DECLINED, CompletionCallMachine.onDecline(ringing),
        )
        val snoozed = CompletionCallMachine.onSnooze(ringing)
        assertEquals(CallState.SNOOZED, snoozed)
        assertEquals(
            CallState.RINGING,
            CompletionCallMachine.onSnoozeDue(
                snoozed, CallPresentation.FULL_SCREEN,
            ),
        )
        assertEquals(
            CallState.ENDED,
            CompletionCallMachine.onEnd(CallState.ANSWERED),
        )
        // Invalid moves keep state (no answering a declined call).
        assertEquals(
            CallState.DECLINED,
            CompletionCallMachine.onAnswer(CallState.DECLINED),
        )
        assertEquals(
            5 * 60_000L,
            CompletionCallMachine.snoozeUntilMillis(0),
        )
    }

    @Test fun summaryIsHonestAndGrounded() {
        val s = summary()
        assertTrue(s.spokenGreeting().contains("task is done"))
        assertTrue(s.conversationContext().contains("Opened YouTube"))
        assertTrue(s.conversationContext().contains("never"))
        assertTrue(
            s.localAnswer("what did you do?")!!
                .contains("Opened YouTube"),
        )
        assertTrue(
            s.localAnswer("is it done?")!!.startsWith("Yes"),
        )
        val empty = CompletionSummary(
            task = "x", outcome = CompletionOutcome.FAILED,
            summary = "Could not open the app.",
        )
        assertTrue(
            empty.didLines().single().contains("No completed steps"),
        )
        assertFalse(empty.spokenGreeting().contains("task is done"))
    }

    @Test fun commandModeRoutesLocallyFirst() {
        assertEquals(
            CommandRoute.LOCAL_CONTROL,
            CommandMode.route("stop", taskRunning = true).route,
        )
        assertEquals(
            CommandRoute.LOCAL_CONTROL,
            CommandMode.route("pause", taskRunning = true).route,
        )
        assertEquals(
            CommandRoute.LOCAL_FAST,
            CommandMode.route(
                "open YouTube and search lofi", taskRunning = false,
            ).route,
        )
        assertEquals(
            CommandRoute.SMALLTALK,
            CommandMode.route("hello", taskRunning = false).route,
        )
        assertEquals(
            CommandRoute.AMEND,
            CommandMode.route(
                "no, search jazz instead", taskRunning = true,
            ).route,
        )
        val model = CommandMode.route(
            "compare these two phones and tell me which to buy",
            taskRunning = false,
        )
        assertTrue(model.waitsForModel)
        assertFalse(
            CommandMode.route("stop", true).waitsForModel,
        )
    }

    @Test fun commandModeTimingIsMeasured() {
        var now = 1000L
        val decision = CommandMode.routeTimed("stop", true) {
            now += 3; now
        }
        assertEquals(3L, decision.routingMillis)
        assertTrue(decision.timingLine().contains("3ms"))
        assertEquals(
            "Command mode · listening",
            CommandMode.stateLabel(listening = true, running = false),
        )
    }

    @Test fun snapshotReuseOnlyWhenFreshAndUnchanged() {
        assertTrue(
            SnapshotReuse.decide(100, false, false, false).reuse,
        )
        assertFalse(
            SnapshotReuse.decide(401, false, false, false).reuse,
        )
        assertFalse(
            SnapshotReuse.decide(100, true, false, false).reuse,
        )
        assertFalse(
            SnapshotReuse.decide(100, false, true, false).reuse,
        )
        assertFalse(
            SnapshotReuse.decide(100, false, false, true).reuse,
        )
    }
}
