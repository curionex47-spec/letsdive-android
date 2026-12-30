package app.letsdive.core.observation

import app.letsdive.core.automation.NodeBounds
import app.letsdive.core.automation.NodeSnapshot
import app.letsdive.core.automation.ScreenSnapshot
import app.letsdive.core.automation.Selector
import app.letsdive.core.automation.SelectorResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ObservationLogicTest {

    private fun node(
        text: String? = "OK", password: Boolean = false, clickable: Boolean = true,
    ) = NodeSnapshot(
        index = 0, depth = 1, text = if (password) null else text,
        contentDescription = null, className = "android.widget.Button",
        viewId = "app:id/ok", bounds = NodeBounds(0, 0, 100, 50),
        clickable = clickable, longClickable = false, editable = password,
        scrollable = false, enabled = true, focused = password,
        password = password, visible = true,
    )

    private fun snapshot(nodes: List<NodeSnapshot>) = ScreenSnapshot(
        packageName = "com.example", windowTitle = "Main", nodes = nodes,
        capturedAtMillis = 1_000, screenWidth = 1080, screenHeight = 2400,
        keyboardVisible = false,
    )

    @Test fun samplingIdleIsZeroAndNeverAccepts() {
        val c = AdaptiveSamplingController()
        assertEquals(0, c.targetFps)
        assertFalse(c.shouldAcceptFrame(10_000, null))
        c.setEnabled(true) // settled + semantic sufficient
        assertEquals(0, c.targetFps)
    }

    @Test fun samplingRisesWithUncertaintyAndIsCappedAndHalvedBySemantics() {
        val c = AdaptiveSamplingController()
        c.setEnabled(true)
        c.setSemanticSufficient(false)
        c.setUncertainty(ObservationUncertainty.CHANGING)
        assertEquals(2, c.targetFps)
        c.setUncertainty(ObservationUncertainty.UNCERTAIN)
        assertEquals(8, c.targetFps)
        assertTrue(c.targetFps <= AdaptiveSamplingController.MAX_FPS)
        c.setSemanticSufficient(true)
        assertEquals(4, c.targetFps)
        c.setUncertainty(ObservationUncertainty.BLOCKED)
        assertEquals(0, c.targetFps)
    }

    @Test fun samplingIntervalGateDropsOverRateFrames() {
        val c = AdaptiveSamplingController()
        c.setEnabled(true); c.setSemanticSufficient(false)
        c.setUncertainty(ObservationUncertainty.UNCERTAIN) // 8 fps => 125 ms
        assertTrue(c.shouldAcceptFrame(1_000, null))
        assertFalse(c.shouldAcceptFrame(1_050, 1_000))
        assertTrue(c.shouldAcceptFrame(1_125, 1_000))
    }

    @Test fun boundedQueueEvictsOldestAndCountsDrops() {
        val q = BoundedFrameQueue<Int>(capacity = 2)
        assertNull(q.offer(1)); assertNull(q.offer(2))
        assertEquals(1, q.offer(3))
        assertEquals(1L, q.droppedCount)
        assertEquals(2, q.poll()); assertEquals(3, q.poll()); assertNull(q.poll())
    }

    @Test fun frameScalerDownscalesOnly() {
        assertEquals(324 to 720, FrameScaler.scaledSize(1080, 2400))
        assertEquals(400 to 300, FrameScaler.scaledSize(400, 300))
        assertEquals(0 to 0, FrameScaler.scaledSize(0, 100))
    }

    @Test fun semanticResolvedTargetNeverUsesVision() {
        val snap = snapshot(listOf(node()))
        val decision = VisionFallbackPolicy.decide(
            snap, SelectorResult.Unique(node(), Selector.Strategy.VIEW_ID),
        )
        assertEquals(ObservationRoute.SEMANTIC, decision.route)
    }

    @Test fun ambiguousOrMissingTargetFallsBackToVision() {
        val snap = snapshot(listOf(node()))
        assertEquals(
            ObservationRoute.VISION_FALLBACK,
            VisionFallbackPolicy.decide(
                snap, SelectorResult.Ambiguous(listOf(node(), node()), Selector.Strategy.TEXT),
            ).route,
        )
        assertEquals(
            ObservationRoute.VISION_FALLBACK,
            VisionFallbackPolicy.decide(snap, SelectorResult.NotFound(Selector.Strategy.TEXT)).route,
        )
    }

    @Test fun partialAndUnsupportedFallBackAndNullBlocks() {
        val partial = snapshot(listOf(node(text = null, clickable = false),
            node(text = null, clickable = false), node(text = null, clickable = false)))
        assertEquals(ObservationRoute.VISION_FALLBACK, VisionFallbackPolicy.decide(partial, null).route)
        val unsupported = snapshot(emptyList())
        assertEquals(ObservationRoute.VISION_FALLBACK, VisionFallbackPolicy.decide(unsupported, null).route)
        assertEquals(ObservationRoute.BLOCKED, VisionFallbackPolicy.decide(null, null).route)
    }

    @Test fun frameSaveRefusedWithPasswordOrNoSnapshot() {
        assertFalse(FrameSaveGuard.canSave(snapshot(listOf(node(password = true)))).first)
        assertFalse(FrameSaveGuard.canSave(null).first)
        assertTrue(FrameSaveGuard.canSave(snapshot(listOf(node()))).first)
    }

    @Test fun captureSessionConsentDeniedExpiredAndIllegalTransitions() {
        val m = CaptureSessionMachine()
        assertFalse(m.consentGranted()) // cannot grant before asking
        assertTrue(m.requestConsent())
        assertTrue(m.consentDenied())
        assertEquals(CaptureSessionState.CONSENT_DENIED, m.state)
        assertTrue(m.requestConsent())
        assertTrue(m.consentGranted())
        assertTrue(m.isActive)
        assertTrue(m.systemStopped())
        assertEquals(CaptureSessionState.EXPIRED, m.state)
        assertFalse(m.stopByUser()) // already expired
        assertTrue(m.requestConsent()) // fresh consent after expiry
        assertTrue(m.consentGranted())
        assertTrue(m.stopByUser())
        assertEquals(CaptureSessionState.STOPPED_BY_USER, m.state)
    }

    @Test fun metricsAggregationRealPercentilesAndEmptyIsNull() {
        assertNull(MetricsAggregator.aggregate("x", emptyList()))
        val agg = MetricsAggregator.aggregate("x", (1L..100L).toList())!!
        assertEquals(100, agg.count)
        assertEquals(100L, agg.lastMs)
        assertEquals(50L, agg.p50Ms)
        assertEquals(95L, agg.p95Ms)
        assertEquals(50.5, agg.meanMs, 0.001)
        // Negative samples are discarded, not averaged in.
        assertEquals(1, MetricsAggregator.aggregate("x", listOf(-5, 10))!!.count)
    }

    @Test fun patternCacheInvalidatesOnContextChangeAndExpiry() {
        val cache = ScreenPatternCache()
        val pattern = ScreenPattern("sig-1", "com.example", "Main", "app:id/ok",
            0, 0, 100, 50, validatedAtMillis = 1_000)
        cache.put(pattern)
        assertEquals(1, cache.lookup("sig-1", "com.example", "Main", 2_000)?.hitCount)
        assertNull(cache.lookup("sig-1", "com.other", "Main", 2_000))
        assertEquals(0, cache.size)
        cache.put(pattern)
        cache.onContextChanged("com.other", "Main")
        assertEquals(0, cache.size)
        cache.put(pattern)
        assertNull(cache.lookup("sig-1", "com.example", "Main", 1_000 + ScreenPatternCache.DEFAULT_TTL_MILLIS + 1))
    }

    @Test fun signatureStableAndContextSensitive() {
        val a = ScreenSignature.of("com.example", "Main", listOf("b", "a"))
        val b = ScreenSignature.of("com.example", "Main", listOf("a", "b"))
        val c = ScreenSignature.of("com.other", "Main", listOf("a", "b"))
        assertEquals(a, b)
        assertTrue(a != c)
    }

    @Test fun ocrPortHonestlyUnavailable() {
        assertFalse(UnavailableOcr.isAvailable)
        assertTrue(UnavailableOcr.unavailableReason!!.contains("NOT RUN"))
    }
}
