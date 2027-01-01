package app.letsdive.core.automation

/**
 * v2 confidence target resolver (clean-room mechanism).
 *
 * A label the model/owner asked for ("search", "khojo", "खोजें") is
 * scored against every visible node. The answer is Found only when
 * the best candidate clears a confidence floor AND beats the runner
 * -up by a separation margin; otherwise Ambiguous (ask/escalate,
 * never guess-tap) or NotFound. Covered controls are refused: the
 * tap point is the centre of the *uncovered* part, and a fully
 * covered control is not a target at all.
 */
object TargetAliases {
    /** Canonical concept -> spellings owners/models actually use.
     *  LETSDIVE's own table: English, Hinglish, Devanagari. */
    val groups: Map<String, Set<String>> = mapOf(
        "search" to setOf("search", "khojo", "khoj", "dhundo", "dhoondo",
            "खोजें", "खोज", "ढूंढो", "सर्च"),
        "back" to setOf("back", "peeche", "piche", "वापस", "पीछे"),
        "send" to setOf("send", "bhejo", "bhej", "भेजें", "भेजो"),
        "play" to setOf("play", "chalao", "chala", "चलाओ", "प्ले"),
        "pause" to setOf("pause", "roko", "ruk", "रोकें", "रोको"),
        "next" to setOf("next", "aage", "agla", "आगे", "अगला"),
        "done" to setOf("done", "ho gaya", "theek hai", "thik hai",
            "हो गया", "ठीक है"),
        "cancel" to setOf("cancel", "radd", "band karo", "रद्द", "बंद करो"),
        "settings" to setOf("settings", "setting", "सेटिंग", "सेटिंग्स"),
        "home" to setOf("home", "ghar", "होम", "घर"),
        "call" to setOf("call", "phone karo", "कॉल", "फोन करो"),
        "message" to setOf("message", "msg", "sandesh", "संदेश", "मैसेज"),
        "save" to setOf("save", "bachao", "सहेजें", "सेव"),
        "delete" to setOf("delete", "hatao", "mitao", "हटाओ", "मिटाओ"),
        "allow" to setOf("allow", "permission do", "अनुमति", "अनुमति दें"),
        "skip" to setOf("skip", "chhodo", "छोड़ें", "छोड़ो"),
        "more" to setOf("more", "more options", "aur", "और", "अधिक"),
        "share" to setOf("share", "sajha", "साझा", "शेयर"),
        "download" to setOf("download", "डाउनलोड"),
        "open" to setOf("open", "kholo", "खोलो", "खोलें"),
        "close" to setOf("close", "band", "बंद", "बंद करें"),
        "yes" to setOf("yes", "haan", "ha", "हाँ", "हां"),
        "no" to setOf("no", "nahi", "nahin", "नहीं"),
    )

    private val bySpelling: Map<String, String> =
        groups.entries.flatMap { (canon, spellings) ->
            spellings.map { normalise(it) to canon }
        }.toMap()

    fun normalise(text: String): String =
        text.lowercase().trim()
            .replace(Regex("[^\\p{L}\\p{N} ]"), " ")
            .replace(Regex("\\s+"), " ").trim()

    /** Canonical concept for a spelling, or null. */
    fun canonical(text: String): String? = bySpelling[normalise(text)]

    /** All spellings that mean the same as [text] (including itself). */
    fun equivalents(text: String): Set<String> {
        val canon = canonical(text) ?: return setOf(normalise(text))
        return groups.getValue(canon).map(::normalise).toSet()
    }
}

/** A rectangle that may cover part of a target (dialog, keyboard,
 *  scrim, another window). Own overlay is excluded by the caller. */
data class CoverRect(val bounds: NodeBounds, val what: String = "another window")

object Occlusion {
    /**
     * The largest uncovered sub-rectangle of [bounds] after removing
     * [covers], or null when fully covered. Splits around each cover
     * and keeps the biggest surviving piece — good enough for a tap
     * point and exact about "fully covered".
     */
    fun uncovered(bounds: NodeBounds, covers: List<CoverRect>): NodeBounds? {
        if (!bounds.isUsable) return null
        var pieces = listOf(bounds)
        for (cover in covers) {
            val c = cover.bounds
            if (!c.isUsable) continue
            pieces = pieces.flatMap { piece -> subtract(piece, c) }
            if (pieces.isEmpty()) return null
        }
        return pieces.maxByOrNull { it.width.toLong() * it.height }
    }

