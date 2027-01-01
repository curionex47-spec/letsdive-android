package app.letsdive.core.automation

/**
 * Tap escalation ladder (owner device failure: YouTube opened, the
 * top-right Search icon never clicked, the same tap retried, then
 * "can't").
 *
 * One tap attempt is one (strategy, point) pair. A failed attempt is
 * never repeated: the next attempt must change strategy AND, for
 * gesture attempts, land on different coordinates. Order:
 *
 *  1. [TapStrategy.SEMANTIC_CLICK] — ACTION_CLICK on the node or its
 *     clickable ancestor/descendant. Bypasses overlays entirely.
 *  2. [TapStrategy.GESTURE_CENTER] — injected gesture at the clamped
 *     centre of the visible bounds. Covers nodes whose ACTION_CLICK
 *     returns true but does nothing, and non-clickable icons.
 *  3. [TapStrategy.GESTURE_OFFSET] — injected gesture at an offset
 *     point inside the bounds (never the centre again). Covers a
 *     centre covered by an overlay pill / ripple / badge, or a
 *     centre that hits a non-touchable child.
 *  4. [TapStrategy.SHIZUKU_INJECT] — optional helper injection at an
 *     offset point, only when the owner turned the helper on and it
 *     is ready. Skipped silently otherwise.
 *  5. Vision grounding (caller-side) — only after the ladder above,
 *     and its point is nudged if it repeats a tried point.
 *
 * Pure Kotlin so the ladder is unit-tested without Android.
 */
enum class TapStrategy {
    /** Executor default: semantic first, gesture centre as fallback. */
    AUTO,

    /** ACTION_CLICK only; no gesture in the same attempt. */
    SEMANTIC_CLICK,

    /** Gesture at the clamped visible centre; no semantic click. */
    GESTURE_CENTER,

    /** Gesture at an offset point inside the bounds. */
    GESTURE_OFFSET,

    /**
     * Optional Shizuku helper injection (v1.7.0). After accessibility
     * gestures, before vision. Only attempted when the owner opted in
     * and the helper is ready; never on security/password screens.
     */
    SHIZUKU_INJECT,
}

object TapLadder {

    /** Ladder rungs in order, excluding [TapStrategy.AUTO]. */
    val RUNGS: List<TapStrategy> = listOf(
        TapStrategy.SEMANTIC_CLICK,
        TapStrategy.GESTURE_CENTER,
        TapStrategy.GESTURE_OFFSET,
        TapStrategy.SHIZUKU_INJECT,
    )

    /**
     * Next untried rung after [tried], or null when exhausted. The
     * helper rung is only offered when [helperReady]; without it the
     * ladder is exactly the pre-v1.7.0 ladder.
     */
    fun next(
        tried: Collection<TapStrategy>,
        helperReady: Boolean = false,
    ): TapStrategy? = RUNGS.firstOrNull {
        it !in tried &&
            (helperReady || it != TapStrategy.SHIZUKU_INJECT)
    }

    /**
     * Stable identity of one tap target across re-observations:
     * package + label + coarse centre bucket. Bounds shift by a few
     * pixels between snapshots; the bucket (48px) absorbs that
     * without merging neighbouring top-bar icons (~140px apart).
     */
    fun targetKey(
        packageName: String?,
        label: String?,
        centerX: Int,
        centerY: Int,
    ): String =
        "${packageName.orEmpty()}|${label.orEmpty().lowercase().trim()}|" +
            "${centerX / 48},${centerY / 48}"

