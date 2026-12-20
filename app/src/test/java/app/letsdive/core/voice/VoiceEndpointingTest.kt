package app.letsdive.core.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 13 voice: whole command heard first, partials never dispatch,
 * stop immediate, queue while busy, one silent mode.
 */
class VoiceEndpointingTest {

    @Test fun partialNeverDispatches() {
        val acc = VoiceEndpointing.Accumulator()
        assertEquals("Open YouTube", acc.onPartial("Open YouTube"))
        // Even long after, a partial alone is not a command.
        assertNull(acc.pollDispatch(nowMillis = 60_000))
        assertFalse(acc.hasPendingCommand)
    }

    @Test fun wholeCommandAccumulatesAcrossUtterances() {
        val acc = VoiceEndpointing.Accumulator(debounceMillis = 1_200)
        // Owner: "Open YouTube" (pause) "and search Techno Gamer".
        // The Phase 12 bug acted on the first fragment immediately.
        assertNull(acc.onFinal("Open YouTube", nowMillis = 1_000))
        assertNull(acc.pollDispatch(nowMillis = 1_500)) // still talking
        assertNull(
            acc.onFinal("and search Techno Gamer", nowMillis = 1_800),
        )
        assertNull(acc.pollDispatch(nowMillis = 2_500)) // debounce
        assertEquals(
            "Open YouTube and search Techno Gamer",
            acc.pollDispatch(nowMillis = 3_100),
        )
        // Accumulator cleared for the next command; listening stays open.
        assertNull(acc.pollDispatch(nowMillis = 9_000))
    }

    @Test fun repeatedUtteranceNotDoubled() {
        val acc = VoiceEndpointing.Accumulator(debounceMillis = 100)
        acc.onFinal("open WhatsApp", nowMillis = 0)
        acc.onFinal("open WhatsApp", nowMillis = 50)
        assertEquals("open WhatsApp", acc.pollDispatch(nowMillis = 200))
    }

    @Test fun stopIsImmediate() {
        val acc = VoiceEndpointing.Accumulator()
        acc.onFinal("open YouTube and search", nowMillis = 0)
        assertEquals("stop", acc.onFinal("stop", nowMillis = 100))
        assertFalse(acc.hasPendingCommand)
        assertTrue(VoiceEndpointing.isStopCommand("Stop."))
        assertTrue(VoiceEndpointing.isStopCommand("band karo"))
        assertFalse(VoiceEndpointing.isStopCommand("stop the video"))
    }

    @Test fun queueWhileBusyAndStopJumpsIt() {
        val queue = VoiceEndpointing.CommandQueue()
        assertFalse(queue.offer("search lofi"))
        assertFalse(queue.offer("play first result"))
        assertEquals(2, queue.size)
        assertEquals("search lofi", queue.poll())
        // Stop clears everything queued.
        assertTrue(queue.offer("stop"))
        assertEquals(0, queue.size)
        assertNull(queue.poll())
    }

    @Test fun listeningLabelsArePlain() {
        assertEquals(
            "Listening… speak now",
            VoiceEndpointing.pillLabel(
                VoiceEndpointing.ListeningState.LISTENING, "",
            ),
        )
        assertEquals(
            "Open YouTube and search",
            VoiceEndpointing.pillLabel(
                VoiceEndpointing.ListeningState.HEARING,
                "Open YouTube and search",
            ),
        )
    }
}
