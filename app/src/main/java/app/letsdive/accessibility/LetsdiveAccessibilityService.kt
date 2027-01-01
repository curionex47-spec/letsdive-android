package app.letsdive.accessibility

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import app.letsdive.core.automation.NodeSnapshot
import app.letsdive.core.automation.ScreenSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * LETSDIVE Accessibility service (Prompt Phase 3, spec §4.2).
 *
 * Declared minimally in res/xml/accessibility_service_config.xml:
 * window state/content events only, retrieve-window-content, report view
 * ids, interactive windows (keyboard detection). No touch-exploration
 * mode, no key-event filtering, no screenshot capability.
 *
 * Disclosure (mirrored in-app and in the service description): when the
 * owner enables this service in Android Settings, LETSDIVE can read the
 * semantic UI tree (labels, text, bounds, focus) of the foreground app
 * and perform taps/long-presses/swipes/scrolls/text entry that its risk
 * policy allows. Password field contents are never read, stored or
 * journalled, and password fields are never acted on. Semantic screen
 * summaries are sent to the owner's chosen provider only while an
 * agent task runs. Phase 13: when a screen exposes no readable
 * controls (video/Shorts) AND the owner is actively screen-sharing,
 * one downscaled frame may be sent to a vision-capable provider the
 * owner keyed (Gemini first) to find the exact thing to tap. Frames
 * are never sent on password screens, never stored, and never sent
 * outside an active sharing session. The owner can disable
 * the service in Android Settings at any time; the app detects that live
 * and stops automating.
 *
 * Events are used only to invalidate/refresh the snapshot (debounced);
 * event text payloads are never read or stored.
 */
