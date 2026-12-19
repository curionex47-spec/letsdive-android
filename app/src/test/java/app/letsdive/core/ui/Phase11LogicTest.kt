package app.letsdive.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phase 11 owner-feedback logic: bubble below, stop, back, voice. */
class Phase11LogicTest {

    @Test
    fun `bubble sits below cursor by default`() {
        val p = placeBubble(400f, 800f, 300f, 90f, 1080f, 2200f)
        assertEquals(BubbleSide.BELOW_RIGHT, p.side)
        assertTrue(p.y > 800f)
    }

    @Test
    fun `bubble flips above only when no room below`() {
        val p = placeBubble(400f, 2150f, 300f, 90f, 1080f, 2200f)
        assertEquals(BubbleSide.ABOVE_RIGHT, p.side)
        val left = placeBubble(1000f, 800f, 300f, 90f, 1080f, 2200f)
        assertEquals(BubbleSide.BELOW_LEFT, left.side)
    }

    @Test
    fun `stop removes pill and stops watching, pause keeps pill`() {
        val stop = PillStopEffects.onStop()
        assertTrue(stop.stopAgent)
        assertTrue(stop.removePill)
        assertTrue(stop.stopScreenWatching)
        assertTrue(stop.clearBubble)
        assertTrue(stop.closeComposer)
        assertTrue(stop.keepBringBackNotification)
        val pause = PillStopEffects.onPause()
        assertFalse(pause.removePill)
        assertFalse(pause.stopAgent)
        assertFalse(pause.stopScreenWatching)
    }

    @Test
    fun `android back navigates inside, double back on home exits`() {
        assertEquals(
            BackAction.CLOSE_OVERLAY,
            BackNav.decide(true, false, false, null, 0),
        )
        assertEquals(
            BackAction.CLOSE_TASK,
            BackNav.decide(false, true, false, null, 0),
        )
        assertEquals(
            BackAction.GO_HOME,
            BackNav.decide(false, false, false, null, 0),
        )
        assertEquals(
            BackAction.WARN_EXIT,
            BackNav.decide(false, false, true, null, 10_000),
        )
        assertEquals(
            BackAction.EXIT,
            BackNav.decide(false, false, true, 10_000, 11_500),
        )
        assertEquals(
            BackAction.WARN_EXIT,
            BackNav.decide(false, false, true, 10_000, 13_000),
        )
    }

    @Test
    fun `drawing only when explaining`() {
        assertTrue(ExplainGate.explaining("explain where the search button is"))
        assertTrue(ExplainGate.explaining("show me how to do it"))
        assertFalse(ExplainGate.explaining("open youtube and search lofi"))
        assertFalse(ExplainGate.drawingAllowed("search lofi", demo = false))
        assertTrue(ExplainGate.drawingAllowed("search lofi", demo = true))
    }

    @Test
    fun `three modes silent default`() {
        assertEquals(AssistantMode.SILENT, AssistantMode.fromName(null))
        assertFalse(AssistantMode.SILENT.micVisible)
        assertFalse(AssistantMode.SILENT.spokenRepliesAllowed(true))
        assertTrue(AssistantMode.CONVERSATIONAL.micVisible)
        assertFalse(AssistantMode.CONVERSATIONAL.spokenRepliesAllowed(false))
        assertTrue(AssistantMode.LIVE_NARRATOR.spokenRepliesAllowed(false))
        assertEquals(
            AssistantMode.CONVERSATIONAL,
            AssistantMode.fromName(null, legacySilentMode = false),
        )
    }
    @Test
    fun `voice state machine`() {
        assertEquals(
            VoiceState.NEEDS_PERMISSION,
            VoiceStateMachine.onMicTap(VoiceState.IDLE, false, true),
        )
        assertEquals(
            VoiceState.UNAVAILABLE,
            VoiceStateMachine.onMicTap(VoiceState.IDLE, true, false),
        )
        assertEquals(
            VoiceState.LISTENING,
            VoiceStateMachine.onMicTap(VoiceState.IDLE, true, true),
        )
        assertEquals(
            VoiceState.IDLE,
            VoiceStateMachine.onMicTap(VoiceState.LISTENING, true, true),
        )
        assertEquals(
            VoiceState.HEARD,
            VoiceStateMachine.onFinalResult(VoiceState.LISTENING, "open youtube"),
        )
        assertEquals(
            "Listening… speak now",
            VoiceStateMachine.listeningLabel(""),
        )
    }
}
