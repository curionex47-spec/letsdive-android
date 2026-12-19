package app.letsdive.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Three modes: Quiet / Talk with me / Tell me as you work. */
class ModesLogicTest {

    @Test
    fun `quiet is default, no mic, no speech`() {
        assertEquals(AssistantMode.SILENT, AssistantMode.fromName(null))
        assertFalse(AssistantMode.SILENT.micVisible)
        assertFalse(AssistantMode.SILENT.spokenRepliesAllowed(true))
        assertTrue(AssistantMode.CONVERSATIONAL.micVisible)
        assertTrue(AssistantMode.LIVE_NARRATOR.micVisible)
        // Legacy stored values map into the three modes.
        assertEquals(AssistantMode.CONVERSATIONAL, AssistantMode.fromName("VOICE_IN"))
        assertEquals(AssistantMode.CONVERSATIONAL, AssistantMode.fromName("VOICE_IN_OUT"))
        assertEquals(AssistantMode.LIVE_NARRATOR, AssistantMode.fromName("LIVE_NARRATOR"))
    }

    @Test
    fun `switching to quiet kills speech and mic instantly`() {
        for (from in AssistantMode.entries) {
            val effects = ModeMachine.transition(from, AssistantMode.SILENT)
            assertTrue(effects.stopSpeechNow)
            assertTrue(effects.stopMicNow)
            assertFalse(effects.micVisible)
        }
        val toTalk = ModeMachine.transition(
            AssistantMode.SILENT, AssistantMode.CONVERSATIONAL,
        )
        assertFalse(toTalk.stopSpeechNow)
        assertTrue(toTalk.micVisible)
        // Cycle order for pill button / Home chip.
        assertEquals(AssistantMode.CONVERSATIONAL, AssistantMode.SILENT.next())
        assertEquals(AssistantMode.LIVE_NARRATOR, AssistantMode.CONVERSATIONAL.next())
        assertEquals(AssistantMode.SILENT, AssistantMode.LIVE_NARRATOR.next())
    }

    @Test
    fun `conversational never narrates every tap`() {
        assertFalse(AssistantMode.CONVERSATIONAL.narratesEveryTap)
        assertFalse(AssistantMode.CONVERSATIONAL.narratesMilestones)
        assertFalse(AssistantMode.LIVE_NARRATOR.narratesEveryTap)
        assertTrue(AssistantMode.LIVE_NARRATOR.narratesMilestones)
        // Spoken reply in Talk-with-me needs its toggle; narrator speaks.
        assertFalse(AssistantMode.CONVERSATIONAL.spokenRepliesAllowed(false))
        assertTrue(AssistantMode.CONVERSATIONAL.spokenRepliesAllowed(true))
        assertTrue(AssistantMode.LIVE_NARRATOR.spokenRepliesAllowed(false))
    }

    @Test
    fun `narrator speaks milestones only, throttled, deduped`() {
        assertNull(NarratorPolicy.milestoneFor("Tapping Search"))
        assertNull(NarratorPolicy.milestoneFor("Typing \"lofi\"…"))
        assertNull(NarratorPolicy.milestoneFor("Scrolling…"))
        assertEquals(
            Milestone.APP_OPENED,
            NarratorPolicy.milestoneFor("Opening YouTube…"),
        )
        assertEquals(
            Milestone.SWITCHING_PROVIDER,
            NarratorPolicy.milestoneFor("Switching to Gemini…"),
        )
        assertEquals(
            Milestone.REVIEW_NEEDED,
            NarratorPolicy.milestoneFor("Check this before it goes out"),
        )
        val throttle = NarratorThrottle()
        assertTrue(
            throttle.shouldSpeak(
                AssistantMode.LIVE_NARRATOR, Milestone.SEARCHING, "Searching…", 0,
            ),
        )
        // Same milestone/text inside the gap: silent.
        assertFalse(
            throttle.shouldSpeak(
                AssistantMode.LIVE_NARRATOR, Milestone.SEARCHING, "Searching…", 1_000,
            ),
        )
        assertFalse(
            throttle.shouldSpeak(
                AssistantMode.LIVE_NARRATOR, Milestone.APP_OPENED, "Opening X…", 2_000,
            ),
        )
        // After the gap a new milestone speaks; urgent always speaks.
        assertTrue(
            throttle.shouldSpeak(
                AssistantMode.LIVE_NARRATOR, Milestone.APP_OPENED, "Opening X…", 7_000,
            ),
        )
        assertTrue(
            throttle.shouldSpeak(
                AssistantMode.LIVE_NARRATOR, Milestone.DONE, "Done", 7_100,
            ),
        )
        // Other modes never narrate.
        assertFalse(
            NarratorThrottle().shouldSpeak(
                AssistantMode.CONVERSATIONAL, Milestone.DONE, "Done", 0,
            ),
        )
        assertFalse(
            NarratorThrottle().shouldSpeak(
                AssistantMode.SILENT, Milestone.DONE, "Done", 0,
            ),
        )
    }

    @Test
    fun `voice command dispatches task immediately with concurrent reply`() {
        val plan = ConversationalDispatch.plan(
            "open youtube and search lofi beats",
            AssistantMode.CONVERSATIONAL, taskRunning = false,
        )
        // Execution dispatched now AND reply emitted at the same time:
        // never chat-only, never waiting for conversation end.
        assertEquals("open youtube and search lofi beats", plan.dispatchTask)
        assertTrue(plan.reply.isNotBlank())
        assertTrue(plan.replyConcurrentWithTask)
        assertFalse(plan.stopRequested)
        // Smalltalk: reply only, no invented task.
        val hi = ConversationalDispatch.plan(
            "hello", AssistantMode.CONVERSATIONAL, taskRunning = false,
        )
        assertNull(hi.dispatchTask)
        assertTrue(hi.reply.contains("What should I do"))
    }

    @Test
    fun `barge in stop during speech and task, correction amends`() {
        // Mic tap while speaking interrupts into listening.
        assertEquals(
            ModeMachine.BargeIn.STOP_SPEAKING_AND_LISTEN,
            ModeMachine.bargeIn(AssistantMode.CONVERSATIONAL, speaking = true, listening = false),
        )
        assertEquals(
            ModeMachine.BargeIn.STOP_LISTENING,
            ModeMachine.bargeIn(AssistantMode.CONVERSATIONAL, speaking = false, listening = true),
        )
        assertEquals(
            ModeMachine.BargeIn.IGNORED_SILENT,
            ModeMachine.bargeIn(AssistantMode.SILENT, speaking = true, listening = false),
        )
        // Spoken "stop" mid-task halts, even while narrator speaks.
        val stop = ConversationalDispatch.plan(
            "stop", AssistantMode.LIVE_NARRATOR, taskRunning = true,
        )
        assertTrue(stop.stopRequested)
        assertNull(stop.dispatchTask)
        // Correction amends the running task, visibly, without restart.
        val fix = ConversationalDispatch.plan(
            "no, search jazz instead",
            AssistantMode.CONVERSATIONAL, taskRunning = true,
        )
        assertEquals("no, search jazz instead", fix.amendment)
        assertNull(fix.dispatchTask)
        assertTrue(fix.replyConcurrentWithTask)
    }
}
