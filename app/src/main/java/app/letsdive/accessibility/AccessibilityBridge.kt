package app.letsdive.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import app.letsdive.core.automation.ActionExecutor
import app.letsdive.core.automation.ActionRequest
import app.letsdive.core.automation.ActionVerb
import app.letsdive.core.automation.NodeBounds
import app.letsdive.core.automation.NodeSnapshot
import app.letsdive.core.automation.PerformResult
import app.letsdive.core.automation.ScreenSnapshot
import app.letsdive.core.automation.SelectorMatcher
import app.letsdive.core.automation.SelectorResult
import app.letsdive.core.automation.SwipeDirection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import java.lang.ref.WeakReference
import kotlin.coroutines.resume

/**
 * Live bridge between the AccessibilityService and the rest of the app.
 *
 * The service registers itself here on connect and unregisters on unbind,
 * so "enabled" always reflects reality: if the owner revokes the service
 * in Android Settings, [connected] flips false and the executor refuses
 * rather than pretending. Snapshots are redacted at capture (password text
 * never enters [ScreenSnapshot]).
 */
object AccessibilityBridge {

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected

    private val _latestSnapshot = MutableStateFlow<ScreenSnapshot?>(null)
    val latestSnapshot: StateFlow<ScreenSnapshot?> = _latestSnapshot

    /** Last snapshot whose foreground package was not LETSDIVE itself. */
    private val _latestExternalSnapshot = MutableStateFlow<ScreenSnapshot?>(null)
    val latestExternalSnapshot: StateFlow<ScreenSnapshot?> = _latestExternalSnapshot

    private val _lastEventAtMillis = MutableStateFlow(0L)
    val lastEventAtMillis: StateFlow<Long> = _lastEventAtMillis

    @Volatile
    private var serviceRef: WeakReference<LetsdiveAccessibilityService>? = null

    internal fun onServiceConnected(service: LetsdiveAccessibilityService) {
        serviceRef = WeakReference(service)
        _connected.value = true
        service.refreshSnapshot()
    }

    internal fun onServiceDisconnected(service: LetsdiveAccessibilityService) {
        if (serviceRef?.get() === service) serviceRef = null
        _connected.value = false
        // Keep the last snapshot for inspection, clearly timestamped; the
        // executor will refuse to act on it while disconnected.
    }

    internal fun publish(snapshot: ScreenSnapshot, ownPackage: String) {
        _latestSnapshot.value = snapshot
        if (snapshot.packageName != null && snapshot.packageName != ownPackage) {
            _latestExternalSnapshot.value = snapshot
        }
        _lastEventAtMillis.value = snapshot.capturedAtMillis
    }

    fun service(): LetsdiveAccessibilityService? = serviceRef?.get()

    /** Ask the connected service for a fresh snapshot; null if unavailable. */
    fun snapshotNow(): ScreenSnapshot? = service()?.captureSnapshot()

    /**
     * Ground-truth enabled check, independent of our own process state:
     * asks Android which accessibility services are enabled right now.
     * Call live; never cache (§4.3).
     */
    fun isEnabledInSettings(context: Context): Boolean {
        val expected = ComponentName(context, LetsdiveAccessibilityService::class.java)
        val manager = context.getSystemService(AccessibilityManager::class.java)
        val enabled = manager?.getEnabledAccessibilityServiceList(
            android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_GENERIC,
        ).orEmpty()
        if (enabled.any {
                it.resolveInfo.serviceInfo.packageName == expected.packageName &&
                    it.resolveInfo.serviceInfo.name == expected.className
            }
        ) {
            return true
        }
        // Fallback: parse the secure setting (covers OEM manager quirks).
        val setting = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
        return setting.split(':').any { entry ->
            ComponentName.unflattenFromString(entry) == expected
        }
    }

    /** Android's Accessibility settings; only the owner can enable/disable. */
    fun settingsIntent(): Intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
}

/**
 * Converts a live node tree into a redacted [ScreenSnapshot]. Bounded
 * (node/depth caps) so a pathological tree cannot exhaust memory; the
 * truncation is reported, not hidden.
 */
internal object NodeSnapshotter {
    const val MAX_NODES = 400
    const val MAX_DEPTH = 40

