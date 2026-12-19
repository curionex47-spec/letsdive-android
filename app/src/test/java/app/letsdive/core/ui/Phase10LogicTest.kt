package app.letsdive.core.ui

import app.letsdive.domain.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phase 10 owner-feedback logic: reasons, bubble, key save, stop. */
class Phase10LogicTest {

    @Test
    fun `not started without key explains and offers add key`() {
        val r = taskReason(TaskStatus.RECEIVED, hasApiKey = false)
        assertTrue(r.text.contains("no API key", ignoreCase = true))
        assertEquals(TaskFix.ADD_KEY, r.fix)
        assertEquals("Add key", r.fixLabel)
    }

    @Test
    fun `not started with key offers run now`() {
        val r = taskReason(TaskStatus.RECEIVED, hasApiKey = true)
        assertEquals(TaskFix.RUN_NOW, r.fix)
    }

    @Test
    fun `paused blocked failed completed reasons`() {
        assertEquals(TaskFix.RESUME, taskReason(TaskStatus.PAUSED, true).fix)
        assertEquals(TaskFix.RETRY, taskReason(TaskStatus.FAILED, true).fix)
        assertEquals(TaskFix.ADD_KEY, taskReason(TaskStatus.BLOCKED, false).fix)
        assertEquals(TaskFix.NONE, taskReason(TaskStatus.COMPLETED, true).fix)
        assertEquals("Done", taskReason(TaskStatus.COMPLETED, true).text)
    }

    @Test
    fun `bubble flips near edges and stays on screen`() {
        // Centre: BELOW-right (Phase 11: bubble under the cursor).
        val centre = placeBubble(400f, 800f, 300f, 90f, 1080f, 2200f)
        assertEquals(BubbleSide.BELOW_RIGHT, centre.side)
        assertTrue(centre.y > 800f)
        // Right edge: flips left, still below.
        val right = placeBubble(1020f, 800f, 300f, 90f, 1080f, 2200f)
        assertEquals(BubbleSide.BELOW_LEFT, right.side)
        assertTrue(right.x >= 0f && right.x + 300f <= 1080f)
        // Top edge: goes below.
        val top = placeBubble(400f, 60f, 300f, 90f, 1080f, 2200f)
        assertEquals(BubbleSide.BELOW_RIGHT, top.side)
        assertTrue(top.y >= 0f)
        // Top-right corner: below-left, clamped.
        val corner = placeBubble(1060f, 40f, 300f, 90f, 1080f, 2200f)
        assertEquals(BubbleSide.BELOW_LEFT, corner.side)
        // Bottom edge: no room below, flips above.
        val bottom = placeBubble(400f, 2150f, 300f, 90f, 1080f, 2200f)
        assertEquals(BubbleSide.ABOVE_RIGHT, bottom.side)
        assertTrue(bottom.y + 90f <= 2200f)
        assertTrue(corner.x + 300f <= 1080f && corner.y + 90f <= 2200f)
    }

    @Test
    fun `key validation rejects junk, accepts real-shaped key`() {
        assertTrue(validateApiKey("") is KeySaveOutcome.Rejected)
        assertTrue(validateApiKey("short") is KeySaveOutcome.Rejected)
        assertTrue(validateApiKey("sk-or-v1- has spaces in it ok") is KeySaveOutcome.Rejected)
        assertNull(validateApiKey("sk-or-v1-0123456789abcdef0123456789abcdef"))
    }

    @Test
    fun `key save failure maps to honest message, never throws`() {
        val f = keySaveFailure(IllegalArgumentException("bad"))
        assertTrue(f.message.isNotBlank())
        val g = keySaveFailure(RuntimeException("boom"))
        assertTrue(g.message.contains("Try again"))
    }

    @Test
    fun `stop always lands from every state`() {
        for (state in PillRunState.entries) {
            val stopping = PillStopMachine.onStop(state)
            assertTrue(
                stopping == PillRunState.STOPPING || stopping == PillRunState.STOPPED,
            )
            assertEquals(PillRunState.STOPPED, PillStopMachine.onStopped(stopping))
        }
        // Idle stop settles immediately (owner bug 3: stranded Stopping).
        assertEquals(PillRunState.STOPPED, PillStopMachine.onStop(PillRunState.IDLE))
    }

    @Test
    fun `bubble and stop control visibility follow run state`() {
        assertTrue(PillStopMachine.bubbleVisible(PillRunState.RUNNING))
        assertFalse(PillStopMachine.bubbleVisible(PillRunState.STOPPED))
        assertFalse(PillStopMachine.bubbleVisible(PillRunState.IDLE))
        assertTrue(PillStopMachine.stopControlVisible(PillRunState.RUNNING))
        assertFalse(PillStopMachine.stopControlVisible(PillRunState.STOPPED))
    }

    @Test
    fun `pause resume transitions are guarded`() {
        assertEquals(
            PillRunState.PAUSED,
            PillStopMachine.onPause(PillRunState.RUNNING),
        )
        assertEquals(
            PillRunState.IDLE,
            PillStopMachine.onPause(PillRunState.IDLE),
        )
        assertEquals(
            PillRunState.RUNNING,
            PillStopMachine.onResume(PillRunState.PAUSED),
        )
        assertEquals(
            PillRunState.STOPPED,
            PillStopMachine.onResume(PillRunState.STOPPED),
        )
    }

    @Test
    fun `human time size and quota lines`() {
        val now = 1_700_000_000_000L
        assertEquals("just now", humanTime(now - 10_000, now))
        assertEquals("5 min ago", humanTime(now - 5 * 60_000, now))
        assertEquals("yesterday", humanTime(now - 86_400_000, now))
        assertEquals("512 B", humanSize(512))
        assertEquals("2 KB", humanSize(2048))
        assertEquals("12 of 50 free requests used today", quotaLine(12, 50))
        assertEquals("3 requests used today", quotaLine(3, null))
    }
}
