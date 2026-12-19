package app.letsdive.core.agent

import app.letsdive.core.automation.NodeSnapshot
import app.letsdive.core.automation.ScreenSnapshot

/**
 * Phase 11 deterministic fast paths + element finding. The owner's
 * YouTube test failed because every step waited on the model and taps
 * landed on unlabelled elements. Common shapes — "open X", "search Q
 * on/in X", "open X and search Q", "play Q on YouTube" — now run as a
 * verified local plan: open app -> find the labelled Search control ->
 * type the exact query -> submit -> verify results. Anything the plan
 * cannot verify hands over to the model with history, never random taps.
 */

data class FastPathPlan(
    val appLabel: String,
    val appPackage: String?,
    val query: String?,
    val playFirstMatch: Boolean = false,
) {
    val caption: String
        get() = when {
            query != null && playFirstMatch -> "Playing \"$query\" on $appLabel"
            query != null -> "Searching $appLabel for \"$query\""
            else -> "Opening $appLabel"
        }
}

object FastPathParser {
    private val knownApps = mapOf(
        "youtube" to ("YouTube" to "com.google.android.youtube"),
        "yt" to ("YouTube" to "com.google.android.youtube"),
        "whatsapp" to ("WhatsApp" to "com.whatsapp"),
        "chrome" to ("Chrome" to "com.android.chrome"),
        "gmail" to ("Gmail" to "com.google.android.gm"),
        "maps" to ("Maps" to "com.google.android.apps.maps"),
        "google maps" to ("Maps" to "com.google.android.apps.maps"),
        "play store" to ("Play Store" to "com.android.vending"),
        "settings" to ("Settings" to "com.android.settings"),
        "instagram" to ("Instagram" to "com.instagram.android"),
        "telegram" to ("Telegram" to "org.telegram.messenger"),
        "spotify" to ("Spotify" to "com.spotify.music"),
        "photos" to ("Photos" to "com.google.android.apps.photos"),
        "files" to ("Files" to "com.google.android.apps.nbu.files"),
        "calendar" to ("Calendar" to "com.google.android.calendar"),
    )

    private fun clean(s: String): String =
        s.trim().trim('.', '!', '?', '"', '\'').replace(Regex("\\s+"), " ")

    /** Parse only clear shapes; anything fuzzy returns null for the model. */
    fun parse(task: String): FastPathPlan? {
        val raw = clean(task)
        val t = raw.lowercase()
        if (raw.length > 160) return null

        // play <query> on youtube / play <query> video
        Regex("""^(?:please )?play (.+?)(?: on youtube| on yt| video)?$""")
            .matchEntire(t)?.let { m ->
                val q = clean(m.groupValues[1].removeSuffix(" on youtube"))
                if (q.isNotEmpty() && ("youtube" in t || "video" in t || "song" in t)) {
                    return FastPathPlan("YouTube", "com.google.android.youtube", q, playFirstMatch = true)
                }
            }
        // search <query> on/in <app>
        Regex("""^(?:please )?search (?:for )?(.+?) (?:on|in) (.+)$""")
            .matchEntire(t)?.let { m ->
                val app = knownApps[clean(m.groupValues[2])] ?: return null
                val q = clean(m.groupValues[1])
                if (q.isNotEmpty()) return FastPathPlan(app.first, app.second, q)
            }
        // open <app> and search (for) <query>
        Regex("""^(?:please )?open (.+?) and search (?:for )?(.+)$""")
            .matchEntire(t)?.let { m ->
                val appKey = clean(m.groupValues[1])
                val app = knownApps[appKey] ?: (titleCase(appKey) to null)
                val q = clean(m.groupValues[2])
                if (q.isNotEmpty()) return FastPathPlan(app.first, app.second, q)
            }
        // open <app>
        Regex("""^(?:please )?open (.+)$""").matchEntire(t)?.let { m ->
            val appKey = clean(m.groupValues[1])
            if (appKey.split(" ").size <= 3 && " and " !in appKey) {
                val app = knownApps[appKey] ?: (titleCase(appKey) to null)
                return FastPathPlan(app.first, app.second, query = null)
            }
        }
        return null
    }

