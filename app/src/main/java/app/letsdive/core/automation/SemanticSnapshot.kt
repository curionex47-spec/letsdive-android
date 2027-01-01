package app.letsdive.core.automation

/**
 * Semantic screen model (spec §4.4, §4.6). Pure Kotlin: the Android
 * Accessibility layer converts AccessibilityNodeInfo trees into these
 * values, and every policy decision (selector matching, redaction,
 * capability, postcondition checks) is made and unit-tested here without
 * Android classes.
 *
 * Privacy invariant: a password node's text never enters this model.
 * [NodeSnapshot.sanitised] is applied at capture time, before the snapshot
 * is shown, journalled or handed to any planner.
 */

data class NodeBounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val centerX: Int get() = left + width / 2
    val centerY: Int get() = top + height / 2
    val isUsable: Boolean get() = width > 0 && height > 0

    fun withinScreen(screenWidth: Int, screenHeight: Int): Boolean =
        isUsable && centerX in 0..screenWidth && centerY in 0..screenHeight

    /**
     * The part of these bounds actually on the visible display.
     * Top-bar controls routinely report bounds that start under the
     * status bar or run past the right edge (rounded corners,
     * gesture insets); the raw centre can then sit off-screen even
     * though most of the control is visible and tappable. Null when
     * nothing of the control is on screen at all.
     */
    fun visibleIntersection(screenWidth: Int, screenHeight: Int): NodeBounds? {
        if (!isUsable || screenWidth <= 0 || screenHeight <= 0) return null
        val l = left.coerceIn(0, screenWidth)
        val t = top.coerceIn(0, screenHeight)
        val r = right.coerceIn(0, screenWidth)
        val b = bottom.coerceIn(0, screenHeight)
        if (r - l <= 0 || b - t <= 0) return null
        return NodeBounds(l, t, r, b)
    }

    /**
     * Centre of the *visible* part, clamped inside the display with
     * a small margin so the tap never lands on the very edge
     * (gesture bar / rounded corner). Null when fully off-screen —
     * the caller must not invent a point for an invisible control.
     */
    fun clampedCenter(
        screenWidth: Int,
        screenHeight: Int,
        marginPx: Int = 2,
    ): Pair<Int, Int>? {
        val visible = visibleIntersection(screenWidth, screenHeight)
            ?: return null
        val marginX = marginPx.coerceIn(0, (screenWidth - 1).coerceAtLeast(0))
        val marginY = marginPx.coerceIn(0, (screenHeight - 1).coerceAtLeast(0))
        return visible.centerX.coerceIn(marginX, screenWidth - marginX) to
            visible.centerY.coerceIn(marginY, screenHeight - marginY)
    }

    fun contains(x: Int, y: Int): Boolean =
        isUsable && x in left..right && y in top..bottom

    /** True when the two bounds share any area. */
    fun overlaps(other: NodeBounds): Boolean =
        isUsable && other.isUsable &&
            left < other.right && other.left < right &&
            top < other.bottom && other.top < bottom
}

data class NodeSnapshot(
    /** Stable index within one snapshot; not an identity across snapshots. */
    val index: Int,
    val depth: Int,
    /** Redacted to null for password fields; truncated for display safety. */
    val text: String?,
    val contentDescription: String?,
    val className: String?,
    /** Resource id name (flagReportViewIds), e.g. "app.letsdive:id/foo". */
    val viewId: String?,
    val bounds: NodeBounds,
    val clickable: Boolean,
    val longClickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val enabled: Boolean,
    val focused: Boolean,
    val password: Boolean,
    val visible: Boolean,
    /**
     * Index of the parent node in the same snapshot, -1 for a root
     * or when the capture path did not record it. Icon-only controls
     * (YouTube's top-right Search) are often a non-clickable icon
     * carrying the contentDescription inside a clickable, unlabelled
     * parent; without the parent link neither half alone is a
     * usable tap target.
     */
    val parentIndex: Int = -1,
    /** EditText hint ("Search YouTube"); null for non-fields. */
    val hintText: String? = null,
) {
    /** Human label for UI/journal. Never contains password text. */
    val label: String
        get() = when {
            password -> "[password field — contents never read]"
            !text.isNullOrBlank() -> text
            !contentDescription.isNullOrBlank() -> contentDescription
            !hintText.isNullOrBlank() -> hintText
            !viewId.isNullOrBlank() -> viewId
            else -> className?.substringAfterLast('.') ?: "node"
        }

    fun sanitised(): NodeSnapshot = copy(
        text = if (password) null else text?.take(MAX_TEXT_CHARS),
        contentDescription = if (password) null else contentDescription?.take(MAX_TEXT_CHARS),
        hintText = if (password) null else hintText?.take(MAX_TEXT_CHARS),
    )

    companion object { const val MAX_TEXT_CHARS = 200 }
}