class LetsdiveAccessibilityService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var refreshJob: Job? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        AccessibilityBridge.onServiceConnected(this)
        // Auto-resume trigger: a task deferred for accessibility resumes now.
        app.letsdive.agent.AutoResumeManager.trigger(
            applicationContext,
            app.letsdive.agent.AutoResumeManager.Trigger.ACCESSIBILITY_CONNECTED,
        )
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        AccessibilityBridge.markScreenChanged()
        // Invalidate + debounced refresh. Event contents are not read.
        refreshJob?.cancel()
        refreshJob = scope.launch {
            delay(DEBOUNCE_MILLIS)
            refreshSnapshot()
        }
    }

    override fun onInterrupt() {
        // Nothing to interrupt: no speech/feedback output is produced.
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        AccessibilityBridge.onServiceDisconnected(this)
        refreshJob?.cancel()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        AccessibilityBridge.onServiceDisconnected(this)
        scope.cancel()
        super.onDestroy()
    }

    /** Capture + publish a fresh redacted snapshot. */
    fun refreshSnapshot(): ScreenSnapshot? {
        val snapshot = NodeSnapshotter.capture(this) ?: return null
        return AccessibilityBridge.publish(snapshot, packageName)
    }

    fun captureSnapshot(): ScreenSnapshot? = refreshSnapshot()

    /**
     * Find the live node corresponding to a snapshot node, by the strongest
     * available identity (view id, then description/text + bounds). Returns
     * null when identity cannot be established uniquely — the executor then
     * falls back to a bounds-validated gesture or refuses.
     */
    internal fun findLiveNode(target: NodeSnapshot): AccessibilityNodeInfo? {
        // Search every application window, not only the active one:
        // the snapshot merges windows, and the active window is
        // often the keyboard, a video surface or our own overlay
        // while the real control (YouTube Search) lives in another
        // window. Searching only the active window silently lost
        // the semantic click and forced a gesture every time.
        val roots = mutableListOf<AccessibilityNodeInfo>()
        runCatching { windows }.getOrDefault(emptyList())
            .filter {
                it.type ==
                    android.view.accessibility.AccessibilityWindowInfo
                        .TYPE_APPLICATION
            }
            .forEach { window ->
                runCatching { window.root }.getOrNull()?.let { root ->
                    if (roots.none { it === root }) {
                        roots += root
                    } else {
                        @Suppress("DEPRECATION") root.recycle()
                    }
                }
            }
        rootInActiveWindow?.let { root ->
            if (roots.none { it === root }) {
                roots += root
            } else {
                @Suppress("DEPRECATION") root.recycle()
            }
        }
        if (roots.isEmpty()) return null
        // Never resolve to LETSDIVE's own overlay when a real app
        // window exists.
        val externalRoots = roots.filter {
            it.packageName?.toString() != packageName
        }
        val searchRoots = externalRoots.ifEmpty { roots }
        roots.filter { it !in searchRoots }.forEach {
            @Suppress("DEPRECATION") it.recycle()
        }
        val candidates = mutableListOf<AccessibilityNodeInfo>()
        fun walk(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > NodeSnapshotter.MAX_DEPTH || candidates.size > 24) return
            if (matches(node, target)) candidates += AccessibilityNodeInfo.obtain(node)
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                walk(child, depth + 1)
                @Suppress("DEPRECATION") child.recycle()
            }
        }
        for (root in searchRoots) {
            walk(root, 0)
            @Suppress("DEPRECATION") root.recycle()
        }
        // Dedupe identical nodes seen in two window trees.
        val distinct = mutableListOf<AccessibilityNodeInfo>()
        for (candidate in candidates) {
            val rect = Rect()
            candidate.getBoundsInScreen(rect)
            val duplicate = distinct.any { kept ->
                val keptRect = Rect()
                kept.getBoundsInScreen(keptRect)
                keptRect == rect &&
                    kept.viewIdResourceName == candidate.viewIdResourceName &&
                    kept.contentDescription?.toString() ==
                        candidate.contentDescription?.toString() &&
                    kept.text?.toString() == candidate.text?.toString() &&
                    kept.className?.toString() ==
                        candidate.className?.toString()
            }
            if (duplicate) {
                @Suppress("DEPRECATION") candidate.recycle()
            } else {
                distinct += candidate
            }
        }
        // Same identity in several places (parent + icon child both
        // "Search", repeated view ids): the bounds of the exact node
        // the caller picked identify the cluster. Prefer a clickable
        // candidate containing the target centre; otherwise the
        // smallest containing candidate. No overlap = no identity.
        val centerX = target.bounds.centerX
        val centerY = target.bounds.centerY
        fun containsCenter(node: AccessibilityNodeInfo): Boolean {
            val rect = Rect()
            node.getBoundsInScreen(rect)
            return centerX in rect.left..rect.right &&
                centerY in rect.top..rect.bottom
        }
        fun area(node: AccessibilityNodeInfo): Long {
            val rect = Rect()
            node.getBoundsInScreen(rect)
            return rect.width().toLong() * rect.height()
        }
        val chosen = when {
            distinct.size == 1 -> distinct.single()
            distinct.isEmpty() -> null
            else -> {
                val containing = distinct.filter { containsCenter(it) }
                val clickable = containing.filter { it.isClickable }
                (clickable.ifEmpty { containing })
                    .minByOrNull { area(it) }
            }
        }
        distinct.forEach {
            if (it !== chosen) @Suppress("DEPRECATION") it.recycle()
        }
        return chosen
    }

    private fun matches(node: AccessibilityNodeInfo, target: NodeSnapshot): Boolean {
        if (node.isPassword != target.password) return false
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val overlapsTarget = target.bounds.isUsable &&
            rect.left < target.bounds.right &&
            target.bounds.left < rect.right &&
            rect.top < target.bounds.bottom &&
            target.bounds.top < rect.bottom
        if (!target.viewId.isNullOrBlank()) {
            // View id alone is not identity: ids repeat across a
            // tree (menu item + icon). Require bounds overlap too
            // when the caller picked a concrete node.
            return node.viewIdResourceName == target.viewId &&
                (!target.bounds.isUsable || overlapsTarget)
        }
        val hasLabel = !target.contentDescription.isNullOrBlank() ||
            !target.text.isNullOrBlank()
        if (!hasLabel) {
            // Coordinate/synthetic target: the node at that place.
            return overlapsTarget &&
                target.bounds.centerX in rect.left..rect.right &&
                target.bounds.centerY in rect.top..rect.bottom
        }
        if (!overlapsTarget) return false
        val descMatches = target.contentDescription.isNullOrBlank() ||
            node.contentDescription?.toString() == target.contentDescription
        val textMatches = target.password || target.text.isNullOrBlank() ||
            node.text?.toString() == target.text
        return descMatches && textMatches
    }

    companion object {
        const val DEBOUNCE_MILLIS = 150L
    }
}
