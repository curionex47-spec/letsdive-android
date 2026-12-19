package app.letsdive.overlay

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.letsdive.MainActivity
import app.letsdive.R
import app.letsdive.core.overlay.CursorPrimitive
import app.letsdive.core.overlay.DockEdge
import app.letsdive.core.overlay.OverlayEvent
import app.letsdive.core.overlay.OverlayGeometry
import app.letsdive.core.overlay.OverlayPosition
import app.letsdive.core.overlay.OverlayStateMachine
import app.letsdive.core.overlay.OverlaySurface
import app.letsdive.data.AppSettings
import app.letsdive.data.LetsdiveDatabase
import app.letsdive.data.SettingsRepository
import app.letsdive.agent.AgentRunner
import app.letsdive.core.agent.ReviewDecision
import app.letsdive.core.overlay.PillState
import app.letsdive.core.overlay.Pt
import app.letsdive.data.TaskRepository
import kotlinx.coroutines.CompletableDeferred
import app.letsdive.domain.TaskStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Phase 2 floating assistant (Prompt §2.9E, §3.3, §16 Phase 2; Roadmap
 * Phase 1 completion). A user-started foreground service hosting two
 * separate overlay windows:
 *  1. the tiny brand icon, expanding to a compact control surface;
 *  2. the non-touchable cursor/annotation layer (demo-driven for now).
 *
 * It performs NO automation: no Accessibility, no screen capture, no taps
 * in other apps. Those arrive in Phases 3-4 behind their own consent.
 * Classic Views (not Compose) keep the overlay lightweight and free of
 * lifecycle-owner plumbing; all decisions live in core/overlay logic.
 */
