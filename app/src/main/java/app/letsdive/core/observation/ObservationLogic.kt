package app.letsdive.core.observation

import app.letsdive.core.automation.ScreenCapability
import app.letsdive.core.automation.ScreenSnapshot
import app.letsdive.core.automation.SelectorResult

/**
 * Phase 4 observation policy (spec §4.4, §5, §14). Pure Kotlin: every
 * decision about *whether* to look, *how often* to sample and *what may be
 * kept* is made and unit-tested here; Android classes only execute it.
 *
 * Invariants: idle sampling is zero; vision is a fallback, never the
 * default; a frame is never saved when a password field is present.
 */

/** How uncertain the engine currently is about the screen. */
enum class ObservationUncertainty { SETTLED, CHANGING, UNCERTAIN, BLOCKED }

/**
 * Adaptive sampling controller (§5.3/§5.4). Returns a target frame rate;
 * 0 means "do not sample" — the idle default. Rates are capped well below
 * display refresh: this is screen *observation*, not video.
 */
class AdaptiveSamplingController(
    private val maxFps: Int = MAX_FPS,
) {
    var enabled: Boolean = false
        private set
    var uncertainty: ObservationUncertainty = ObservationUncertainty.SETTLED
        private set
    /** True when accessibility semantics alone resolved the target. */
    var semanticSufficient: Boolean = true
        private set

    fun setEnabled(value: Boolean) { enabled = value }
    fun setUncertainty(value: ObservationUncertainty) { uncertainty = value }
    fun setSemanticSufficient(value: Boolean) { semanticSufficient = value }

    val targetFps: Int
        get() {
            if (!enabled) return 0
            val base = when (uncertainty) {
                ObservationUncertainty.SETTLED -> 0
                ObservationUncertainty.CHANGING -> 2
                ObservationUncertainty.UNCERTAIN -> 8
                ObservationUncertainty.BLOCKED -> 0
            }
            // Accessibility-first: sufficient semantics halve the rate;
            // a settled semantic screen needs no frames at all.
            val adjusted = if (semanticSufficient) base / 2 else base
            return adjusted.coerceIn(0, maxFps)
        }

    /** Minimum gap between accepted frames; Long.MAX_VALUE when idle. */
    val minIntervalMillis: Long
        get() = if (targetFps == 0) Long.MAX_VALUE else 1000L / targetFps

    fun shouldAcceptFrame(nowMillis: Long, lastAcceptedMillis: Long?): Boolean {
        if (targetFps == 0) return false
        if (lastAcceptedMillis == null) return true
        return nowMillis - lastAcceptedMillis >= minIntervalMillis
    }

    companion object { const val MAX_FPS = 10 }
}

/** Bounded FIFO that drops the oldest item instead of growing (§14.1). */
class BoundedFrameQueue<T>(private val capacity: Int = 2) {
    init { require(capacity >= 1) }
    private val items = ArrayDeque<T>()
    var droppedCount: Long = 0
        private set
    val size: Int get() = items.size

    /** Returns the evicted item, if any, so callers can recycle it. */
    fun offer(item: T): T? {
        var evicted: T? = null
        while (items.size >= capacity) {
            evicted = items.removeFirst()
            droppedCount++
        }
        items.addLast(item)
        return evicted
    }

    fun poll(): T? = if (items.isEmpty()) null else items.removeFirst()
    fun clear(): List<T> = items.toList().also { items.clear() }
}

/** Downscale dimensions for analysis frames; never upscales. */
object FrameScaler {
    const val MAX_DIMENSION = 720
    fun scaledSize(width: Int, height: Int, maxDimension: Int = MAX_DIMENSION): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 0 to 0
        val longest = maxOf(width, height)
        if (longest <= maxDimension) return width to height
        val factor = maxDimension.toDouble() / longest
        return maxOf(1, (width * factor).toInt()) to maxOf(1, (height * factor).toInt())
    }
}

enum class ObservationRoute { SEMANTIC, VISION_FALLBACK, BLOCKED }

data class ObservationDecision(val route: ObservationRoute, val reason: String)

/**
 * Accessibility-first / vision-fallback decision (§4.4). Vision is used
 * only when semantics are partial/unsupported or the target is ambiguous
 * or missing; a resolved semantic target never triggers a screenshot.
 */
