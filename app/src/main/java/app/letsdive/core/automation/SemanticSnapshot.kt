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
) {
    /** Human label for UI/journal. Never contains password text. */
    val label: String
        get() = when {
            password -> "[password field — contents never read]"
            !text.isNullOrBlank() -> text
            !contentDescription.isNullOrBlank() -> contentDescription
            !viewId.isNullOrBlank() -> viewId
            else -> className?.substringAfterLast('.') ?: "node"
        }

    fun sanitised(): NodeSnapshot = copy(
        text = if (password) null else text?.take(MAX_TEXT_CHARS),
        contentDescription = if (password) null else contentDescription?.take(MAX_TEXT_CHARS),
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
) {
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
            if (!bounds.withinScreen(snapshot.screenWidth, snapshot.screenHeight)) {
                return SelectorResult.NotFound(strategy)
            }
            // Represent the coordinate target as a synthetic node so the
            // executor path (bounds validation, journal) stays uniform.
            return SelectorResult.Unique(
                NodeSnapshot(
                    index = -1, depth = 0, text = null, contentDescription = null,
                    className = null, viewId = null, bounds = bounds,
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
            else -> SelectorResult.Ambiguous(matches, strategy)
        }
    }
}
