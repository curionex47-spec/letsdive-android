package app.letsdive.core.overlay

import app.letsdive.core.onboarding.OnboardingGate
import app.letsdive.core.onboarding.OnboardingPermission
import app.letsdive.core.onboarding.OnboardingProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CursorMotionTest {

    @Test fun travelStartsAndEndsExactlyWithEasing() {
        val from = Pt(0f, 0f)
        val to = Pt(300f, 400f)
        assertEquals(from, CursorTravel.positionAt(from, to, 0f, false))
        assertEquals(to, CursorTravel.positionAt(from, to, 1f, false))
        val mid = CursorTravel.positionAt(from, to, 0.5f, false)
        assertTrue(mid.distanceTo(from) > 100f)
        assertTrue(mid.distanceTo(to) > 100f)
        // Reduced motion: no travel, cursor at target.
        assertEquals(to, CursorTravel.positionAt(from, to, 0.1f, true))
        assertTrue(CursorTravel.travelMillis(from, to) in 220..750)
    }

    @Test fun pressDipRecovers() {
        assertEquals(1f, CursorTravel.pressScale(0f), 0.001f)
        assertTrue(CursorTravel.pressScale(0.5f) < 0.92f)
        assertEquals(1f, CursorTravel.pressScale(1f), 0.001f)
    }

    @Test fun freehandSmoothingPreservesEndpointsAndResamples() {
        val points = listOf(Pt(0f, 0f), Pt(50f, 80f), Pt(100f, 0f), Pt(150f, 80f))
        val smooth = Freehand.smooth(points)
        assertEquals(points.first(), smooth.first())
        assertEquals(points.last(), smooth.last())
        assertTrue(smooth.size > points.size)
        val resampled = Freehand.resample(smooth, 20f)
        for (i in 1 until resampled.size - 1) {
            val d = resampled[i].distanceTo(resampled[i - 1])
            assertTrue("spacing ~20 was $d", d in 15f..25f)
        }
        val half = Freehand.visibleUpTo(smooth, 0.5f)
        assertTrue(half.size in 2 until smooth.size)
        assertEquals(smooth, Freehand.visibleUpTo(smooth, 1f))
        assertTrue(Freehand.taperWidth(0f, 10f) < Freehand.taperWidth(0.5f, 10f))
        assertTrue(Freehand.drawMillis(smooth) in 450..2_400)
    }

    @Test fun captionAndPillState() {
        var caption = CaptionState()
        assertFalse(caption.visible)
        caption = caption.show("Opening Search…")
        assertTrue(caption.visible)
        caption = caption.toggled()
        assertFalse(caption.visible)
        var pill = PillState()
        assertFalse(pill.visible)
        assertFalse(pill.micOptedIn) // silent default
        pill = pill.show().togglePause()
        assertTrue(pill.visible && pill.paused)
        pill = pill.hide()
        assertFalse(pill.visible)
    }

    @Test fun demoSequenceIsLabelledAndBounded() {
        assertTrue(DemoSequence.STEPS.all { it.caption.startsWith("Demo") })
        assertTrue(DemoSequence.STEPS.any { it.primitive == CursorPrimitive.FREEHAND_DRAW })
    }

    @Test fun onboardingGateShowsOnceOnly() {
        assertEquals(
            OnboardingGate.Destination.LOADING,
            OnboardingGate.destination(settingsLoaded = false, onboardingComplete = false),
        )
        assertEquals(
            OnboardingGate.Destination.ONBOARDING,
            OnboardingGate.destination(settingsLoaded = true, onboardingComplete = false),
        )
        assertEquals(
            OnboardingGate.Destination.HOME,
            OnboardingGate.destination(settingsLoaded = true, onboardingComplete = true),
        )
        val progress = OnboardingProgress(setOf(OnboardingPermission.OVERLAY))
        assertEquals(1, progress.grantedCount)
        assertEquals(3, progress.total)
        assertFalse(progress.allGranted)
    }
}