/** How much of the foreground app LETSDIVE can actually see (§4.1). */
enum class ScreenCapability {
    /** Semantic tree with labelled/interactive nodes is available. */
    SUPPORTED,

    /** A tree exists but carries almost no semantics; vision would be needed. */
    PARTIAL,

    /** No readable tree (protected/secure/inaccessible window). Never fake it. */
    UNSUPPORTED,
}

data class ScreenSnapshot(
    val packageName: String?,
    val windowTitle: String?,
    val nodes: List<NodeSnapshot>,
    val capturedAtMillis: Long,
    val screenWidth: Int,
    val screenHeight: Int,
    val keyboardVisible: Boolean,
    /** True when the tree was cut at the node/depth cap. */
    val truncated: Boolean = false,
    /**
     * v2 identity counters (see SnapshotTracker): [generation] bumps
     * when the meaningful screen changes, [revision] on content
     * refresh inside the same screen. 0 = unstamped (tests/legacy).
     */
    val generation: Long = 0,
    val revision: Long = 0,
) {
    val stamp: SnapshotStamp get() = SnapshotStamp(generation, revision)
    fun ageMillis(nowMillis: Long): Long = nowMillis - capturedAtMillis

    fun isFresh(nowMillis: Long, maxAgeMillis: Long = FRESH_MILLIS): Boolean =
        ageMillis(nowMillis) in 0..maxAgeMillis

    val capability: ScreenCapability
        get() = when {
            packageName.isNullOrBlank() || nodes.isEmpty() -> ScreenCapability.UNSUPPORTED
            nodes.any {
                it.visible && (it.clickable || it.editable || it.scrollable) &&
                    (!it.text.isNullOrBlank() || !it.contentDescription.isNullOrBlank() ||
                        !it.viewId.isNullOrBlank())
            } -> ScreenCapability.SUPPORTED
            nodes.size <= 2 -> ScreenCapability.UNSUPPORTED
            else -> ScreenCapability.PARTIAL
        }

    /**
     * Nearest clickable ancestor of [node] in this snapshot, or null.
     * This is the real tap target for an icon-only labelled child
     * (contentDescription on the icon, click handler on its parent).
     */
    fun clickableAncestor(node: NodeSnapshot): NodeSnapshot? {
        val byIndex = nodes.associateBy { it.index }
        var current = byIndex[node.parentIndex]
        var hops = 0
        while (current != null && hops < 8) {
            if (current.clickable && current.visible && current.enabled &&
                !current.password
            ) {
                return current
            }
            current = byIndex[current.parentIndex]
            hops++
        }
        return null
    }

    fun containsText(needle: String): Boolean = nodes.any {
        it.text?.contains(needle, ignoreCase = true) == true ||
            it.contentDescription?.contains(needle, ignoreCase = true) == true
    }

    companion object { const val FRESH_MILLIS = 2_000L }
}

/**
 * Target selector, resolved in strict preference order (§4.6):
 * stable view id, then content description, then text (+ optional class),
 * then — only as a last resort and only on a fresh observation — raw
 * coordinates. Exactly one strategy is used per resolution; a weaker
 * strategy never silently substitutes for a stronger one that matched
 * ambiguously.
 *
 * When [coordinates] accompanies a semantic strategy it is the bounds
 * hint of the exact node the caller picked. It may only break a tie
 * between matches that overlap that hint (the classic icon case: a
 * clickable parent and its icon child both carry
 * contentDescription "Search", at the same place — one control, two
 * nodes). Distinct controls elsewhere stay Ambiguous and refused.
 */
data class Selector(
    val viewId: String? = null,
    val contentDescription: String? = null,
    val text: String? = null,
    val className: String? = null,
    val coordinates: NodeBounds? = null,
    /** When true, only enabled+visible nodes may match. */
    val requireActionable: Boolean = true,
) {
    val strategy: Strategy
        get() = when {
            !viewId.isNullOrBlank() -> Strategy.VIEW_ID
            !contentDescription.isNullOrBlank() -> Strategy.CONTENT_DESCRIPTION
            !text.isNullOrBlank() -> Strategy.TEXT
            coordinates != null -> Strategy.COORDINATES
            else -> Strategy.NONE
        }

    /** Redacted summary safe for the journal. */
    val summary: String
        get() = when (strategy) {
            Strategy.VIEW_ID -> "viewId=$viewId"
            Strategy.CONTENT_DESCRIPTION -> "description=\"${contentDescription?.take(60)}\""
            Strategy.TEXT -> "text=\"${text?.take(60)}\"" +
                (className?.let { " class=${it.substringAfterLast('.')}" } ?: "")
            Strategy.COORDINATES -> "coordinates=${coordinates?.centerX},${coordinates?.centerY}"
            Strategy.NONE -> "no selector"
        }

    enum class Strategy { VIEW_ID, CONTENT_DESCRIPTION, TEXT, COORDINATES, NONE }
}