    private fun titleCase(s: String): String =
        s.split(" ").joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
}

/** Label-first element finding. Unlabelled elements are never chosen
 *  while a labelled alternative exists. */
object ElementFinder {

    private fun NodeSnapshot.searchText(): String =
        listOfNotNull(text, contentDescription, viewId).joinToString(" ").lowercase()

    fun isLabelled(node: NodeSnapshot): Boolean =
        !node.text.isNullOrBlank() || !node.contentDescription.isNullOrBlank() ||
            !node.viewId.isNullOrBlank()

    /** The Search button/icon: labelled "search", clickable, not the field itself. */
    fun searchAffordance(snapshot: ScreenSnapshot): NodeSnapshot? =
        snapshot.nodes
            .filter { it.visible && it.enabled && !it.editable && !it.password }
            .filter { node ->
                val s = node.searchText()
                "search" in s && (node.clickable || node.longClickable ||
                    "search" == node.contentDescription?.lowercase() ||
                    s.contains("search_button") || s.contains("search icon"))
            }
            .sortedWith(
                compareByDescending<NodeSnapshot> { it.clickable }
                    .thenBy { it.bounds.top },
            )
            .firstOrNull()

    /** The editable field to type a query into (focused first). */
    fun queryField(snapshot: ScreenSnapshot): NodeSnapshot? =
        snapshot.nodes
            .filter { it.visible && it.enabled && it.editable && !it.password }
            .sortedWith(
                compareByDescending<NodeSnapshot> { it.focused }
                    .thenByDescending { "search" in it.searchText() }
                    .thenBy { it.bounds.top },
            )
            .firstOrNull()

    /** A labelled submit/search/go button, if the keyboard key is not enough. */
    fun submitButton(snapshot: ScreenSnapshot): NodeSnapshot? =
        snapshot.nodes
            .filter { it.visible && it.enabled && it.clickable && !it.editable }
            .firstOrNull { node ->
                val label = (node.text ?: node.contentDescription ?: "").trim().lowercase()
                label in setOf("search", "go", "done", "enter") ||
                    "search" in node.searchText() && node.bounds.top > snapshot.screenHeight / 2
            }

    /** First result whose label shares a meaningful word with the query. */
    fun resultMatch(snapshot: ScreenSnapshot, query: String): NodeSnapshot? {
        val words = query.lowercase().split(Regex("[^a-z0-9]+"))
            .filter { it.length > 2 }.toSet()
        if (words.isEmpty()) return null
        return snapshot.nodes
            .filter { it.visible && it.enabled && it.clickable && !it.editable && isLabelled(it) }
            .map { node ->
                val label = node.searchText()
                node to words.count { it in label }
            }
            .filter { it.second > 0 }
            .sortedWith(
                compareByDescending<Pair<NodeSnapshot, Int>> { it.second }
                    .thenBy { it.first.bounds.top },
            )
            .firstOrNull()?.first
    }

    /** True when the screen plausibly shows results for [query]. */
    fun resultsVisible(snapshot: ScreenSnapshot, query: String): Boolean {
        val q = query.lowercase()
        if (snapshot.nodes.any { q in it.searchText() && it.visible }) return true
        val words = q.split(Regex("[^a-z0-9]+")).filter { it.length > 2 }
        return words.isNotEmpty() && snapshot.nodes.any { node ->
            node.visible && words.any { it in node.searchText() }
        }
    }

    /**
     * Semantic guard: a tap on an unlabelled element is refused while
     * labelled clickable elements exist on the same screen.
     */
    fun unlabelledTapRefused(snapshot: ScreenSnapshot, target: NodeSnapshot): Boolean {
        if (isLabelled(target)) return false
        return snapshot.nodes.any {
            it.visible && it.enabled && it.clickable && isLabelled(it)
        }
    }
}