object VisionFallbackPolicy {
    fun decide(snapshot: ScreenSnapshot?, selectorResult: SelectorResult?): ObservationDecision {
        if (snapshot == null) {
            return ObservationDecision(ObservationRoute.BLOCKED,
                "No semantic snapshot (Accessibility unavailable); capture alone cannot identify controls safely.")
        }
        return when (snapshot.capability) {
            ScreenCapability.SUPPORTED -> when (selectorResult) {
                is SelectorResult.Unique -> ObservationDecision(ObservationRoute.SEMANTIC,
                    "Semantic tree resolved the target; no screenshot needed.")
                is SelectorResult.Ambiguous -> ObservationDecision(ObservationRoute.VISION_FALLBACK,
                    "Multiple semantic matches; one frame may disambiguate visually.")
                is SelectorResult.NotFound -> ObservationDecision(ObservationRoute.VISION_FALLBACK,
                    "Target absent from semantic tree; one frame may reveal custom-rendered UI.")
                else -> ObservationDecision(ObservationRoute.SEMANTIC,
                    "Semantic tree is supported; observe semantically first.")
            }
            ScreenCapability.PARTIAL -> ObservationDecision(ObservationRoute.VISION_FALLBACK,
                "Semantic tree carries too little meaning; vision fallback justified.")
            ScreenCapability.UNSUPPORTED -> ObservationDecision(ObservationRoute.VISION_FALLBACK,
                "No readable semantic tree (protected/custom window); vision fallback, honestly labelled.")
        }
    }
}

/** Refuse to persist a frame when a password field is on screen. */
object FrameSaveGuard {
    fun canSave(snapshot: ScreenSnapshot?): Pair<Boolean, String> = when {
        snapshot == null -> false to "No semantic snapshot to check for password fields; refusing to save."
        snapshot.nodes.any { it.password } ->
            false to "A password field is present on this screen; frame saving is refused."
        else -> true to "No password field detected in the semantic snapshot."
    }
}

/** Capture-session lifecycle (§16 Phase 4). Consent is per session. */
enum class CaptureSessionState {
    IDLE, AWAITING_CONSENT, ACTIVE, STOPPED_BY_USER, CONSENT_DENIED, EXPIRED, FAILED
}

class CaptureSessionMachine {
    var state: CaptureSessionState = CaptureSessionState.IDLE
        private set
    var lastReason: String = "Not started."
        private set

    private fun move(to: CaptureSessionState, reason: String, from: Set<CaptureSessionState>): Boolean {
        if (state !in from) return false
        state = to; lastReason = reason; return true
    }

    fun requestConsent(): Boolean = move(
        CaptureSessionState.AWAITING_CONSENT, "Waiting for Android screen-capture consent.",
        setOf(CaptureSessionState.IDLE, CaptureSessionState.STOPPED_BY_USER,
            CaptureSessionState.CONSENT_DENIED, CaptureSessionState.EXPIRED, CaptureSessionState.FAILED),
    )

    fun consentGranted(): Boolean = move(
        CaptureSessionState.ACTIVE, "Consent granted for this session only.",
        setOf(CaptureSessionState.AWAITING_CONSENT),
    )

    fun consentDenied(): Boolean = move(
        CaptureSessionState.CONSENT_DENIED, "Owner declined Android consent; nothing captured.",
        setOf(CaptureSessionState.AWAITING_CONSENT),
    )

    fun stopByUser(): Boolean = move(
        CaptureSessionState.STOPPED_BY_USER, "Stopped by owner.",
        setOf(CaptureSessionState.ACTIVE, CaptureSessionState.AWAITING_CONSENT),
    )

    /** System stopped the projection (revoked/expired/single-app ended). */
    fun systemStopped(): Boolean = move(
        CaptureSessionState.EXPIRED, "Android ended the capture session; new consent is required.",
        setOf(CaptureSessionState.ACTIVE),
    )

    fun failed(reason: String): Boolean = move(
        CaptureSessionState.FAILED, reason,
        setOf(CaptureSessionState.AWAITING_CONSENT, CaptureSessionState.ACTIVE),
    )

    val isActive: Boolean get() = state == CaptureSessionState.ACTIVE
}