sealed interface SelectorResult {
    data class Unique(val node: NodeSnapshot, val strategy: Selector.Strategy) : SelectorResult
    data class Ambiguous(val matches: List<NodeSnapshot>, val strategy: Selector.Strategy) : SelectorResult
    data class NotFound(val strategy: Selector.Strategy) : SelectorResult
    data object Invalid : SelectorResult
}

object SelectorMatcher {

    /**
     * Resolve [selector] against [snapshot]. Ambiguity is a refusal, not a
     * coin flip (§4.6): callers must not act on [SelectorResult.Ambiguous].
     * Coordinate selectors additionally require a fresh snapshot and
     * on-screen bounds.
     */
    fun resolve(
        snapshot: ScreenSnapshot,
        selector: Selector,
        nowMillis: Long,
    ): SelectorResult {
        val strategy = selector.strategy
        if (strategy == Selector.Strategy.NONE) return SelectorResult.Invalid

        if (strategy == Selector.Strategy.COORDINATES) {
            val bounds = selector.coordinates ?: return SelectorResult.Invalid
            if (!snapshot.isFresh(nowMillis)) return SelectorResult.NotFound(strategy)
            // Partly off-screen bounds (top bar under the status bar,
            // icon past the right edge) clamp to their visible part;
            // fully off-screen bounds are refused, never guessed.
            val visible = bounds.visibleIntersection(
                snapshot.screenWidth, snapshot.screenHeight,
            ) ?: return SelectorResult.NotFound(strategy)
            // Represent the coordinate target as a synthetic node so the
            // executor path (bounds validation, journal) stays uniform.
            return SelectorResult.Unique(
                NodeSnapshot(
                    index = -1, depth = 0, text = null, contentDescription = null,
                    className = null, viewId = null, bounds = visible,
                    clickable = true, longClickable = false, editable = false,
                    scrollable = false, enabled = true, focused = false,
                    password = false, visible = true,
                ),
                strategy,
            )
        }

        val matches = snapshot.nodes.filter { node ->
            if (selector.requireActionable && !(node.visible && node.enabled)) {
                return@filter false
            }
            when (strategy) {
                Selector.Strategy.VIEW_ID ->
                    node.viewId == selector.viewId ||
                        node.viewId?.substringAfterLast('/') == selector.viewId
                Selector.Strategy.CONTENT_DESCRIPTION ->
                    node.contentDescription.equals(selector.contentDescription, ignoreCase = true)
                Selector.Strategy.TEXT ->
                    (node.text.equals(selector.text, ignoreCase = true) ||
                        node.contentDescription.equals(selector.text, ignoreCase = true)) &&
                        (selector.className == null ||
                            node.className == selector.className ||
                            node.className?.substringAfterLast('.') == selector.className)
                else -> false
            }
        }
        return when (matches.size) {
            0 -> SelectorResult.NotFound(strategy)
            1 -> SelectorResult.Unique(matches.single(), strategy)
            else -> disambiguateByBoundsHint(snapshot, selector, matches)
                ?.let { SelectorResult.Unique(it, strategy) }
                ?: SelectorResult.Ambiguous(matches, strategy)
        }
    }

    /**
     * Break a same-label tie only when the caller's bounds hint
     * identifies one control cluster: matches overlapping the hint
     * (parent + icon child of the same button). Among those, the
     * clickable/editable one is the real target; if several are
     * actionable, the smallest (most specific) wins. Matches that
     * do not overlap the hint are different controls — if the hint
     * overlaps none, or overlaps two separate clusters, the result
     * stays Ambiguous.
     */
    private fun disambiguateByBoundsHint(
        snapshot: ScreenSnapshot,
        selector: Selector,
        matches: List<NodeSnapshot>,
    ): NodeSnapshot? {
        val hint = selector.coordinates ?: return null
        val hintCenter = hint.clampedCenter(
            snapshot.screenWidth, snapshot.screenHeight,
        ) ?: return null
        val overlapping = matches.filter { node ->
            node.bounds.contains(hintCenter.first, hintCenter.second) ||
                node.bounds.overlaps(hint)
        }
        if (overlapping.isEmpty()) return null
        // All overlapping matches must belong to one cluster around
        // the hint centre; a second cluster elsewhere is a genuinely
        // different control with the same label.
        val cluster = overlapping.filter {
            it.bounds.contains(hintCenter.first, hintCenter.second)
        }
        if (cluster.isEmpty()) return null
        val actionable = cluster.filter {
            it.clickable || it.longClickable || it.editable
        }
        val pool = actionable.ifEmpty { cluster }
        return pool.minWithOrNull(
            compareBy<NodeSnapshot> {
                it.bounds.width.toLong() * it.bounds.height
            }.thenBy { it.index },
        )
    }
}