class FloatingAssistantService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var taskRepository: TaskRepository
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val handler = Handler(Looper.getMainLooper())

    private var settings = AppSettings()
    private var surface: OverlaySurface = OverlaySurface.HIDDEN
    private var position: OverlayPosition = OverlayPosition.DEFAULT
    private var latestTaskText: String = "No tasks yet"

    private var container: FrameLayout? = null
    private lateinit var iconView: BrandIconView
    private lateinit var panelView: LinearLayout
    private lateinit var panelStatus: TextView
    private lateinit var panelTask: TextView
    private lateinit var pauseButton: Button
    private var windowParams: WindowManager.LayoutParams? = null

    private var cursorView: CursorOverlayView? = null
    private var pillView: LinearLayout? = null
    private var pillParams: WindowManager.LayoutParams? = null
    private var pillState = PillState()
    private var pillPauseButton: Button? = null
    private var pillMicButton: Button? = null
    private var reviewView: LinearLayout? = null
    private var windowsAdded = false
    private var dockAnimator: ValueAnimator? = null

    private val permissionWatch = object : Runnable {
        override fun run() {
            if (!OverlayPermission.canDraw(this@FloatingAssistantService)) {
                // Graceful revocation: hide, stop, main app stays usable.
                surface = OverlayStateMachine.transition(surface, OverlayEvent.PERMISSION_LOST)
                stopSelf()
                return
            }
            handler.postDelayed(this, PERMISSION_CHECK_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WindowManager::class.java)
        settingsRepository = SettingsRepository(applicationContext)
        taskRepository = TaskRepository(LetsdiveDatabase.get(applicationContext).taskDao())
        createNotificationChannel()
        observeState()
        registerAgentHooks()
        // Auto-resume trigger: overlay (re)start can resume interrupted work.
        app.letsdive.agent.AutoResumeManager.trigger(
            applicationContext,
            app.letsdive.agent.AutoResumeManager.Trigger.OVERLAY_START,
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Foreground first, promptly, with a truthful ongoing notification.
        startForegroundWithNotification()
        when (intent?.action) {
            ACTION_STOP -> {
                AgentRunner.stop()
                scope.launch { settingsRepository.setFloatingEnabled(false) }
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_PAUSE -> {
                AgentRunner.pause()
                scope.launch { settingsRepository.setFloatingPaused(true) }
            }
            ACTION_RESUME -> {
                AgentRunner.resume()
                scope.launch { settingsRepository.setFloatingPaused(false) }
            }
            ACTION_DEMO_SEQUENCE -> playDemoSequence()
            ACTION_TOGGLE_PILL -> togglePill()
            ACTION_DEMO_CURSOR -> playDemoCursor(
                intent.getStringExtra(EXTRA_PRIMITIVE)
                    ?.let { runCatching { CursorPrimitive.valueOf(it) }.getOrNull() }
                    ?: CursorPrimitive.TAP_PULSE,
            )
            else -> Unit // ACTION_SHOW / restart
        }
        if (!OverlayPermission.canDraw(this)) {
            // Never add a window without the owner's Android grant.
            stopSelf()
            return START_NOT_STICKY
        }
        ensureWindows()
        if (surface == OverlaySurface.HIDDEN) {
            surface = OverlayStateMachine.transition(surface, OverlayEvent.SHOW)
            applySurface()
        }
        handler.removeCallbacks(permissionWatch)
        handler.postDelayed(permissionWatch, PERMISSION_CHECK_MS)
        isRunning = true
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Rotation: restore from the persisted edge + y-fraction.
        if (windowsAdded) placeWindow(dock = true)
    }

    override fun onDestroy() {
        isRunning = false
        AgentRunner.visualiseHook = null
        AgentRunner.captionHook = null
        AgentRunner.reviewHook = null
        AgentRunner.pillHook = null
        handler.removeCallbacks(permissionWatch)
        dockAnimator?.cancel()
        removeWindows()
        scope.cancel()
        super.onDestroy()
    }

    // ---- state -----------------------------------------------------------

    private fun observeState() {
        scope.launch {
            settingsRepository.settings.collectLatest { updated ->
                val wasPaused = settings.floatingPaused
                settings = updated
                position = OverlayGeometry.restore(updated.overlayEdge, updated.overlayYFraction)
                if (!updated.floatingEnabled && windowsAdded) {
                    stopSelf()
                    return@collectLatest
                }
                if (windowsAdded) {
                    if (updated.floatingPaused != wasPaused) {
                        surface = OverlayStateMachine.transition(
                            surface,
                            if (updated.floatingPaused) OverlayEvent.PAUSE else OverlayEvent.RESUME,
                        )
                    }
                    applySurface()
                    updateNotification()
                }
            }
        }
        scope.launch {
            taskRepository.observeTasks().collectLatest { tasks ->
                val active = tasks.firstOrNull {
                    it.status != TaskStatus.COMPLETED && it.status != TaskStatus.CANCELLED
                } ?: tasks.firstOrNull()
                latestTaskText = if (active == null) {
                    "No tasks yet — open LETSDIVE to create one."
                } else {
                    "${active.title} · ${active.status.label}"
                }
                if (windowsAdded) {
                    panelTask.text = latestTaskText
                    updateNotification()
                }
            }
        }
    }

    // ---- windows ---------------------------------------------------------

    private fun ensureWindows() {
        if (windowsAdded) return
        buildViews()
        val sizePx = dp(OverlayGeometry.clampIconDp(settings.iconSizeDp))
        windowParams = WindowManager.LayoutParams(
            sizePx, sizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START }
        placeWindow(dock = true)
        windowManager.addView(container, windowParams)

        cursorView = CursorOverlayView(this)
        val cursorParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START }
        windowManager.addView(cursorView, cursorParams)
        buildPill()
        windowsAdded = true
        applySurface()
    }

    private fun removeWindows() {
        if (!windowsAdded) return
        runCatching { windowManager.removeView(container) }
        runCatching { windowManager.removeView(cursorView) }
        pillView?.let { runCatching { windowManager.removeView(it) } }
        reviewView?.let { runCatching { windowManager.removeView(it) } }
        pillView = null
        reviewView = null
        windowsAdded = false
    }

    private fun buildViews() {
        iconView = BrandIconView(this).apply {
            contentDescription = "LETSDIVE floating assistant. Tap to expand, drag to move."
            setOnTouchListener(DragTouchListener())
        }
        panelStatus = TextView(this).apply { textSize = 13f; setTextColor(INK) }
        panelTask = TextView(this).apply { textSize = 14f; setTextColor(INK) }
        pauseButton = panelButton("Pause") {
            scope.launch { settingsRepository.setFloatingPaused(!settings.floatingPaused) }
        }
        panelView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.rgb(0xF7, 0xF5, 0xF0))
                setStroke(dp(1), Color.rgb(0xD8, 0xD2, 0xC6))
            }
            setPadding(dp(14), dp(12), dp(14), dp(12))
            addView(TextView(context).apply {
                text = getString(R.string.app_name)
                textSize = 15f
                setTextColor(INK)
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            })
            addView(panelStatus)
            addView(panelTask)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(pauseButton)
                addView(panelButton("Open app") { openApp() })
                addView(panelButton("Collapse") {
                    surface = OverlayStateMachine.transition(surface, OverlayEvent.COLLAPSE)
                    applySurface()
                })
            })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(panelButton("Demo sequence") { playDemoSequence() })
                addView(panelButton("Freehand draw") { playDemoCursor(CursorPrimitive.FREEHAND_DRAW) })
            })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(panelButton("Control pill") { togglePill() })
                addView(panelButton("Test cursor (demo)") { playDemoCursor(CursorPrimitive.TAP_PULSE) })
                addView(panelButton("Stop") {
                    surface = OverlayStateMachine.transition(surface, OverlayEvent.STOP)
                    scope.launch { settingsRepository.setFloatingEnabled(false) }
                    stopSelf()
                })
            })
            visibility = View.GONE
        }
        container = FrameLayout(this).apply {
            addView(iconView)
            addView(panelView)
        }
    }

    private fun panelButton(label: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 13f
            minHeight = dp(48)
            contentDescription = label
            setOnClickListener { onClick() }
        }

    /** Apply surface + settings to the window. Local and immediate (§5.1).
     *  Panel copy is English-only in this phase (i18n is a later pass). */
    @SuppressLint("SetTextI18n")
    private fun applySurface() {
        if (!windowsAdded) return
        val params = windowParams ?: return
        val expanded = surface == OverlaySurface.EXPANDED
        iconView.visibility = if (expanded) View.GONE else View.VISIBLE
        panelView.visibility = if (expanded) View.VISIBLE else View.GONE
        iconView.paused = surface == OverlaySurface.PAUSED_ICON || settings.floatingPaused
        iconView.alpha = OverlayGeometry.clampOpacity(settings.iconOpacity)
        panelStatus.text = when {
            settings.floatingPaused -> "Paused — global pause is on."
            !OverlayPermission.canDraw(this) -> "Overlay permission needed."
            else -> "Ready. Silent mode ${if (settings.silentMode) "on" else "off"} · Zero-Spend ${if (settings.zeroSpendEnabled) "on" else "off"}"
        }
        panelTask.text = latestTaskText
        pauseButton.text = if (settings.floatingPaused) "Resume" else "Pause"

        if (expanded) {
            params.width = dp(292)
            params.height = WindowManager.LayoutParams.WRAP_CONTENT
        } else {
            val sizePx = dp(OverlayGeometry.clampIconDp(settings.iconSizeDp))
            params.width = sizePx
            params.height = sizePx
        }
        placeWindow(dock = !expanded)
        runCatching { windowManager.updateViewLayout(container, params) }
    }

    private fun screenSize(): Pair<Int, Int> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val metrics = resources.displayMetrics
            metrics.widthPixels to metrics.heightPixels
        }

    private fun placeWindow(dock: Boolean) {
        val params = windowParams ?: return
        val (screenW, screenH) = screenSize()
        val width = if (params.width > 0) params.width else dp(48)
        val height = if (params.height > 0) params.height else dp(48)
        if (dock) {
            params.x = OverlayGeometry.dockedX(position.edge, screenW, width, dp(8))
        } else {
            params.x = OverlayGeometry.clampCoordinate(params.x, screenW, width)
        }
        params.y = OverlayGeometry.yFromFraction(position.yFraction, screenH, height)
    }

    private inner class DragTouchListener : View.OnTouchListener {
        private var downRawX = 0f
        private var downRawY = 0f
        private var startX = 0
        private var startY = 0
        private var dragging = false
        private val slop = ViewConfiguration.get(this@FloatingAssistantService).scaledTouchSlop.toFloat()

        override fun onTouch(view: View, event: MotionEvent): Boolean {
            val params = windowParams ?: return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dockAnimator?.cancel()
                    downRawX = event.rawX; downRawY = event.rawY
                    startX = params.x; startY = params.y
                    dragging = false
                    view.alpha = 1f
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!dragging && OverlayGeometry.isDrag(dx, dy, slop)) dragging = true
                    if (dragging) {
                        val (screenW, screenH) = screenSize()
                        params.x = OverlayGeometry.clampCoordinate(
                            startX + dx.toInt(), screenW, params.width,
                        )
                        params.y = OverlayGeometry.clampCoordinate(
                            startY + dy.toInt(), screenH, params.height,
                        )
                        runCatching { windowManager.updateViewLayout(container, params) }
                    }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    iconView.alpha = OverlayGeometry.clampOpacity(settings.iconOpacity)
                    if (dragging && event.actionMasked == MotionEvent.ACTION_UP) {
                        dockOnRelease(params)
                    } else if (!dragging && event.actionMasked == MotionEvent.ACTION_UP) {
                        view.performClick()
                        surface = OverlayStateMachine.transition(surface, OverlayEvent.TAP_ICON)
                        applySurface()
                    } else {
                        placeWindow(dock = true)
                        runCatching { windowManager.updateViewLayout(container, params) }
                    }
                    dragging = false
                    return true
                }
            }
            return false
        }
    }

    private fun dockOnRelease(params: WindowManager.LayoutParams) {
        val (screenW, screenH) = screenSize()
        val edge = OverlayGeometry.dockEdge(params.x + params.width / 2f, screenW)
        position = OverlayPosition(
            edge,
            OverlayGeometry.yFraction(params.y, screenH, params.height),
        )
        scope.launch {
            settingsRepository.setOverlayPosition(position.edge.name, position.yFraction)
        }
        val targetX = OverlayGeometry.dockedX(edge, screenW, params.width, dp(8))
        if (settings.reducedMotion || params.x == targetX) {
            params.x = targetX
            runCatching { windowManager.updateViewLayout(container, params) }
            return
        }
        // Gentle settle to the edge, interruptible by the next touch (§3.3).
        dockAnimator = ValueAnimator.ofInt(params.x, targetX).apply {
            duration = 200L
            addUpdateListener { animator ->
                params.x = animator.animatedValue as Int
                runCatching { windowManager.updateViewLayout(container, params) }
            }
            start()
        }
    }

    private fun playDemoCursor(primitive: CursorPrimitive) {
        if (!demoAllowed()) return
        // Demo only: labelled in the UI and on the overlay itself. This is
        // not an automation action and touches nothing in other apps.
        cursorView?.play(primitive, settings.reducedMotion)
    }

    // ---- agent hooks, control pill, review card ---------------------------

    private fun registerAgentHooks() {
        AgentRunner.visualiseHook = { primitive, target, label ->
            handler.post {
                ensureWindows()
                cursorView?.play(primitive, settings.reducedMotion, target, label, demo = false)
            }
        }
        AgentRunner.captionHook = { text ->
            handler.post {
                if (windowsAdded) cursorView?.setCaption(text)
            }
        }
        AgentRunner.pillHook = { show ->
            handler.post { if (show) showPill() }
        }
        AgentRunner.reviewHook = { summary, deferred ->
            handler.post { showReviewCard(summary, deferred) }
        }
    }

    private fun playDemoSequence() {
        if (!demoAllowed()) return
        showPill()
        cursorView?.onDemoFinished = { /* pill stays for the owner */ }
        cursorView?.playDemoSequence(settings.reducedMotion)
    }

    private fun demoAllowed(): Boolean {
        if (!OverlayPermission.canDraw(this)) {
            Toast.makeText(this, "Overlay permission is not granted.", Toast.LENGTH_SHORT).show()
            return false
        }
        ensureWindows()
        if (!settings.cursorEnabled) {
            Toast.makeText(this, "Cursor is disabled in LETSDIVE Settings.", Toast.LENGTH_SHORT).show()
            return false
        }
        if (settings.floatingPaused) {
            Toast.makeText(this, "LETSDIVE is paused. Resume to run the demo.", Toast.LENGTH_SHORT).show()
            return false
        }
        return true
    }

    private fun buildPill() {
        val input = EditText(this).apply {
            hint = "Ask LETSDIVE…"
            setHintTextColor(Color.rgb(0x9F, 0xB6, 0xC0))
            setTextColor(Color.WHITE)
            textSize = 15f
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_SEND
            background = null
            contentDescription = "Task for LETSDIVE"
            setOnEditorActionListener { view, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEND) {
                    val text = view.text.toString().trim()
                    if (text.isNotEmpty()) {
                        view.text = ""
                        AgentRunner.start(this@FloatingAssistantService, text)
                    }
                    true
                } else {
                    false
                }
            }
        }
        pillMicButton = pillButton("Mic", Color.rgb(0x24, 0x3B, 0x47)) {
            pillState = pillState.toggleMic()
            cursorView?.setCaption(
                if (pillState.micOptedIn) {
                    "Voice is optional and not in this build yet — typing works fully, silently."
                } else {
                    "Mic off. Silent mode: type your task."
                },
            )
            updatePillButtons()
        }
        pillPauseButton = pillButton("Pause", Color.rgb(0x24, 0x3B, 0x47)) {
            if (AgentRunner.status.value.running) {
                if (pillState.paused) AgentRunner.resume() else AgentRunner.pause()
                pillState = pillState.togglePause()
            } else {
                scope.launch { settingsRepository.setFloatingPaused(!settings.floatingPaused) }
            }
            updatePillButtons()
        }
        val stopButton = pillButton("Stop", Color.rgb(0xB3, 0x26, 0x1E)) {
            AgentRunner.stop()
            cursorView?.setCaption("Stopping…")
        }
        val dragHandle = TextView(this).apply {
            text = "≡"
            textSize = 18f
            setTextColor(Color.rgb(0x9F, 0xB6, 0xC0))
            contentDescription = "Drag to move the control pill"
            setPadding(dp(8), dp(10), dp(4), dp(10))
            setOnTouchListener(PillDragListener())
        }
        pillView = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(28).toFloat()
                setColor(Color.argb(242, 0x10, 0x22, 0x2B))
                setStroke(dp(1), Color.rgb(0x2E, 0x46, 0x53))
            }
            setPadding(dp(6), dp(6), dp(6), dp(6))
            addView(dragHandle)
            addView(pillMicButton)
            addView(input, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(pillPauseButton)
            addView(stopButton)
            visibility = View.GONE
        }
        val (screenW, _) = screenSize()
        pillParams = WindowManager.LayoutParams(
            screenW - dp(24), WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(20)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        windowManager.addView(pillView, pillParams)
    }

    private fun pillButton(label: String, bg: Int, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 13f
            setTextColor(Color.WHITE)
            minHeight = dp(44)
            minWidth = dp(56)
            background = GradientDrawable().apply {
                cornerRadius = dp(22).toFloat()
                setColor(bg)
            }
            contentDescription = label
            setOnClickListener { onClick() }
        }

    private fun updatePillButtons() {
        pillMicButton?.text = if (pillState.micOptedIn) "Mic on" else "Mic"
        pillPauseButton?.text = if (pillState.paused) "Resume" else "Pause"
    }

    private fun showPill() {
        ensureWindows()
        pillState = pillState.show()
        pillView?.visibility = View.VISIBLE
        if (!AgentRunner.status.value.running) {
            cursorView?.setCaption("How can I help?")
        }
    }

    private fun togglePill() {
        if (!OverlayPermission.canDraw(this)) {
            Toast.makeText(this, "Overlay permission is not granted.", Toast.LENGTH_SHORT).show()
            return
        }
        ensureWindows()
        if (pillState.visible) {
            pillState = pillState.hide()
            pillView?.visibility = View.GONE
            cursorView?.setCaption(null)
        } else {
            showPill()
        }
    }

    private inner class PillDragListener : View.OnTouchListener {
        private var downY = 0f
        private var startY = 0
        override fun onTouch(view: View, event: MotionEvent): Boolean {
            val params = pillParams ?: return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = event.rawY
                    startY = params.y
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    // Gravity is BOTTOM: dragging up increases y offset.
                    params.y = (startY + (downY - event.rawY).toInt())
                        .coerceIn(dp(8), screenSize().second / 2)
                    runCatching { windowManager.updateViewLayout(pillView, params) }
                    return true
                }
            }
            return false
        }
    }

    /** Exact-content review card: Approve / Edit / Stop. */
    private fun showReviewCard(summary: String, deferred: CompletableDeferred<ReviewDecision>) {
        ensureWindows()
        reviewView?.let { runCatching { windowManager.removeView(it) } }
        val editField = EditText(this).apply {
            hint = "Edited text"
            setTextColor(INK)
            textSize = 15f
            visibility = View.GONE
            contentDescription = "Edit the exact text before approving"
        }
        fun finish(decision: ReviewDecision) {
            reviewView?.let { runCatching { windowManager.removeView(it) } }
            reviewView = null
            if (!deferred.isCompleted) deferred.complete(decision)
        }
        reviewView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(Color.rgb(0xF7, 0xF5, 0xF0))
                setStroke(dp(1), Color.rgb(0xD8, 0xD2, 0xC6))
            }
            setPadding(dp(18), dp(16), dp(18), dp(16))
            addView(TextView(context).apply {
                text = "Review before this goes out"
                textSize = 17f
                setTextColor(INK)
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            })
            addView(TextView(context).apply {
                text = summary
                textSize = 14f
                setTextColor(INK)
                setPadding(0, dp(8), 0, dp(8))
            })
            addView(editField)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(panelButton("Approve") { finish(ReviewDecision.Approved) })
                addView(panelButton("Edit") {
                    if (editField.visibility == View.GONE) {
                        editField.visibility = View.VISIBLE
                    } else {
                        val edited = editField.text.toString().trim()
                        if (edited.isNotEmpty()) finish(ReviewDecision.Edited(edited))
                    }
                })
                addView(panelButton("Stop") { finish(ReviewDecision.Stopped) })
            })
        }
        val params = WindowManager.LayoutParams(
            dp(320), WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.CENTER
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        windowManager.addView(reviewView, params)
    }

    private fun openApp() {
        surface = OverlayStateMachine.transition(surface, OverlayEvent.OPEN_APP)
        applySurface()
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
    }

    // ---- notification ------------------------------------------------------

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Floating assistant",
                NotificationManager.IMPORTANCE_LOW,
            ).apply { description = "Shows while the LETSDIVE floating icon is on screen." },
        )
    }

    private fun servicePendingIntent(action: String, requestCode: Int): PendingIntent =
        PendingIntent.getService(
            this, requestCode,
            Intent(this, FloatingAssistantService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 10,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val paused = settings.floatingPaused
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(if (paused) "LETSDIVE paused" else "LETSDIVE floating assistant on")
            .setContentText(latestTaskText)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(
                0, if (paused) "Resume" else "Pause",
                servicePendingIntent(if (paused) ACTION_RESUME else ACTION_PAUSE, 11),
            )
            .addAction(0, "Stop", servicePendingIntent(ACTION_STOP, 12))
            .build()
    }

    private fun startForegroundWithNotification() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification() {
        if (!isRunning) return
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification())
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    /** Tiny brand icon: ink disc, teal route mark, paused bars when paused. */
    class BrandIconView(context: Context) : View(context) {
        var paused: Boolean = false
            set(value) {
                field = value
                contentDescription = if (value) {
                    "LETSDIVE floating assistant, paused. Tap to expand, drag to move."
                } else {
                    "LETSDIVE floating assistant. Tap to expand, drag to move."
                }
                invalidate()
            }

        private val discPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = INK
        }
        private val routePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            color = TEAL_BRIGHT
        }
        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = TEAL_BRIGHT
        }
        private val reusablePath = Path()
        private val pausePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.rgb(0xF2, 0xB8, 0x35) // amber paused marker, paired with text elsewhere
        }

        init {
            isClickable = true
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            canvas.drawCircle(w / 2, h / 2, minOf(w, h) / 2f - 1f, discPaint)
            val stroke = w * 0.09f
            routePaint.strokeWidth = stroke
            reusablePath.reset()
            reusablePath.moveTo(w * 0.30f, h * 0.32f)
            reusablePath.lineTo(w * 0.52f, h * 0.32f)
            reusablePath.cubicTo(w * 0.68f, h * 0.32f, w * 0.68f, h * 0.46f, w * 0.68f, h * 0.58f)
            canvas.drawPath(reusablePath, routePaint)
            canvas.drawCircle(w * 0.30f, h * 0.32f, stroke * 0.62f, dotPaint)
            canvas.drawCircle(w * 0.68f, h * 0.72f, w * 0.10f, routePaint)
            if (paused) {
                val barW = w * 0.07f
                val barH = h * 0.24f
                val top = h - barH - h * 0.10f
                canvas.drawRect(w * 0.16f, top, w * 0.16f + barW, top + barH, pausePaint)
                canvas.drawRect(w * 0.28f, top, w * 0.28f + barW, top + barH, pausePaint)
            }
        }

        override fun performClick(): Boolean {
            super.performClick()
            return true
        }
    }

    companion object {
        private const val CHANNEL_ID = "floating_assistant"
        private const val NOTIFICATION_ID = 2001
        private const val PERMISSION_CHECK_MS = 3_000L
        private val INK = Color.rgb(0x10, 0x22, 0x2B)
        private val TEAL_BRIGHT = Color.rgb(0x35, 0xB6, 0xC2)

        const val ACTION_SHOW = "app.letsdive.action.SHOW_FLOATING"
        const val ACTION_PAUSE = "app.letsdive.action.PAUSE_FLOATING"
        const val ACTION_RESUME = "app.letsdive.action.RESUME_FLOATING"
        const val ACTION_STOP = "app.letsdive.action.STOP_FLOATING"
        const val ACTION_DEMO_CURSOR = "app.letsdive.action.DEMO_CURSOR"
        const val ACTION_DEMO_SEQUENCE = "app.letsdive.action.DEMO_SEQUENCE"
        const val ACTION_TOGGLE_PILL = "app.letsdive.action.TOGGLE_PILL"
        const val EXTRA_PRIMITIVE = "primitive"

        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, FloatingAssistantService::class.java).setAction(ACTION_SHOW),
            )
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, FloatingAssistantService::class.java))
        }

        fun demoSequence(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, FloatingAssistantService::class.java)
                    .setAction(ACTION_DEMO_SEQUENCE),
            )
        }

        fun togglePill(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, FloatingAssistantService::class.java)
                    .setAction(ACTION_TOGGLE_PILL),
            )
        }

        fun demoCursor(context: Context, primitive: CursorPrimitive) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, FloatingAssistantService::class.java)
                    .setAction(ACTION_DEMO_CURSOR)
                    .putExtra(EXTRA_PRIMITIVE, primitive.name),
            )
        }
    }
}
