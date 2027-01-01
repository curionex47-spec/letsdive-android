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
import app.letsdive.core.agent.SnapshotReuse
import app.letsdive.core.automation.ActionExecutor
import app.letsdive.core.automation.ActionRequest
import app.letsdive.core.automation.ActionVerb
import app.letsdive.core.automation.NodeBounds
import app.letsdive.core.automation.NodeSnapshot
import app.letsdive.core.automation.PerformResult
import app.letsdive.core.automation.ScreenSnapshot
import app.letsdive.core.automation.SnapshotTracker
import app.letsdive.core.automation.SelectorMatcher
import app.letsdive.core.automation.SelectorResult
import app.letsdive.core.automation.SwipeDirection
import app.letsdive.core.automation.TapLadder
import app.letsdive.core.automation.TapStrategy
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

    /** v2 generation/revision stamper for every published capture. */
    val snapshotTracker = SnapshotTracker()

    @Volatile private var screenChangedSinceCapture = true
    @Volatile private var lastActionAttemptAtMillis = 0L

    /** Accessibility event: the published screen may be stale now. */
    internal fun markScreenChanged() { screenChangedSinceCapture = true }

    /** Any action attempt invalidates snapshot reuse (verify fresh). */
    internal fun markActionAttempt() {
        lastActionAttemptAtMillis = System.currentTimeMillis()
    }

    /** Stamp + publish; returns the stamped snapshot callers must use. */
    internal fun publish(snapshot: ScreenSnapshot, ownPackage: String): ScreenSnapshot {
        val (stamped, _) = snapshotTracker.stamp(snapshot)
        screenChangedSinceCapture = false
        _latestSnapshot.value = stamped
        if (stamped.packageName != null && stamped.packageName != ownPackage) {
            _latestExternalSnapshot.value = stamped
        }
        _lastEventAtMillis.value = stamped.capturedAtMillis
        return stamped
    }

    fun service(): LetsdiveAccessibilityService? = serviceRef?.get()

    /**
     * Snapshot for reading/grounding: reuse the just-captured screen
     * only inside the freshness window with no change/action since
     * (command-mode low latency); otherwise capture fresh. Action
     * execution itself always re-reads (see executor perform()).
     */
    fun snapshotNow(): ScreenSnapshot? {
        val latest = _latestSnapshot.value
        if (latest != null && connected.value) {
            val verdict = SnapshotReuse.decide(
                snapshotAgeMs =
                    System.currentTimeMillis() - latest.capturedAtMillis,
                screenChangedSinceCapture = screenChangedSinceCapture,
                actionJustPerformed =
                    lastActionAttemptAtMillis > latest.capturedAtMillis,
                truncated = latest.truncated,
            )
            if (verdict.reuse) return latest
        }
        return service()?.captureSnapshot()
    }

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
        // Collect application-window roots with their packages.
        // LETSDIVE's own overlay windows (pill/composer) are excluded
        // whenever a real app window exists: their labels polluted
        // the merged tree and could shadow the foreground app's
        // controls. The foreground app's windows come first so the
        // node cap can never starve its top bar.
        val collected = mutableListOf<Pair<AccessibilityNodeInfo, String?>>()
        fun collect(root: AccessibilityNodeInfo?) {
            if (root == null) return
            if (collected.any { it.first === root }) {
                @Suppress("DEPRECATION") root.recycle()
                return
            }
            collected += root to root.packageName?.toString()
        }
        for (window in windows) {
            if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            collect(runCatching { window.root }.getOrNull())
        }
        collect(service.rootInActiveWindow)
        val hasExternal = collected.any {
            !it.second.isNullOrBlank() && it.second != ownPackage
        }
        val ordered = collected
            .filter { !hasExternal || it.second != ownPackage }
            .sortedBy { if (it.second == ownPackage) 1 else 0 }
        // Recycle roots we filtered out.
        collected.filter { it !in ordered }.forEach {
            @Suppress("DEPRECATION") it.first.recycle()
        }
        val roots = ordered.map { it.first }
        val rootPackages = ordered.map { it.second }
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
        val seen = HashMap<String, Int>()
        var truncated = false
        // Returns this node's index in [nodes], or -1 when capped.
        // Parent links are recorded so an icon-only labelled child
        // can resolve to its clickable ancestor.
        fun walk(node: AccessibilityNodeInfo, depth: Int, parentIndex: Int): Int {
            if (nodes.size >= MAX_NODES || depth > MAX_DEPTH) {
                truncated = true
                return -1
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
                parentIndex = parentIndex,
                hintText = if (node.isPassword) {
                    null
                } else {
                    runCatching { node.hintText?.toString() }.getOrNull()
                },
            ).sanitised()
            // The same control can appear in two window trees; keep one.
            val key = listOf(
                snapshotNode.viewId ?: "",
                snapshotNode.text ?: "",
                snapshotNode.contentDescription ?: "",
                snapshotNode.className ?: "",
                "${rect.left},${rect.top},${rect.right},${rect.bottom}",
            ).joinToString("|")
            val existing = seen[key]
            val myIndex: Int
            if (existing != null) {
                myIndex = existing
            } else {
                myIndex = nodes.size
                seen[key] = myIndex
                nodes += snapshotNode.copy(index = myIndex)
            }
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                walk(child, depth + 1, myIndex)
                @Suppress("DEPRECATION") child.recycle()
            }
            return myIndex
        }
        for (root in roots) {
            walk(root, 0, -1)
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
class AccessibilityActionExecutor(
    private val appContext: Context? = null,
) : ActionExecutor {

    override fun observe(): ScreenSnapshot? {
        if (AccessibilityBridge.service() == null) return null
        if (!AccessibilityBridge.connected.value) return null
        // Low-latency reuse inside the freshness window; any action
        // attempt or screen change forces a fresh capture.
        return AccessibilityBridge.snapshotNow()
    }

    override suspend fun perform(request: ActionRequest, target: NodeSnapshot): PerformResult {
        AccessibilityBridge.markActionAttempt()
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

        // Tap-ladder rung decides the mechanism. Gesture rungs skip
        // the semantic click entirely (it already failed, or the
        // icon is not clickable); the semantic rung never gestures
        // in the same attempt, so a retry is a genuinely different
        // attempt at different coordinates.
        val strategy = request.tapStrategy
        // Helper rung (v1.7.0): after gestures, before vision. Fixed
        // primitive through the owner-opted-in Shizuku helper only;
        // refusal here means nothing was tapped and the ladder moves
        // on to vision. Never password/security screens (gate inside).
        if (request.verb == ActionVerb.TAP &&
            strategy == TapStrategy.SHIZUKU_INJECT
        ) {
            val ctx = appContext ?: service.applicationContext
            val point = TapLadder.pointFor(
                strategy, liveTarget.bounds,
                fresh.screenWidth, fresh.screenHeight,
            ) ?: return PerformResult(
                false, refusedBeforeEffect = true, method = "bounds",
                detail = "target bounds fully off-screen; helper refused",
            )
            val labels = fresh.nodes.flatMap {
                listOfNotNull(it.text, it.contentDescription)
            }
            val tapped = app.letsdive.helper.ShizukuHelper.tap(
                context = ctx,
                x = point.first, y = point.second,
                screenWidth = fresh.screenWidth,
                screenHeight = fresh.screenHeight,
                targetIsPassword = liveTarget.password,
                screenLabels = labels,
            )
            return if (tapped) {
                PerformResult(true, method = "SHIZUKU_INJECT")
            } else {
                PerformResult(
                    false, refusedBeforeEffect = true,
                    method = "SHIZUKU_INJECT",
                    detail = "helper not ready or refused; nothing tapped",
                )
            }
        }
        val gestureOnly = request.verb == ActionVerb.TAP &&
            (strategy == TapStrategy.GESTURE_CENTER ||
                strategy == TapStrategy.GESTURE_OFFSET)
        if (!gestureOnly) {
            val liveNode = service.findLiveNode(liveTarget)
            val semanticResult = liveNode?.let { node ->
                try {
                    performSemantic(service, node, request)
                } finally {
                    @Suppress("DEPRECATION") node.recycle()
                }
            }
            if (semanticResult?.dispatched == true) return semanticResult
            if (strategy == TapStrategy.SEMANTIC_CLICK &&
                request.verb == ActionVerb.TAP
            ) {
                return PerformResult(
                    false, refusedBeforeEffect = true,
                    method = "ACTION_CLICK",
                    detail = semanticResult?.detail?.ifBlank { null }
                        ?: "no clickable node/ancestor for ACTION_CLICK",
                )
            }
            // A refused semantic result with refusedBeforeEffect
            // (password / not editable) must not fall to a gesture.
            if (semanticResult?.refusedBeforeEffect == true) {
                return semanticResult
            }
        }

        // Gesture: point from the visible part of the bounds,
        // clamped inside the display. Fully off-screen bounds are
        // refused; partly off-screen top-bar bounds clamp.
        val point = TapLadder.pointFor(
            strategy, liveTarget.bounds,
            fresh.screenWidth, fresh.screenHeight,
        ) ?: return PerformResult(
            false, refusedBeforeEffect = true, method = "bounds",
            detail = "target bounds fully off-screen; gesture refused",
        )
        return dispatchGesture(service, request, liveTarget.bounds, point)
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
                // Icon-only shapes: click handler may be on the node,
                // its clickable ancestor (labelled icon in a button),
                // or a clickable descendant (labelled container, icon
                // button inside). Try each distinct candidate once.
                val owned = mutableListOf<AccessibilityNodeInfo>()
                val candidates = mutableListOf<AccessibilityNodeInfo>()
                if (node.isClickable) candidates += node
                clickableAncestor(node)?.let { ancestor ->
                    if (candidates.none { it === ancestor }) {
                        candidates += ancestor
                        owned += ancestor
                    }
                }
                if (candidates.isEmpty()) {
                    clickableDescendant(node)?.let { descendant ->
                        candidates += descendant
                        owned += descendant
                    }
                }
                try {
                    when {
                        candidates.isEmpty() -> null // gesture fallback
                        candidates.any {
                            it.performAction(
                                AccessibilityNodeInfo.ACTION_CLICK,
                            )
                        } -> PerformResult(true, method = "ACTION_CLICK")
                        else -> PerformResult(
                            // Not refusedBeforeEffect: AUTO may still
                            // gesture; SEMANTIC_CLICK converts this
                            // to a clean no-effect failure upstream.
                            false, method = "ACTION_CLICK",
                            detail = "platform refused ACTION_CLICK on " +
                                "node and clickable ancestor/descendant",
                        )
                    }
                } finally {
                    owned.forEach {
                        @Suppress("DEPRECATION") it.recycle()
                    }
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

    /** First clickable descendant (bounded search), or null. */
    private fun clickableDescendant(
        node: AccessibilityNodeInfo,
    ): AccessibilityNodeInfo? {
        var visited = 0
        fun walk(current: AccessibilityNodeInfo, depth: Int): AccessibilityNodeInfo? {
            if (depth > 4 || visited > 40) return null
            for (i in 0 until current.childCount) {
                val child = current.getChild(i) ?: continue
                visited++
                if (child.isClickable && child.isVisibleToUser &&
                    child.isEnabled && !child.isPassword
                ) {
                    return child
                }
                val found = walk(child, depth + 1)
                if (found != null) {
                    @Suppress("DEPRECATION") child.recycle()
                    return found
                }
                @Suppress("DEPRECATION") child.recycle()
            }
            return null
        }
        return walk(node, 0)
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
        point: Pair<Int, Int>,
    ): PerformResult {
        if (request.verb == ActionVerb.SET_TEXT) {
            return PerformResult(false, refusedBeforeEffect = true, method = "refused",
                detail = "set-text has no gesture fallback")
        }
        val path = Path()
        val durationMs: Long
        when (request.verb) {
            ActionVerb.TAP -> {
                // Ladder point: clamped visible centre or offset,
                // never the raw centre of partly off-screen bounds.
                path.moveTo(point.first.toFloat(), point.second.toFloat())
                durationMs = 60
            }
            ActionVerb.LONG_PRESS -> {
                path.moveTo(point.first.toFloat(), point.second.toFloat())
                durationMs = 650
            }
            ActionVerb.SWIPE, ActionVerb.SCROLL -> {
                val x = point.first.toFloat()
                val y = point.second.toFloat()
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
