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
        AccessibilityBridge.publish(snapshot, packageName)
        return snapshot
    }

    fun captureSnapshot(): ScreenSnapshot? = refreshSnapshot()

    /**
     * Find the live node corresponding to a snapshot node, by the strongest
     * available identity (view id, then description/text + bounds). Returns
     * null when identity cannot be established uniquely — the executor then
     * falls back to a bounds-validated gesture or refuses.
     */
    internal fun findLiveNode(target: NodeSnapshot): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        val candidates = mutableListOf<AccessibilityNodeInfo>()
        fun walk(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > NodeSnapshotter.MAX_DEPTH || candidates.size > 8) return
            if (matches(node, target)) candidates += AccessibilityNodeInfo.obtain(node)
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                walk(child, depth + 1)
                @Suppress("DEPRECATION") child.recycle()
            }
        }
        walk(root, 0)
        @Suppress("DEPRECATION") root.recycle()
        val chosen = candidates.singleOrNull()
        candidates.forEach { if (it !== chosen) @Suppress("DEPRECATION") it.recycle() }
        return chosen
    }

    private fun matches(node: AccessibilityNodeInfo, target: NodeSnapshot): Boolean {
        if (node.isPassword != target.password) return false
        if (!target.viewId.isNullOrBlank()) {
            return node.viewIdResourceName == target.viewId
        }
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val sameBounds = rect.left == target.bounds.left && rect.top == target.bounds.top &&
            rect.right == target.bounds.right && rect.bottom == target.bounds.bottom
        if (!sameBounds) return false
        val descMatches = target.contentDescription == null ||
            node.contentDescription?.toString() == target.contentDescription
        val textMatches = target.password || target.text == null ||
            node.text?.toString() == target.text
        return descMatches && textMatches
    }

    companion object {
        const val DEBOUNCE_MILLIS = 150L
    }
}