    private fun subtract(piece: NodeBounds, cover: NodeBounds): List<NodeBounds> {
        if (!piece.overlaps(cover)) return listOf(piece)
        val out = mutableListOf<NodeBounds>()
        if (cover.left > piece.left) {
            out += NodeBounds(piece.left, piece.top, cover.left, piece.bottom)
        }
        if (cover.right < piece.right) {
            out += NodeBounds(cover.right, piece.top, piece.right, piece.bottom)
        }
        val midLeft = maxOf(piece.left, cover.left)
        val midRight = minOf(piece.right, cover.right)
        if (cover.top > piece.top) {
            out += NodeBounds(midLeft, piece.top, midRight, cover.top)
        }
        if (cover.bottom < piece.bottom) {
            out += NodeBounds(midLeft, cover.bottom, midRight, piece.bottom)
        }
        return out.filter { it.isUsable }
    }

    /** Tap point inside the uncovered part, clamped on-screen.
     *  Null = covered/off-screen: refuse, never tap blind. */
    fun tapPoint(
        bounds: NodeBounds,
        covers: List<CoverRect>,
        screenWidth: Int,
        screenHeight: Int,
    ): Pair<Int, Int>? =
        uncovered(bounds, covers)?.clampedCenter(screenWidth, screenHeight)
}

data class ScoredTarget(
    val node: NodeSnapshot,
    /** The node that actually receives the tap (clickable ancestor
     *  when the label sits on a non-clickable icon child). */
    val tapNode: NodeSnapshot,
    val confidence: Double,
    val why: String,
    val tapPoint: Pair<Int, Int>?,
)

sealed interface ResolveResult {
    data class Found(val target: ScoredTarget) : ResolveResult
    data class Ambiguous(val candidates: List<ScoredTarget>) : ResolveResult
    data class NotFound(val query: String) : ResolveResult
    /** Best match exists but is covered — refuse with the reason. */
    data class Covered(val target: ScoredTarget, val byWhat: String) : ResolveResult
}

object TargetResolver {
    const val MIN_CONFIDENCE = 0.55
    const val SEPARATION_MARGIN = 0.15

    fun resolve(
        snapshot: ScreenSnapshot,
        query: String,
        covers: List<CoverRect> = emptyList(),
        requireActionable: Boolean = true,
    ): ResolveResult {
        val wanted = TargetAliases.equivalents(query)
        val wantedCanon = TargetAliases.canonical(query)
        val scored = snapshot.nodes
            .filter { it.visible && it.enabled && !it.password }
            .mapNotNull { node ->
                val (score, why) = scoreNode(node, query, wanted, wantedCanon)
                    ?: return@mapNotNull null
                val tapNode = when {
                    node.clickable || node.editable -> node
                    else -> snapshot.clickableAncestor(node) ?: node
                }
                if (requireActionable && !tapNode.clickable && !tapNode.editable) {
                    return@mapNotNull null
                }
                ScoredTarget(
                    node = node,
                    tapNode = tapNode,
                    confidence = score,
                    why = why,
                    tapPoint = Occlusion.tapPoint(
                        tapNode.bounds, covers,
                        snapshot.screenWidth, snapshot.screenHeight,
                    ),
                )
            }
            // Same control seen via icon + parent is one candidate.
            .groupBy { it.tapNode.index }
            .values.map { group -> group.maxByOrNull { it.confidence }!! }
            .sortedByDescending { it.confidence }

        val best = scored.firstOrNull()
            ?: return ResolveResult.NotFound(query)
        if (best.confidence < MIN_CONFIDENCE) {
            return ResolveResult.NotFound(query)
        }
        val rivals = scored.drop(1).filter {
            it.confidence >= MIN_CONFIDENCE &&
                best.confidence - it.confidence < SEPARATION_MARGIN
        }
        if (rivals.isNotEmpty()) {
            return ResolveResult.Ambiguous(listOf(best) + rivals)
        }
        if (best.tapPoint == null) {
            val by = covers.firstOrNull { it.bounds.overlaps(best.tapNode.bounds) }
                ?.what ?: "off-screen"
            return ResolveResult.Covered(best, by)
        }
        return ResolveResult.Found(best)
    }