    /**
     * Phase 13 root cause fix: the active window alone is often the
     * wrong tree — a video surface (YouTube Shorts), splash, keyboard
     * or our own overlay can be "active" while the real controls live
     * in another interactive window. Merge roots from every
     * interactive application window, dedupe identical nodes, and
     * report the foreground app package (never LETSDIVE's own overlay,
     * never the keyboard). Display size is always real, even with no
     * root, so coordinate taps can be validated.
     */
    fun capture(service: AccessibilityService): ScreenSnapshot? {
        val display = service.resources.displayMetrics
        val ownPackage = service.packageName
        val windows = runCatching { service.windows }.getOrDefault(emptyList())
        val roots = mutableListOf<AccessibilityNodeInfo>()
        val rootPackages = mutableListOf<String?>()
        // Active window first, then other interactive app windows.
        service.rootInActiveWindow?.let {
            roots += it
            rootPackages += it.packageName?.toString()
        }
        for (window in windows) {
            if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            val root = runCatching { window.root }.getOrNull() ?: continue
            if (roots.none { it === root }) {
                roots += root
                rootPackages += root.packageName?.toString()
            } else {
                @Suppress("DEPRECATION") root.recycle()
            }
        }
        if (roots.isEmpty()) {
            return ScreenSnapshot(
                packageName = null, windowTitle = null, nodes = emptyList(),
                capturedAtMillis = System.currentTimeMillis(),
                screenWidth = display.widthPixels,
                screenHeight = display.heightPixels,
                keyboardVisible = keyboardVisible(service),
            )
        }
        val nodes = mutableListOf<NodeSnapshot>()
        val seen = HashSet<String>()
        var truncated = false
        fun walk(node: AccessibilityNodeInfo, depth: Int) {
            if (nodes.size >= MAX_NODES || depth > MAX_DEPTH) {
                truncated = true
                return
            }
            val rect = Rect()
            node.getBoundsInScreen(rect)
            val snapshotNode = NodeSnapshot(
                index = nodes.size,
                depth = depth,
                // Password text is dropped here, at capture, unconditionally.
                text = if (node.isPassword) null else node.text?.toString(),
                contentDescription = if (node.isPassword) null else node.contentDescription?.toString(),
                className = node.className?.toString(),
                viewId = node.viewIdResourceName,
                bounds = NodeBounds(rect.left, rect.top, rect.right, rect.bottom),
                clickable = node.isClickable,
                longClickable = node.isLongClickable,
                editable = node.isEditable,
                scrollable = node.isScrollable,
                enabled = node.isEnabled,
                focused = node.isFocused,
                password = node.isPassword,
                visible = node.isVisibleToUser,
            ).sanitised()
            // The same control can appear in two window trees; keep one.
            val key = listOf(
                snapshotNode.viewId ?: "",
                snapshotNode.text ?: "",
                snapshotNode.contentDescription ?: "",
                snapshotNode.className ?: "",
                "${rect.left},${rect.top},${rect.right},${rect.bottom}",
            ).joinToString("|")
            if (seen.add(key)) {
                nodes += snapshotNode.copy(index = nodes.size)
            }
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                walk(child, depth + 1)
                @Suppress("DEPRECATION") child.recycle()
            }
        }
        for (root in roots) {
            walk(root, 0)
            @Suppress("DEPRECATION") root.recycle()
            if (nodes.size >= MAX_NODES) break
        }
        // Foreground package: first non-own window root (the app the
        // owner is looking at), else the active root's package.
        val foregroundPackage = rootPackages
            .firstOrNull { !it.isNullOrBlank() && it != ownPackage }
            ?: rootPackages.firstOrNull()
        val snapshot = ScreenSnapshot(
            packageName = foregroundPackage,
            windowTitle = windows.firstOrNull { it.isActive }
                ?.title?.toString(),
            nodes = nodes,
            capturedAtMillis = System.currentTimeMillis(),
            screenWidth = display.widthPixels,
            screenHeight = display.heightPixels,
            keyboardVisible = keyboardVisible(service),
            truncated = truncated,
        )
        return snapshot
    }

    private fun keyboardVisible(service: AccessibilityService): Boolean =
        runCatching {
            service.windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        }.getOrDefault(false)
}

