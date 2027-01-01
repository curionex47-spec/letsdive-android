package app.letsdive.core.control

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlModeTest {

    @Test
    fun `no cursor is the default and legacy values fall back to it`() {
        assertEquals(ControlMode.NO_CURSOR, ControlMode.fromStored(null))
        assertEquals(ControlMode.NO_CURSOR, ControlMode.fromStored("junk"))
        assertEquals(ControlMode.NO_CURSOR, ControlModeStateMachine().preferred)
        assertEquals(
            ControlMode.CURSOR, ControlMode.fromStored("CURSOR"),
        )
    }

    @Test
    fun `no cursor presentation is seamless bubble plus ripple`() {
        val p = ControlModePolicy.presentation(
            ControlMode.NO_CURSOR, explaining = false,
        )
        assertFalse(p.showTravellingCursor)
        assertTrue(p.showBubble)
        assertTrue(p.showLandingRipple)
        assertFalse(p.showAnnotation)
    }

    @Test
    fun `annotation ink only when explaining in both modes`() {
        assertTrue(
            ControlModePolicy.presentation(
                ControlMode.NO_CURSOR, explaining = true,
            ).showAnnotation,
        )
        assertTrue(
            ControlModePolicy.presentation(
                ControlMode.CURSOR, explaining = true,
            ).showAnnotation,
        )
        assertFalse(
            ControlModePolicy.presentation(
                ControlMode.CURSOR, explaining = false,
            ).showAnnotation,
        )
    }

    @Test
    fun `cursor mode travels and bubble can be silenced`() {
        val p = ControlModePolicy.presentation(
            ControlMode.CURSOR, explaining = false, captionEnabled = false,
        )
        assertTrue(p.showTravellingCursor)
        assertFalse(p.showBubble)
    }

    @Test
    fun `failed no-cursor step borrows cursor then switches back`() {
        val machine = ControlModeStateMachine()
        assertEquals("No cursor", machine.pillLabel())
        assertTrue(machine.onStepFailed())
        assertEquals(ControlMode.CURSOR, machine.effective)
        assertEquals(ControlMode.NO_CURSOR, machine.preferred)
        assertTrue(machine.cursorBorrowed)
        assertEquals("Cursor for this step", machine.pillLabel())
        // Second failure while borrowed: no double switch.
        assertFalse(machine.onStepFailed())
        assertTrue(machine.onStepFinished())
        assertEquals(ControlMode.NO_CURSOR, machine.effective)
        assertFalse(machine.cursorBorrowed)
        assertEquals("No cursor", machine.pillLabel())
    }

    @Test
    fun `cursor preference never auto-switches`() {
        val machine = ControlModeStateMachine(ControlMode.CURSOR)
        assertFalse(machine.onStepFailed())
        assertEquals(ControlMode.CURSOR, machine.effective)
        assertFalse(machine.onStepFinished())
        assertEquals("Cursor", machine.pillLabel())
    }

    @Test
    fun `owner change applies now and cancels a borrowed cursor`() {
        val machine = ControlModeStateMachine()
        machine.onStepFailed()
        machine.setPreferred(ControlMode.CURSOR)
        assertEquals(ControlMode.CURSOR, machine.effective)
        assertFalse(machine.cursorBorrowed)
        machine.setPreferred(ControlMode.NO_CURSOR)
        assertEquals(ControlMode.NO_CURSOR, machine.effective)
    }

    @Test
    fun `both modes have the same gesture set`() {
        val expected = setOf(
            "tap", "long_press", "swipe", "scroll", "set_text",
            "back", "home", "submit", "open_app",
        )
        assertEquals(
            expected, ControlModePolicy.gestureSet(ControlMode.NO_CURSOR),
        )
        assertEquals(
            expected, ControlModePolicy.gestureSet(ControlMode.CURSOR),
        )
    }
}
