package app.letsdive.core.helper

import app.letsdive.core.automation.TapLadder
import app.letsdive.core.automation.TapStrategy
import app.letsdive.core.automation.NodeBounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Simulated helper: same validation + gate the real Shizuku bridge
 * and helper process apply, with a recording fake instead of a
 * shell-identity process (device proof stays NOT RUN until the
 * owner's phone test).
 */
private class FakeHelper(
    var optIn: Boolean = true,
    var status: HelperStatus = HelperStatus.READY,
) {
    val executed = mutableListOf<HelperPrimitive>()
    fun run(
        primitive: HelperPrimitive,
        screenWidth: Int = 1080,
        screenHeight: Int = 2400,
        targetIsPassword: Boolean = false,
        labels: Collection<String> = emptyList(),
    ): Boolean {
        if (HelperValidation.refusal(primitive, screenWidth, screenHeight) != null) {
            return false
        }
        if (!HelperGate.mayRun(
                optIn, status, targetIsPassword,
                HelperGate.screenLooksLikeSecurityCheck(labels),
            )
        ) return false
        executed += primitive
        return true
    }
}

class HelperCoreTest {

    @Test
    fun `helper is off by default and gate needs opt-in plus ready`() {
        assertFalse(
            HelperGate.mayRun(false, HelperStatus.READY, false, false),
        )
        assertFalse(
            HelperGate.mayRun(true, HelperStatus.OFF, false, false),
        )
        assertFalse(
            HelperGate.mayRun(
                true, HelperStatus.SERVER_STOPPED, false, false,
            ),
        )
        assertFalse(
            HelperGate.mayRun(true, HelperStatus.NOT_GRANTED, false, false),
        )
        assertTrue(
            HelperGate.mayRun(true, HelperStatus.READY, false, false),
        )
    }

    @Test
    fun `never helps on password or security screens`() {
        assertFalse(
            HelperGate.mayRun(true, HelperStatus.READY, true, false),
        )
        assertFalse(
            HelperGate.mayRun(true, HelperStatus.READY, false, true),
        )
        assertTrue(
            HelperGate.screenLooksLikeSecurityCheck(
                listOf("Verify it's you", "Enter OTP code"),
            ),
        )
        assertTrue(
            HelperGate.screenLooksLikeSecurityCheck(
                listOf("I'm not a robot"),
            ),
        )
        assertFalse(
            HelperGate.screenLooksLikeSecurityCheck(
                listOf("Search", "Home", "Subscriptions"),
            ),
        )
    }

    @Test
    fun `simulated helper runs each fixed primitive`() {
        val helper = FakeHelper()
        assertTrue(helper.run(HelperPrimitive.Tap(540, 120)))
        assertTrue(helper.run(HelperPrimitive.LongPress(540, 120, 600)))
        assertTrue(
            helper.run(HelperPrimitive.Swipe(100, 800, 100, 300, 300)),
        )
        assertTrue(helper.run(HelperPrimitive.Key(4))) // Back
        assertTrue(helper.run(HelperPrimitive.Screenshot))
        assertTrue(
            helper.run(HelperPrimitive.LaunchApp("com.google.android.youtube")),
        )
        assertEquals(6, helper.executed.size)
    }

    @Test
    fun `simulated helper refuses out-of-bounds and unlisted keys`() {
        val helper = FakeHelper()
        assertFalse(helper.run(HelperPrimitive.Tap(-5, 120)))
        assertFalse(helper.run(HelperPrimitive.Tap(540, 9999)))
        assertFalse(helper.run(HelperPrimitive.LongPress(540, 120, 50)))
        assertFalse(helper.run(HelperPrimitive.LongPress(540, 120, 9000)))
        assertFalse(
            helper.run(HelperPrimitive.Swipe(100, 800, 100, 300, 10)),
        )
        assertFalse(helper.run(HelperPrimitive.Key(26))) // Power
        assertFalse(helper.run(HelperPrimitive.Key(24))) // Volume up
        assertFalse(helper.run(HelperPrimitive.LaunchApp("not a package")))
        assertFalse(
            helper.run(HelperPrimitive.LaunchApp("x; rm -rf /")),
        )
        assertTrue(helper.executed.isEmpty())
    }

    @Test
    fun `simulated helper silent fallback when not ready`() {
        for (status in HelperStatus.entries - HelperStatus.READY) {
            val helper = FakeHelper(status = status)
            assertFalse(helper.run(HelperPrimitive.Tap(540, 120)))
            assertTrue(helper.executed.isEmpty())
        }
        val off = FakeHelper(optIn = false)
        assertFalse(off.run(HelperPrimitive.Tap(540, 120)))
    }

    @Test
    fun `helper rung sits after gestures and before vision`() {
        assertEquals(
            listOf(
                TapStrategy.SEMANTIC_CLICK,
                TapStrategy.GESTURE_CENTER,
                TapStrategy.GESTURE_OFFSET,
                TapStrategy.SHIZUKU_INJECT,
            ),
            TapLadder.RUNGS,
        )
        val tried = setOf(
            TapStrategy.SEMANTIC_CLICK,
            TapStrategy.GESTURE_CENTER,
            TapStrategy.GESTURE_OFFSET,
        )
        // Not ready: ladder exhausted, caller goes to vision.
        assertNull(TapLadder.next(tried, helperReady = false))
        // Ready: helper rung next, then exhausted.
        assertEquals(
            TapStrategy.SHIZUKU_INJECT,
            TapLadder.next(tried, helperReady = true),
        )
        assertNull(
            TapLadder.next(tried + TapStrategy.SHIZUKU_INJECT, true),
        )
    }

    @Test
    fun `helper point is an untried offset inside bounds`() {
        val bounds = NodeBounds(880, 40, 1040, 200)
        val centre = TapLadder.pointFor(
            TapStrategy.GESTURE_CENTER, bounds, 1080, 2400,
        )
        val offset = TapLadder.pointFor(
            TapStrategy.GESTURE_OFFSET, bounds, 1080, 2400,
        )
        val helperPoint = TapLadder.pointFor(
            TapStrategy.SHIZUKU_INJECT, bounds, 1080, 2400,
            triedPoints = listOfNotNull(centre, offset),
        )
        assertNotNull(helperPoint)
        assertTrue(bounds.contains(helperPoint!!.first, helperPoint.second))
        assertTrue(helperPoint != centre && helperPoint != offset)
    }
}