/**
 * [ActionExecutor] backed by the connected AccessibilityService.
 *
 * Semantic actions first (ACTION_CLICK etc. on the re-resolved live node);
 * gesture dispatch only as a fallback with fresh bounds validation
 * (§4.6). Password fields are refused here too, defence in depth behind
 * the engine's own check.
 */
class AccessibilityActionExecutor : ActionExecutor {

    override fun observe(): ScreenSnapshot? {
        val service = AccessibilityBridge.service() ?: return null
        if (!AccessibilityBridge.connected.value) return null
        return service.captureSnapshot()
    }

    override suspend fun perform(request: ActionRequest, target: NodeSnapshot): PerformResult {
        val service = AccessibilityBridge.service()
            ?: return PerformResult(false, refusedBeforeEffect = true, method = "none",
                detail = "Accessibility service not connected")
        if (target.password) {
            return PerformResult(false, refusedBeforeEffect = true, method = "refused",
                detail = "password field; never acted on")
        }

        // Re-resolve against a fresh tree: never act on stale node identity.
        val fresh = service.captureSnapshot()
            ?: return PerformResult(false, refusedBeforeEffect = true, method = "none",
                detail = "could not re-observe screen")
        if (!fresh.isFresh(System.currentTimeMillis())) {
            return PerformResult(false, refusedBeforeEffect = true, method = "stale",
                detail = "observation stale; refusing coordinate/semantic action")
        }
        val liveTarget = when (val r = SelectorMatcher.resolve(fresh, request.selector, System.currentTimeMillis())) {
            is SelectorResult.Unique -> r.node
            is SelectorResult.Ambiguous -> return PerformResult(
                false, refusedBeforeEffect = true, method = "ambiguous",
                detail = "target became ambiguous on re-observation (${r.matches.size} matches)",
            )
            else -> return PerformResult(
                false, refusedBeforeEffect = true, method = "not-found",
                detail = "target no longer present on re-observation",
            )
        }
        if (liveTarget.password) {
            return PerformResult(false, refusedBeforeEffect = true, method = "refused",
                detail = "password field; never acted on")
        }

        val liveNode = service.findLiveNode(liveTarget)
        val semanticResult = liveNode?.let { node ->
            try {
                performSemantic(service, node, request)
            } finally {
                @Suppress("DEPRECATION") node.recycle()
            }
        }
        if (semanticResult?.dispatched == true) return semanticResult

        // Gesture fallback: coordinates only with fresh, on-screen bounds.
        if (!liveTarget.bounds.withinScreen(fresh.screenWidth, fresh.screenHeight)) {
            return PerformResult(false, refusedBeforeEffect = true, method = "bounds",
                detail = "target bounds off-screen; gesture refused")
        }
        return dispatchGesture(service, request, liveTarget.bounds)
    }

