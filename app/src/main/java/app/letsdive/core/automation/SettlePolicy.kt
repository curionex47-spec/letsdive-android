package app.letsdive.core.automation

/**
 * v2 settle policy + speculative settle (clean-room mechanisms).
 *
 * After an action the UI needs a moment. Waiting a fixed long time
 * is slow; acting immediately taps a half-built screen. A settle
 * policy waits for the first change, then for a quiet gap with a
 * stable (digit-insensitive) fingerprint, capped per action kind.
 * Animated surfaces (video/map) stop burning the cap once their
 * change streak is recognised.
 *
 * Speculative settle overlaps the wait with model thinking: quick
 * settle ends early, the model starts, and the screen keeps being
 * watched during the remaining window. A real change cancels the
 * in-flight model call and resends with the new screen (bounded
 * restarts); a final identity check still gates the tap itself.
 */
enum class SettleKind { ACTION, APP_OPEN, LINK, TYPING, SCROLL }

data class SettlePolicy(
    /** Wait at most this long for the first visible change. */
    val firstEventMillis: Long,
    /** Quiet gap with no relevant change = settled. */
    val quietMillis: Long,
    /** Hard cap; settle gives up and reports honestly. */
    val capMillis: Long,
    /** Fingerprint must stay equal across this gap. */
    val stableGapMillis: Long,
    /** Cap once an animated source is recognised. */
    val animatedCapMillis: Long,
) {
    /** Faster speed setting shrinks caps, never the quiet/stable
     *  gaps — those are what make the result trustworthy. */
    fun scaled(speedFactor: Double): SettlePolicy {
        val f = speedFactor.coerceIn(0.5, 2.0)
        return copy(
            firstEventMillis = (firstEventMillis * f).toLong()
                .coerceAtLeast(quietMillis),
            capMillis = (capMillis * f).toLong().coerceAtLeast(quietMillis),
            animatedCapMillis = (animatedCapMillis * f).toLong()
                .coerceAtLeast(quietMillis),
        )
    }

    companion object {
        fun forKind(kind: SettleKind): SettlePolicy = when (kind) {
            SettleKind.ACTION -> SettlePolicy(600, 150, 1_500, 120, 700)
            SettleKind.APP_OPEN -> SettlePolicy(1_500, 300, 3_000, 200, 1_500)
            SettleKind.LINK -> SettlePolicy(800, 300, 3_000, 200, 1_200)
            SettleKind.TYPING -> SettlePolicy(300, 120, 900, 100, 500)
            SettleKind.SCROLL -> SettlePolicy(400, 150, 1_200, 120, 700)
        }

        /** Quick variant for speculative settle: enough to start
         *  thinking, not enough to act on. */
        fun quick(kind: SettleKind): SettlePolicy {
            val full = forKind(kind)
            return full.copy(
                capMillis = (full.capMillis / 2).coerceAtLeast(full.quietMillis),
                animatedCapMillis = full.quietMillis,
            )
        }
    }
}

enum class SettleOutcome { SETTLED, NO_CHANGE, ANIMATED, GAVE_UP, TRUNCATED_READ }

data class SettleSample(
    val atMillis: Long,
    val fingerprint: String,
    val truncated: Boolean = false,
    val busy: Boolean = false,
)

/**
 * Pure settle decider: feed timestamped samples, get told whether
 * to keep waiting. The Android layer owns polling/events; every
 * timing rule is tested here.
 */