    private fun scoreNode(
        node: NodeSnapshot,
        query: String,
        wanted: Set<String>,
        wantedCanon: String?,
    ): Pair<Double, String>? {
        val labels = listOfNotNull(
            node.contentDescription, node.text, node.hintText,
        ).map { it.trim() }.filter { it.isNotEmpty() }
        var best: Pair<Double, String>? = null
        fun offer(score: Double, why: String) {
            if (best == null || score > best!!.first) best = score to why
        }
        for (label in labels) {
            val norm = TargetAliases.normalise(label)
            when {
                norm == TargetAliases.normalise(query) ->
                    offer(1.0, "exact label")
                norm in wanted -> offer(0.92, "alias label")
                wantedCanon != null &&
                    TargetAliases.canonical(label) == wantedCanon ->
                    offer(0.92, "alias label")
                norm.startsWith(TargetAliases.normalise(query)) &&
                    query.length >= 3 -> offer(0.78, "label starts with query")
                norm.contains(TargetAliases.normalise(query)) &&
                    query.length >= 3 -> offer(0.66, "label contains query")
                wanted.any { it.length >= 3 && norm.contains(it) } ->
                    offer(0.62, "label contains alias")
            }
        }
        // Resource-id tail ("...:id/search_button") is strong evidence.
        val idTail = node.viewId?.substringAfterLast('/')
            ?.replace('_', ' ')?.let(TargetAliases::normalise)
        if (idTail != null) {
            when {
                idTail == TargetAliases.normalise(query) ->
                    offer(0.95, "exact view id")
                wanted.any { idTail.split(' ').contains(it) } ->
                    offer(0.85, "view id word")
            }
        }
        val result = best ?: return null
        // Clickable/editable controls are likelier intended targets
        // than static text with the same words.
        val boost = when {
            node.clickable || node.editable -> 0.04
            node.longClickable -> 0.02
            else -> 0.0
        }
        return (result.first + boost).coerceAtMost(1.0) to result.second
    }
}

/**
 * Identity of a target as seen on an earlier snapshot. Before any
 * touch, the live screen must re-prove this is the same element;
 * otherwise the action is stale and nothing is tapped.
 */
data class SeenTarget(
    val packageName: String?,
    val generation: Long,
    val label: String,
    val viewId: String?,
    val className: String?,
    val bounds: NodeBounds,
) {
    companion object {
        fun of(snapshot: ScreenSnapshot, node: NodeSnapshot): SeenTarget =
            SeenTarget(
                packageName = snapshot.packageName,
                generation = snapshot.generation,
                label = node.label,
                viewId = node.viewId,
                className = node.className,
                bounds = node.bounds,
            )
    }
}

sealed interface LiveCheck {
    data class Live(val node: NodeSnapshot, val moved: Boolean) : LiveCheck
    data class Stale(val reason: String) : LiveCheck
    data class Ambiguous(val matches: List<NodeSnapshot>) : LiveCheck
}

object LiveReidentifier {
    /** How far a control may drift and still be "the same, moved". */
    const val MOVE_TOLERANCE_PX = 8

    fun check(seen: SeenTarget, live: ScreenSnapshot): LiveCheck {
        if (seen.packageName != null && live.packageName != seen.packageName) {
            return LiveCheck.Stale(
                "App changed (${seen.packageName} -> ${live.packageName}); " +
                    "the planned tap is stale.",
            )
        }
        val candidates = live.nodes.filter { node ->
            node.visible && node.enabled && !node.password &&
                sameIdentity(seen, node)
        }
        if (candidates.isEmpty()) {
            return LiveCheck.Stale(
                "\"${seen.label.take(40)}\" is no longer on screen; nothing tapped.",
            )
        }
        val exactPlace = candidates.filter {
            near(it.bounds, seen.bounds, MOVE_TOLERANCE_PX)
        }
        return when {
            exactPlace.size == 1 ->
                LiveCheck.Live(exactPlace.single(), moved = false)
            exactPlace.size > 1 -> LiveCheck.Ambiguous(exactPlace)
            candidates.size == 1 ->
                LiveCheck.Live(candidates.single(), moved = true)
            else -> LiveCheck.Ambiguous(candidates)
        }
    }

    private fun sameIdentity(seen: SeenTarget, node: NodeSnapshot): Boolean {
        if (!seen.viewId.isNullOrBlank() && node.viewId == seen.viewId) {
            return seen.className == null || node.className == seen.className
        }
        val labelMatch = listOfNotNull(
            node.text, node.contentDescription, node.hintText,
        ).any { TargetAliases.normalise(it) == TargetAliases.normalise(seen.label) }
        if (!labelMatch) return false
        return seen.className == null || node.className == seen.className
    }

    private fun near(a: NodeBounds, b: NodeBounds, tol: Int): Boolean =
        kotlin.math.abs(a.centerX - b.centerX) <= tol &&
            kotlin.math.abs(a.centerY - b.centerY) <= tol &&
            kotlin.math.abs(a.width - b.width) <= tol * 2 &&
            kotlin.math.abs(a.height - b.height) <= tol * 2
}