    fun targetKey(snapshot: ScreenSnapshot, node: NodeSnapshot): String {
        val center = node.bounds.clampedCenter(
            snapshot.screenWidth, snapshot.screenHeight,
        ) ?: (node.bounds.centerX to node.bounds.centerY)
        // Cluster label: an unlabelled clickable parent and its
        // labelled icon child are the same target, so they must
        // share a key — otherwise the model could repeat a tap the
        // fast path already exhausted by picking the other node.
        val label = node.contentDescription?.takeIf { it.isNotBlank() }
            ?: node.text?.takeIf { it.isNotBlank() }
            ?: node.hintText?.takeIf { it.isNotBlank() }
            ?: snapshot.nodes
                .filter {
                    it.bounds.contains(center.first, center.second) &&
                        (!it.contentDescription.isNullOrBlank() ||
                            !it.text.isNullOrBlank())
                }
                .minByOrNull { it.bounds.width.toLong() * it.bounds.height }
                ?.let { it.contentDescription ?: it.text }
            ?: ""
        return targetKey(
            snapshot.packageName, label, center.first, center.second,
        )
    }

    /** Gesture point for [strategy] inside [bounds], clamped visible. */
    fun pointFor(
        strategy: TapStrategy,
        bounds: NodeBounds,
        screenWidth: Int,
        screenHeight: Int,
        triedPoints: Collection<Pair<Int, Int>> = emptyList(),
    ): Pair<Int, Int>? {
        val visible = bounds.visibleIntersection(screenWidth, screenHeight)
            ?: return null
        val center = visible.clampedCenter(screenWidth, screenHeight)
            ?: return null
        if (strategy != TapStrategy.GESTURE_OFFSET &&
            strategy != TapStrategy.SHIZUKU_INJECT
        ) return center
        // Offset candidates inside the visible bounds, strongest
        // first: upper-left quadrant, lower-right, upper-right,
        // lower-left. Each must differ from the centre and from
        // every point already tried.
        val fractions = listOf(
            0.32 to 0.38, 0.68 to 0.62, 0.68 to 0.38, 0.32 to 0.62,
            0.5 to 0.3, 0.5 to 0.7,
        )
        for ((fx, fy) in fractions) {
            val x = (visible.left + visible.width * fx).toInt()
                .coerceIn(2, (screenWidth - 2).coerceAtLeast(2))
            val y = (visible.top + visible.height * fy).toInt()
                .coerceIn(2, (screenHeight - 2).coerceAtLeast(2))
            val point = x to y
            if (point != center && point !in triedPoints &&
                visible.contains(x, y)
            ) {
                return point
            }
        }
        // Tiny bounds: any in-bounds point that is not the centre.
        for (dy in listOf(-2, 2, -4, 4)) {
            for (dx in listOf(-2, 2, -4, 4)) {
                val point = (center.first + dx) to (center.second + dy)
                if (point !in triedPoints &&
                    visible.contains(point.first, point.second)
                ) {
                    return point
                }
            }
        }
        return null
    }

    /**
     * Nudge a vision/model point that repeats (or nearly repeats) a
     * point already tried, so the next attempt never lands on the
     * same coordinates. Returns the point unchanged when it is new;
     * null when no distinct nearby point fits on screen.
     */
    fun avoidRepeat(
        point: Pair<Int, Int>,
        screenWidth: Int,
        screenHeight: Int,
        triedPoints: Collection<Pair<Int, Int>>,
        nearPx: Int = 16,
    ): Pair<Int, Int>? {
        fun isRepeat(p: Pair<Int, Int>): Boolean = triedPoints.any {
            kotlin.math.abs(it.first - p.first) <= nearPx &&
                kotlin.math.abs(it.second - p.second) <= nearPx
        }
        if (!isRepeat(point)) {
            return point.first.coerceIn(2, (screenWidth - 2).coerceAtLeast(2)) to
                point.second.coerceIn(2, (screenHeight - 2).coerceAtLeast(2))
        }
        val shifts = listOf(
            32 to 0, -32 to 0, 0 to 32, 0 to -32,
            32 to 24, -32 to 24, 32 to -24, -32 to -24,
            56 to 0, -56 to 0,
        )
        for ((dx, dy) in shifts) {
            val candidate = (point.first + dx)
                .coerceIn(2, (screenWidth - 2).coerceAtLeast(2)) to
                (point.second + dy)
                    .coerceIn(2, (screenHeight - 2).coerceAtLeast(2))
            if (!isRepeat(candidate)) return candidate
        }
        return null
    }
}
