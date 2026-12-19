package app.letsdive.core.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayLogicTest {

    @Test
    fun `icon size and opacity are clamped to safe ranges`() {
        assertEquals(40, OverlayGeometry.clampIconDp(10))
        assertEquals(48, OverlayGeometry.clampIconDp(48))
        assertEquals(64, OverlayGeometry.clampIconDp(200))
        assertEquals(0.35f, OverlayGeometry.clampOpacity(0f), 0.001f)
        assertEquals(1.0f, OverlayGeometry.clampOpacity(2f), 0.001f)
        assertEquals(0.95f, OverlayGeometry.clampOpacity(Float.NaN), 0.001f)
    }

    @Test
    fun `coordinates clamp fully on screen`() {
        assertEquals(0, OverlayGeometry.clampCoordinate(-50, 1080, 144))
        assertEquals(936, OverlayGeometry.clampCoordinate(5000, 1080, 144))
        assertEquals(400, OverlayGeometry.clampCoordinate(400, 1080, 144))
        // Window larger than screen pins to origin, never negative.
        assertEquals(0, OverlayGeometry.clampCoordinate(100, 100, 200))
    }

    @Test
    fun `docking picks nearest edge and insets by margin`() {
        assertEquals(DockEdge.LEFT, OverlayGeometry.dockEdge(100f, 1080))
        assertEquals(DockEdge.RIGHT, OverlayGeometry.dockEdge(900f, 1080))
        assertEquals(DockEdge.RIGHT, OverlayGeometry.dockEdge(540f, 1080))
        assertEquals(24, OverlayGeometry.dockedX(DockEdge.LEFT, 1080, 144, 24))
        assertEquals(912, OverlayGeometry.dockedX(DockEdge.RIGHT, 1080, 144, 24))
    }

    @Test
    fun `y fraction round-trips across rotation-sized screens`() {
        val fraction = OverlayGeometry.yFraction(y = 700, screenHeight = 2400, windowHeight = 144)
        assertEquals(700, OverlayGeometry.yFromFraction(fraction, 2400, 144))
        // Same fraction on a shorter (landscape) screen stays proportional.
        val landscapeY = OverlayGeometry.yFromFraction(fraction, 1080, 144)
        assertTrue(landscapeY in 0..936)
        assertEquals(0f, OverlayGeometry.yFraction(50, 100, 200), 0.001f)
        assertEquals(0, OverlayGeometry.yFromFraction(Float.NaN, 0, 144))
    }

    @Test
    fun `persisted position restore sanitises corrupt values`() {
        assertEquals(
            OverlayPosition(DockEdge.LEFT, 0.5f),
            OverlayGeometry.restore("LEFT", 0.5f),
        )
        assertEquals(OverlayPosition.DEFAULT, OverlayGeometry.restore("garbage", null))
        assertEquals(1f, OverlayGeometry.restore("RIGHT", 7f).yFraction, 0.001f)
        assertEquals(
            OverlayPosition.DEFAULT.yFraction,
            OverlayGeometry.restore(null, Float.NaN).yFraction, 0.001f,
        )
    }

    @Test
    fun `drag requires passing touch slop`() {
        assertFalse(OverlayGeometry.isDrag(3f, 4f, 20f))
        assertTrue(OverlayGeometry.isDrag(30f, 0f, 20f))
        assertFalse(OverlayGeometry.isDrag(0f, 0f, 20f))
    }

    @Test
    fun `overlay state machine follows legal transitions only`() {
        var s = OverlaySurface.HIDDEN
        s = OverlayStateMachine.transition(s, OverlayEvent.TAP_ICON)
        assertEquals(OverlaySurface.HIDDEN, s) // cannot expand from hidden
        s = OverlayStateMachine.transition(s, OverlayEvent.SHOW)
        assertEquals(OverlaySurface.ICON, s)
        s = OverlayStateMachine.transition(s, OverlayEvent.TAP_ICON)
        assertEquals(OverlaySurface.EXPANDED, s)
        s = OverlayStateMachine.transition(s, OverlayEvent.COLLAPSE)
        assertEquals(OverlaySurface.ICON, s) // collapse returns to exact icon
        s = OverlayStateMachine.transition(s, OverlayEvent.PAUSE)
        assertEquals(OverlaySurface.PAUSED_ICON, s)
        s = OverlayStateMachine.transition(s, OverlayEvent.RESUME)
        assertEquals(OverlaySurface.ICON, s)
        s = OverlayStateMachine.transition(s, OverlayEvent.TAP_ICON)
        s = OverlayStateMachine.transition(s, OverlayEvent.OPEN_APP)
        assertEquals(OverlaySurface.ICON, s)
    }

    @Test
    fun `stop and permission loss always hide from any state`() {
        for (state in OverlaySurface.entries) {
            assertEquals(
                OverlaySurface.HIDDEN,
                OverlayStateMachine.transition(state, OverlayEvent.STOP),
            )
            assertEquals(
                OverlaySurface.HIDDEN,
                OverlayStateMachine.transition(state, OverlayEvent.PERMISSION_LOST),
            )
        }
        assertFalse(OverlayStateMachine.isVisible(OverlaySurface.HIDDEN))
        assertTrue(OverlayStateMachine.isVisible(OverlaySurface.PAUSED_ICON))
    }

    @Test
    fun `cursor shows only during a primitive and never idle paused or disabled`() {
        val start = 1_000L
        assertTrue(
            CursorVisibility.shouldShow(
                cursorEnabled = true, surface = OverlaySurface.ICON,
                primitiveStartedAtMillis = start, primitive = CursorPrimitive.TAP_PULSE,
                nowMillis = start + 100, reducedMotion = false,
            ),
        )
        // Idle: no primitive.
        assertFalse(
            CursorVisibility.shouldShow(true, OverlaySurface.ICON, null, null, start, false),
        )
        // Finished primitive fades out and stays gone.
        assertFalse(
            CursorVisibility.shouldShow(
                true, OverlaySurface.ICON, start, CursorPrimitive.TAP_PULSE,
                start + CursorPrimitive.TAP_PULSE.durationMillis(false), false,
            ),
        )
        // Disabled / paused / hidden all suppress it.
        assertFalse(
            CursorVisibility.shouldShow(
                false, OverlaySurface.ICON, start, CursorPrimitive.TAP_PULSE, start + 10, false,
            ),
        )
        assertFalse(
            CursorVisibility.shouldShow(
                true, OverlaySurface.PAUSED_ICON, start, CursorPrimitive.TAP_PULSE, start + 10, false,
            ),
        )
        assertFalse(
            CursorVisibility.shouldShow(
                true, OverlaySurface.HIDDEN, start, CursorPrimitive.TAP_PULSE, start + 10, false,
            ),
        )
        // Clock skew (now before start) never shows.
        assertFalse(
            CursorVisibility.shouldShow(
                true, OverlaySurface.ICON, start, CursorPrimitive.TAP_PULSE, start - 1, false,
            ),
        )
    }

    @Test
    fun `reduced motion shortens every primitive and progress clamps`() {
        for (primitive in CursorPrimitive.entries) {
            assertTrue(primitive.durationMillis(true) < primitive.durationMillis(false))
            assertEquals(0f, CursorVisibility.progress(primitive, 1000, 500, false), 0.001f)
            assertEquals(1f, CursorVisibility.progress(primitive, 1000, 999_999, false), 0.001f)
        }
    }
}
