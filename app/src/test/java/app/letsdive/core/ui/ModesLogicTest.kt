package app.letsdive.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 13: ONE silent mode only. Voice is input only; replies are
 * bubble text; no modes, no narration, no spoken replies.
 */
class ModesLogicTest {

    @Test
    fun `one silent mode - mic visible, never speaks`() {
        assertTrue(SilentPolicy.MIC_VISIBLE)
        assertFalse(SilentPolicy.SPOKEN_REPLIES)
        assertFalse(SilentPolicy.NARRATES)
    }

    @Test
    fun `voice command dispatches task immediately with bubble reply`() {
        val plan = ConversationalDispatch.plan(
            "open youtube and search lofi beats",
            taskRunning = false,
        )
        assertEquals("open youtube and search lofi beats", plan.dispatchTask)
        assertTrue(plan.reply.isNotBlank())
        assertTrue(plan.replyConcurrentWithTask)
        assertFalse(plan.stopRequested)
        // Smalltalk: reply only, no invented task.
        val hi = ConversationalDispatch.plan(
            "hello", taskRunning = false,
        )
        assertNull(hi.dispatchTask)
        assertTrue(hi.reply.contains("What should I do"))
    }

    @Test
    fun `stop halts at once, correction amends running task`() {
        val stop = ConversationalDispatch.plan(
            "stop", taskRunning = true,
        )
        assertTrue(stop.stopRequested)
        assertNull(stop.dispatchTask)
        val fix = ConversationalDispatch.plan(
            "no, search jazz instead",
            taskRunning = true,
        )
        assertEquals("no, search jazz instead", fix.amendment)
        assertNull(fix.dispatchTask)
        assertTrue(fix.replyConcurrentWithTask)
    }

    @Test
    fun `chat intent separates tasks from smalltalk`() {
        assertTrue(ChatIntent.isTask("open WhatsApp"))
        assertTrue(ChatIntent.isTask("search Techno Gamer on YouTube"))
        assertFalse(ChatIntent.isTask("hello"))
        assertEquals(
            "Hi! What should I do for you?",
            ChatIntent.smallTalkReply("hi"),
        )
    }
}