class SettleDecider(
    private val policy: SettlePolicy,
    private val startedAtMillis: Long,
    private val baselineFingerprint: String?,
) {
    private var lastChangeAt: Long? = null
    private var lastFingerprint: String? = baselineFingerprint
    private var changeStreakStart: Long? = null
    private var lastSampleAt: Long = startedAtMillis
    private var sawBusy = false

    /** Null = keep waiting; non-null = settle finished. */
    fun onSample(sample: SettleSample): SettleOutcome? {
        lastSampleAt = sample.atMillis
        if (sample.truncated) return SettleOutcome.TRUNCATED_READ
        if (sample.busy) sawBusy = true
        val elapsed = sample.atMillis - startedAtMillis
        val changed = sample.fingerprint != lastFingerprint
        if (changed) {
            if (changeStreakStart == null) changeStreakStart = sample.atMillis
            lastChangeAt = sample.atMillis
            lastFingerprint = sample.fingerprint
        }
        val streak = changeStreakStart?.let { sample.atMillis - it } ?: 0
        val animated = streak >= ANIMATED_STREAK_MILLIS &&
            (lastChangeAt?.let { sample.atMillis - it } ?: Long.MAX_VALUE) <=
            ANIMATED_GAP_MILLIS
        if (animated && elapsed >= policy.animatedCapMillis) {
            return SettleOutcome.ANIMATED
        }
        val quietFor = lastChangeAt?.let { sample.atMillis - it }
        if (!sawBusy && quietFor != null &&
            quietFor >= maxOf(policy.quietMillis, policy.stableGapMillis)
        ) {
            return SettleOutcome.SETTLED
        }
        if (lastChangeAt == null && elapsed >= policy.firstEventMillis && !sawBusy) {
            return SettleOutcome.NO_CHANGE
        }
        if (elapsed >= policy.capMillis) {
            return if (sawBusy) SettleOutcome.GAVE_UP else SettleOutcome.SETTLED
        }
        return null
    }

    companion object {
        const val ANIMATED_STREAK_MILLIS = 800L
        const val ANIMATED_GAP_MILLIS = 250L
    }
}

object ScreenBusy {
    private val loadingWords = listOf(
        "loading", "please wait", "just a moment", "लोड हो रहा",
        "कृपया प्रतीक्षा", "rukiye", "wait karo",
    )

    /** Indeterminate progress or a short loading label = busy.
     *  A determinate bar (download/playback) is not loading. */
    fun isBusy(snapshot: ScreenSnapshot): Boolean {
        if (snapshot.nodes.any { node ->
                node.visible &&
                    node.className?.contains("ProgressBar") == true &&
                    node.label.isBlank()
            }
        ) {
            return true
        }
        return snapshot.nodes.any { node ->
            val label = (node.text ?: node.contentDescription ?: "")
                .trim().lowercase()
            label.length in 1..40 && loadingWords.any { label.contains(it) }
        }
    }

    /** Blank app window during a transition: nothing labelled. */
    fun isBlank(snapshot: ScreenSnapshot): Boolean =
        snapshot.nodes.none {
            it.visible && (!it.text.isNullOrBlank() ||
                !it.contentDescription.isNullOrBlank())
        }
}

/** Speculative-settle state machine (pure; provider cancellation
 *  and polling live in the caller). */
sealed interface SpeculativeState {
    /** Quick settle running; model not started yet. */
    data object QuickSettling : SpeculativeState
    /** Model thinking on the quick screen; still watching. */
    data class Thinking(val restarts: Int) : SpeculativeState
    /** Screen changed under the model: cancel + resend. */
    data class Restart(val restarts: Int, val reason: String) : SpeculativeState
    /** Full window passed quietly: model result may proceed to
     *  the final live re-identification gate. */
    data class Confirmed(val restarts: Int) : SpeculativeState
    /** Too many restarts: stop speculating, settle fully first. */
    data object FallBackToFullSettle : SpeculativeState
}

class SpeculativeSettle(
    private val maxRestarts: Int = MAX_RESTARTS,
) {
    var state: SpeculativeState = SpeculativeState.QuickSettling
        private set
    private var thinkingFingerprint: String? = null
    private var restarts = 0

    fun onQuickSettled(fingerprint: String): SpeculativeState {
        thinkingFingerprint = fingerprint
        state = SpeculativeState.Thinking(restarts)
        return state
    }

    /** A watched sample during thinking. Digit-only changes share
     *  the fingerprint, so clocks never restart the model. */
    fun onWatchedSample(fingerprint: String): SpeculativeState {
        if (state !is SpeculativeState.Thinking) return state
        if (fingerprint == thinkingFingerprint) return state
        restarts++
        state = if (restarts > maxRestarts) {
            SpeculativeState.FallBackToFullSettle
        } else {
            SpeculativeState.Restart(restarts, "Screen changed while thinking.")
        }
        return state
    }

    fun onFullWindowQuiet(): SpeculativeState {
        if (state is SpeculativeState.Thinking) {
            state = SpeculativeState.Confirmed(restarts)
        }
        return state
    }

    /** After a Restart the caller re-runs quick settle, then this. */
    fun resumeAfterRestart(fingerprint: String): SpeculativeState =
        onQuickSettled(fingerprint)

    companion object { const val MAX_RESTARTS = 2 }
}
