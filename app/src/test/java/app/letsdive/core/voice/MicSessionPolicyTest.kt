package app.letsdive.core.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MicSessionPolicyTest {
    @Test fun tapOnceTogglesOnly() {
        assertTrue(MicSessionPolicy.onMicTap(false))
        assertFalse(MicSessionPolicy.onMicTap(true))
    }
    @Test fun idleRestartBacksOffNeverLoops() {
        assertEquals(600L, MicSessionPolicy.restartDelayMillis(0))
        assertTrue(MicSessionPolicy.restartDelayMillis(3) > 600L)
        assertEquals(8_000L, MicSessionPolicy.restartDelayMillis(99))
    }
    @Test fun wholeCommandWindows() {
        assertTrue(MicSessionPolicy.COMPLETE_SILENCE_MILLIS >= 2_000L)
        assertTrue(MicSessionPolicy.MIN_LISTEN_MILLIS >= 3_000L)
        assertTrue(MicSessionPolicy.BEEP_SUPPRESS_MILLIS in 300L..1_000L)
    }
}
