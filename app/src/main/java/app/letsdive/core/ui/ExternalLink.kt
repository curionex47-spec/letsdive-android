package app.letsdive.core.ui

import java.net.URI

/**
 * Phase 13.2 (owner directive): every provider URL shown in the app
 * is tappable and opens in Chrome (falling back to the default
 * browser). This is the pure, testable half: which strings may be
 * opened, and what intent shape opens them. The Android half lives
 * in ui/designsystem/ExternalLink.kt.
 *
 * Safety: https only. No http, no javascript:/file:/intent: schemes,
 * no embedded credentials (https://user:pass@host), no whitespace or
 * control characters, host must look like a real host. A string that
 * fails validation is rendered as plain text, never as a link.
 */
object ExternalLinkRules {

    /** Chrome's package; preferred when installed (owner asked Chrome). */
    const val CHROME_PACKAGE = "com.android.chrome"

    /**
     * Normalised URL safe to hand to a browser, or null when [raw]
     * must not be opened. Trims surrounding whitespace; keeps the
     * rest exactly as supplied (paths are case-sensitive).
     */
    fun safeHttpsUrl(raw: String?): String? {
        val url = raw?.trim().orEmpty()
        if (url.isEmpty()) return null
        if (url.any { it.isWhitespace() || it.isISOControl() }) return null
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        if (uri.userInfo != null) return null
        val host = uri.host ?: return null
        if (!isPlausibleHost(host)) return null
        // Rebuild with a lowercase scheme so intents are canonical.
        return "https://" + url.substringAfter("://")
    }

    fun isOpenable(raw: String?): Boolean = safeHttpsUrl(raw) != null

    private fun isPlausibleHost(host: String): Boolean {
        if (host.length < 4 || host.length > 253) return false
        if (host.startsWith(".") || host.endsWith(".") ||
            host.startsWith("-") || host.contains("..")
        ) {
            return false
        }
        // Catalogue/template placeholders like {account_id} or
        // <region> are not real hosts and must never be links.
        if (host.any { it in "{}<>_ " }) return false
        val labels = host.split('.')
        if (labels.size < 2) return false
        return labels.all { label ->
            label.isNotEmpty() && label.length <= 63 &&
                label.all { it.isLetterOrDigit() || it == '-' } &&
                !label.startsWith("-") && !label.endsWith("-")
        } && labels.last().length >= 2 &&
            labels.last().all { it.isLetter() }
    }

    /**
     * Intent shape for opening [rawUrl], or null when not openable.
     * [chromeAvailable] is decided by the Android layer trying the
     * Chrome-pinned intent first; this spec keeps the decision
     * testable without Android classes.
     */
    fun intentSpec(rawUrl: String?, chromeAvailable: Boolean): LinkIntentSpec? {
        val url = safeHttpsUrl(rawUrl) ?: return null
        return LinkIntentSpec(
            action = ACTION_VIEW,
            url = url,
            targetPackage = if (chromeAvailable) CHROME_PACKAGE else null,
            // Browsable + new task: opens in the browser app, never
            // trapped inside LETSDIVE, safe from any context.
            categories = listOf(CATEGORY_BROWSABLE),
            newTask = true,
        )
    }

    const val ACTION_VIEW = "android.intent.action.VIEW"
    const val CATEGORY_BROWSABLE = "android.intent.category.BROWSABLE"
}

/** Pure description of the browser intent (no Android types). */
data class LinkIntentSpec(
    val action: String,
    val url: String,
    /** Null = let Android pick the default browser. */
    val targetPackage: String?,
    val categories: List<String>,
    val newTask: Boolean,
)