    private fun performSemantic(
        service: AccessibilityService,
        node: AccessibilityNodeInfo,
        request: ActionRequest,
    ): PerformResult? {
        if (node.isPassword) {
            return PerformResult(false, refusedBeforeEffect = true, method = "refused",
                detail = "password field; never acted on")
        }
        return when (request.verb) {
            ActionVerb.TAP -> {
                val target = if (node.isClickable) node else clickableAncestor(node)
                when {
                    target == null -> null // gesture fallback
                    target.performAction(AccessibilityNodeInfo.ACTION_CLICK) ->
                        PerformResult(true, method = "ACTION_CLICK")
                    else -> PerformResult(false, method = "ACTION_CLICK",
                        detail = "platform refused ACTION_CLICK")
                }
            }
            ActionVerb.LONG_PRESS -> when {
                node.isLongClickable &&
                    node.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK) ->
                    PerformResult(true, method = "ACTION_LONG_CLICK")
                node.isLongClickable -> PerformResult(false, method = "ACTION_LONG_CLICK",
                    detail = "platform refused ACTION_LONG_CLICK")
                else -> null
            }
            ActionVerb.SCROLL -> {
                val scrollable = if (node.isScrollable) node else scrollableAncestor(node)
                val action = when (request.direction) {
                    SwipeDirection.UP, SwipeDirection.LEFT ->
                        AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                    SwipeDirection.DOWN, SwipeDirection.RIGHT ->
                        AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                }
                when {
                    scrollable == null -> null
                    scrollable.performAction(action) ->
                        PerformResult(true, method = "ACTION_SCROLL")
                    else -> PerformResult(false, method = "ACTION_SCROLL",
                        detail = "platform refused scroll action")
                }
            }
            ActionVerb.SWIPE -> null // gestures only, by definition
            ActionVerb.SET_TEXT -> {
                if (!node.isEditable) {
                    return PerformResult(false, refusedBeforeEffect = true, method = "refused",
                        detail = "target is not editable")
                }
                node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                val args = Bundle().apply {
                    putCharSequence(
                        AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                        request.textPayload ?: "",
                    )
                }
                if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                    PerformResult(true, method = "ACTION_SET_TEXT")
                } else {
                    // No keyboard-typing fallback is claimed in this phase.
                    PerformResult(false, refusedBeforeEffect = true, method = "ACTION_SET_TEXT",
                        detail = "platform refused ACTION_SET_TEXT; no fallback attempted")
                }
            }
        }
    }

    private fun clickableAncestor(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var current = node.parent
        var hops = 0
        while (current != null && hops < 6) {
            if (current.isClickable) return current
            val next = current.parent
            @Suppress("DEPRECATION") current.recycle()
            current = next
            hops++
        }
        return null
    }

    private fun scrollableAncestor(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var current = node.parent
        var hops = 0
        while (current != null && hops < 6) {
            if (current.isScrollable) return current
            val next = current.parent
            @Suppress("DEPRECATION") current.recycle()
            current = next
            hops++
        }
        return null
    }

    private suspend fun dispatchGesture(
        service: AccessibilityService,
        request: ActionRequest,
        bounds: NodeBounds,
    ): PerformResult {
        if (request.verb == ActionVerb.SET_TEXT) {
            return PerformResult(false, refusedBeforeEffect = true, method = "refused",
                detail = "set-text has no gesture fallback")
        }
        val path = Path()
        val durationMs: Long
        when (request.verb) {
            ActionVerb.TAP -> {
                path.moveTo(bounds.centerX.toFloat(), bounds.centerY.toFloat())
                durationMs = 60
            }
            ActionVerb.LONG_PRESS -> {
                path.moveTo(bounds.centerX.toFloat(), bounds.centerY.toFloat())
                durationMs = 650
            }
            ActionVerb.SWIPE, ActionVerb.SCROLL -> {
                val x = bounds.centerX.toFloat()
                val y = bounds.centerY.toFloat()
                val dx = bounds.width * 0.35f
                val dy = bounds.height * 0.35f
                when (request.direction) {
                    SwipeDirection.UP -> { path.moveTo(x, y + dy); path.lineTo(x, y - dy) }
                    SwipeDirection.DOWN -> { path.moveTo(x, y - dy); path.lineTo(x, y + dy) }
                    SwipeDirection.LEFT -> { path.moveTo(x + dx, y); path.lineTo(x - dx, y) }
                    SwipeDirection.RIGHT -> { path.moveTo(x - dx, y); path.lineTo(x + dx, y) }
                }
                durationMs = 300
            }
            ActionVerb.SET_TEXT -> return PerformResult(
                false, refusedBeforeEffect = true, method = "refused",
                detail = "set-text has no gesture fallback",
            )
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs))
            .build()
        return kotlinx.coroutines.withTimeoutOrNull(3_000) {
            suspendCancellableCoroutine { continuation ->
            val accepted = service.dispatchGesture(
                gesture,
                object : AccessibilityService.GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (continuation.isActive) {
                            continuation.resume(
                                PerformResult(true, method = "dispatchGesture"),
                            )
                        }
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (continuation.isActive) {
                            continuation.resume(
                                PerformResult(false, method = "dispatchGesture",
                                    detail = "gesture cancelled by platform"),
                            )
                        }
                    }
                },
                null,
            )
            if (!accepted && continuation.isActive) {
                continuation.resume(
                    PerformResult(false, refusedBeforeEffect = true, method = "dispatchGesture",
                        detail = "platform refused gesture dispatch"),
                )
            }
            }
        } ?: PerformResult(
            false, method = "dispatchGesture",
            detail = "gesture timed out; outcome unknown, not retried",
        )
    }
}
