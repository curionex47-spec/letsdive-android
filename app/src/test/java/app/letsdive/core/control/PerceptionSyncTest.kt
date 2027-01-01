package app.letsdive.core.control

import app.letsdive.core.helper.HelperStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PerceptionSyncTest {
    @Test fun virtualPrimaryWhenProvedAndHelperReady() {
        val plan = PerceptionSync.plan(true, true, HelperStatus.READY, true, true, true)
        assertEquals(PerceptionRoute.VIRTUAL_BACKGROUND, plan.primary)
        assertTrue(plan.virtualDisplayRequested)
        assertEquals(4, plan.synced.size)
    }

    @Test fun autoCreateAttemptWithMainFallbackUntilProved() {
        val plan = PerceptionSync.plan(true, true, HelperStatus.READY, true, true, false)
        assertEquals(PerceptionRoute.ACCESSIBILITY_TREE, plan.primary)
        assertTrue(plan.virtualDisplayRequested)
        assertTrue(plan.plainWords.contains("main screen"))
    }

    @Test fun noVirtualWithoutHelper() {
        val plan = PerceptionSync.plan(true, true, HelperStatus.OFF, true, false, false)
        assertFalse(plan.virtualDisplayRequested)
        assertEquals(PerceptionRoute.ACCESSIBILITY_TREE, plan.primary)
    }

    @Test fun visionPrimaryWhenNoTree() {
        val plan = PerceptionSync.plan(false, true, HelperStatus.OFF, false, true, false)
        assertEquals(PerceptionRoute.LIVE_VISION, plan.primary)
    }
}
