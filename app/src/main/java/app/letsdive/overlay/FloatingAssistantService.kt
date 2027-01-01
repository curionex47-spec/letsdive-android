package app.letsdive.overlay

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.ActivityManager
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
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.letsdive.MainActivity
import app.letsdive.R
import app.letsdive.agent.AgentRunner
import app.letsdive.core.agent.AgentState
import app.letsdive.core.agent.ReviewDecision
import app.letsdive.core.agent.CommandMode
import app.letsdive.core.agent.CommandRoute
import app.letsdive.core.overlay.CapsuleConfig
import app.letsdive.core.overlay.CapsuleShortcut
import app.letsdive.core.overlay.CursorPrimitive
import app.letsdive.core.overlay.PillState
import app.letsdive.core.overlay.Pt
import app.letsdive.core.ui.PillRunState
import app.letsdive.core.ui.PillStopMachine
import app.letsdive.data.AppSettings
import app.letsdive.data.LetsdiveDatabase
import app.letsdive.data.SettingsRepository
import app.letsdive.data.TaskRepository
import app.letsdive.domain.AttachmentRef
import app.letsdive.core.ui.PillStopEffects
import app.letsdive.voice.VoiceController
import app.letsdive.core.ui.ConversationalDispatch
import app.letsdive.core.voice.VoiceEndpointing
import app.letsdive.voice.ListeningSession
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Phase 10 overlay: the control pill is the ONLY surface (floating icon
 * and white popup removed at owner's request). Compact glass pill —
 * status dot, Ask, mic, pause/resume, stop — draggable, position
 * remembered. Ask opens a glass composer (write + attach anything +
 * send). AI speech rides the cursor as a talking bubble
 * (CursorOverlayView). Stop always lands: agent cancelled, bubble
 * cleared, pill state settled via PillStopMachine.
 */
class FloatingAssistantService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var settingsRepository: SettingsRepository
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val handler = Handler(Looper.getMainLooper())

    private var settings = AppSettings()
    private var pausedBySettingsSwitch = false
    private var cursorView: CursorOverlayView? = null
    private var pillView: LinearLayout? = null
    private var pillParams: WindowManager.LayoutParams? = null
    private var pillState = PillState()
    private var runState: PillRunState = PillRunState.IDLE
    private var statusDot: View? = null
    private var pauseIcon: PillIconView? = null
    private var micIcon: PillIconView? = null
    private var modeLabel: TextView? = null
    private var listening: Boolean = false
    /** Commands spoken/typed while busy; stop jumps the queue. */
    private val commandQueue = VoiceEndpointing.CommandQueue()
    private var composerView: LinearLayout? = null
    private var scrimView: View? = null
    private var pillVisible: Boolean = false
    private var voice: VoiceController? = null
    private var composerInput: EditText? = null
    private var attachLabel: TextView? = null
    private var composerTalkChip: TextView? = null
    private var composerSendChip: TextView? = null
    private var pendingAttachments: List<AttachmentRef> = emptyList()
    private var reviewView: LinearLayout? = null
    private var arcView: android.widget.FrameLayout? = null
    private var composerTitle: TextView? = null
    /** Composer is asking about the screen underneath (capsule arc). */
    private var askScreenMode: Boolean = false
    private var statusPulse: ObjectAnimator? = null
    private var pillAnimator: ValueAnimator? = null
    private var windowsAdded = false
    private var pillPassThroughRestore: Runnable? = null
    private var latestTaskText: String = "Ready"

    private val permissionWatch = object : Runnable {
        override fun run() {
            if (!OverlayPermission.canDraw(this@FloatingAssistantService)) {
                stopFloating()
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
        createNotificationChannel()
        ControlModeController.onChanged = {
            handler.post {
                cursorView?.setSeamlessCaptionMode(
                    ControlModeController.effective ==
                        app.letsdive.core.control.ControlMode.NO_CURSOR,
                )
                updatePillUi()
            }
        }
        observeState()
        registerAgentHooks()
        app.letsdive.agent.AutoResumeManager.trigger(
            applicationContext,
            app.letsdive.agent.AutoResumeManager.Trigger.OVERLAY_START,
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundWithNotification()
        when (intent?.action) {
            ACTION_STOP -> {
                ensureWindows()
                stopTask()
                updateNotification()
                return START_STICKY
            }
            ACTION_PAUSE -> pauseAgent()
            ACTION_RESUME -> resumeAgent()
            ACTION_DEMO_SEQUENCE -> playDemoSequence()
            ACTION_TOGGLE_PILL -> togglePill()
            ACTION_DEMO_CURSOR -> playDemoCursor(
                intent.getStringExtra(EXTRA_PRIMITIVE)
                    ?.let { runCatching { CursorPrimitive.valueOf(it) }.getOrNull() }
                    ?: CursorPrimitive.TAP_PULSE,
            )
            else -> Unit
        }
        if (!OverlayPermission.canDraw(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        ensureWindows()
        showPill()
        handler.removeCallbacks(permissionWatch)
        handler.postDelayed(permissionWatch, PERMISSION_CHECK_MS)
        setRunning(true)
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (windowsAdded) placePill()
    }

    override fun onDestroy() {
        setRunning(false)
        AgentRunner.visualiseHook = null
        AgentRunner.captionHook = null
        AgentRunner.reviewHook = null
        AgentRunner.pillHook = null
        handler.removeCallbacks(permissionWatch)
        removeWindows()
        scope.cancel()
        super.onDestroy()
    }

    /** One unified stop: agent + bubble + pill + service + setting. */
    private fun stopFloating() {
        ControlModeController.resetToPreferred()
        AgentRunner.stop()
        runState = PillStopMachine.onStopped(runState)
        cursorView?.stop()
        hideComposer()
        scope.launch { settingsRepository.setFloatingEnabled(false) }
        stopSelf()
    }

    private fun observeState() {
        scope.launch {
            settingsRepository.settings.collectLatest { updated ->
                val wasPaused = settings.floatingPaused
                settings = updated
                // "Pause everything" (Settings) must actually pause:
                // agent holds, cursor/bubble clear. Unpausing resumes
                // only a task this switch paused.
                if (updated.floatingPaused && !wasPaused) {
                    pausedBySettingsSwitch = AgentRunner.isRunning
                    if (pausedBySettingsSwitch) AgentRunner.pause()
                    cursorView?.stop()
                } else if (!updated.floatingPaused && wasPaused &&
                    pausedBySettingsSwitch
                ) {
                    pausedBySettingsSwitch = false
                    AgentRunner.resume()
                }
                if (!updated.captionEnabled) cursorView?.setCaption(null)
                // v1.7.0: remembered control mode + helper opt-in.
                ControlModeController.syncPreferred(
                    app.letsdive.core.control.ControlMode
                        .fromStored(updated.controlMode),
                )
                app.letsdive.helper.ShizukuHelper
                    .configure(updated.shizukuHelperEnabled)
                cursorView?.setSeamlessCaptionMode(
                    ControlModeController.effective ==
                        app.letsdive.core.control.ControlMode.NO_CURSOR,
                )
                updatePillUi()
                if (!updated.floatingEnabled && windowsAdded && pillVisible) {
                    // Pill off (incl. pill Stop): hide pill, keep the
                    // bring-back notification. Explicit service stop is
                    // FloatingAssistantService.stop() from Settings.
                    hidePill()
                }
                if (windowsAdded) updateNotification()
            }
        }
        scope.launch {
            AgentRunner.status.collectLatest { status ->
                latestTaskText = status.message
                runState = when {
                    status.running && status.state == AgentState.PAUSED ->
                        PillRunState.PAUSED
                    status.running -> PillRunState.RUNNING
                    status.state == AgentState.STOPPED -> PillRunState.STOPPED
                    else -> PillRunState.IDLE
                }
                updatePillUi()
                if (windowsAdded) updateNotification()
                if (!status.running) drainCommandQueue()
            }
        }
    }

    private fun drainCommandQueue() {
        if (AgentRunner.isRunning) return
        val next = commandQueue.poll() ?: return
        handler.post { dispatchCommand(next) }
    }

    // ---- windows -----------------------------------------------------------

    private fun ensureWindows() {
        if (windowsAdded) return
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
    }

    private fun removeWindows() {
        if (!windowsAdded) return
        voice?.shutdown(); voice = null
        runCatching { windowManager.removeView(cursorView) }
        scrimView?.let { runCatching { windowManager.removeView(it) } }
        scrimView = null
        pillView?.let { runCatching { windowManager.removeView(it) } }
        composerView?.let { runCatching { windowManager.removeView(it) } }
        reviewView?.let { runCatching { windowManager.removeView(it) } }
        arcView?.let { runCatching { windowManager.removeView(it) } }
        statusPulse?.cancel(); statusPulse = null
        pillAnimator?.cancel(); pillAnimator = null
        pillView = null
        arcView = null
        composerView = null
        reviewView = null
        windowsAdded = false
    }

    private fun screenSize(): Pair<Int, Int> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val metrics = resources.displayMetrics
            metrics.widthPixels to metrics.heightPixels
        }

    // ---- control pill --------------------------------------------------------

    /**
     * Frosted glass over other apps. The fill is translucent charcoal
     * with a top sheen; where Android 12+ cross-window blur is
     * available the window also blurs what is behind it (real frost).
     * Static fallback — older Android, blur disabled by the device /
     * battery saver, or a low-RAM phone — raises the fill alpha so
     * text contrast never depends on the app underneath.
     */
    private val lowRamDevice: Boolean by lazy {
        getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
    }

    private fun blurBehindAvailable(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !lowRamDevice &&
            runCatching { windowManager.isCrossWindowBlurEnabled }
                .getOrDefault(false)

    private fun glassBg(radiusDp: Int, alpha: Int = 205): GradientDrawable {
        val effectiveAlpha = if (blurBehindAvailable()) alpha
        else maxOf(alpha, 238)
        return GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.argb(effectiveAlpha, 0x22, 0x2A, 0x31),
                Color.argb(effectiveAlpha, 0x0E, 0x12, 0x16),
            ),
        ).apply {
            cornerRadius = dp(radiusDp).toFloat()
            setStroke(dp(1), Color.argb(52, 255, 255, 255))
        }
    }

    /** Ask Android to blur behind this overlay window (API 31+). */
    private fun applyBlurBehind(
        params: WindowManager.LayoutParams,
        radiusDp: Int = 28,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            blurBehindAvailable()
        ) {
            params.flags = params.flags or
                WindowManager.LayoutParams.FLAG_BLUR_BEHIND
            params.blurBehindRadius = dp(radiusDp)
        }
    }

    /**
     * Springy entrance for floating surfaces: rise + fade + slight
     * scale with a soft overshoot. Instant under reduced motion.
     * Animates view properties only — no layout, no redraw storms.
     */
    private fun animateIn(view: View, riseDp: Int = 14) {
        if (settings.reducedMotion) {
            view.alpha = 1f; view.translationY = 0f
            view.scaleX = 1f; view.scaleY = 1f
            return
        }
        view.alpha = 0f
        view.translationY = dp(riseDp).toFloat()
        view.scaleX = 0.96f; view.scaleY = 0.96f
        view.animate()
            .alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
            .setDuration(300)
            .setInterpolator(OvershootInterpolator(0.85f))
            .start()
    }

    private fun animateOut(view: View, end: () -> Unit) {
        if (settings.reducedMotion) { end(); return }
        view.animate()
            .alpha(0f).translationY(dp(8).toFloat())
            .scaleX(0.97f).scaleY(0.97f)
            .setDuration(160)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction(end)
            .start()
    }

    private fun buildPill() {
        statusDot = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(0x34, 0xD3, 0x99))
            }
            contentDescription = "LETSDIVE status"
        }
        val askButton = PillIconView(this, PillIconView.Kind.ASK).apply {
            contentDescription = "Ask LETSDIVE"
            setOnClickListener { toggleComposer() }
        }
        micIcon = PillIconView(this, PillIconView.Kind.MIC).apply {
            contentDescription =
                "Talk to LETSDIVE — tap once, listening stays open"
            setOnClickListener { toggleVoice() }
        }
        pauseIcon = PillIconView(this, PillIconView.Kind.PAUSE).apply {
            contentDescription = "Pause or resume"
            setOnClickListener {
                if (runState == PillRunState.PAUSED) resumeAgent() else pauseAgent()
            }
        }
        val stopButton = PillIconView(this, PillIconView.Kind.STOP).apply {
            contentDescription = "Stop task"
            setOnClickListener { stopTask() }
        }
        pillView = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = glassBg(28)
            setPadding(dp(12), dp(4), dp(8), dp(4))
            elevation = dp(10).toFloat()
            addView(
                statusDot,
                LinearLayout.LayoutParams(dp(9), dp(9)).apply {
                    marginEnd = dp(8)
                },
            )
            modeLabel = TextView(this@FloatingAssistantService).apply {
                text = "Cmd · " + ControlModeController.pillLabel()
                setTextColor(Color.rgb(0xC3, 0xCD, 0xD4))
                textSize = 12f
                gravity = Gravity.CENTER
                // Tapping the mode word opens the capsule arc of
                // shortcuts. Full 48dp target, simple words.
                contentDescription = "More shortcuts"
                minHeight = dp(48)
                minWidth = dp(48)
                setPadding(dp(4), 0, dp(6), 0)
                setOnClickListener { toggleArc() }
            }
            addView(
                modeLabel,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    dp(48),
                ),
            )
            addView(askButton, LinearLayout.LayoutParams(dp(48), dp(48)))
            addView(micIcon, LinearLayout.LayoutParams(dp(48), dp(48)))
            addView(pauseIcon, LinearLayout.LayoutParams(dp(48), dp(48)))
            addView(stopButton, LinearLayout.LayoutParams(dp(48), dp(48)))
            visibility = View.GONE
            setOnTouchListener(PillDragListener())
        }
        pillParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START }
        applyBlurBehind(pillParams!!, radiusDp = 32)
        windowManager.addView(pillView, pillParams)
        placePill()
    }

    private fun placePill() {
        val params = pillParams ?: return
        val (screenW, screenH) = screenSize()
        val pillW = dp(300)
        val pillH = dp(56)
        params.x = ((screenW - pillW) * settings.pillXFraction).toInt()
            .coerceIn(dp(8), (screenW - pillW - dp(8)).coerceAtLeast(dp(8)))
        params.y = ((screenH - pillH) * settings.pillYFraction).toInt()
            .coerceIn(dp(24), (screenH - pillH - dp(24)).coerceAtLeast(dp(24)))
        pillView?.let { runCatching { windowManager.updateViewLayout(it, params) } }
    }

    private fun updatePillUi() {
        val color = when (runState) {
            PillRunState.RUNNING -> Color.rgb(0x34, 0xD3, 0x99)
            PillRunState.PAUSED -> Color.rgb(0xF5, 0x9E, 0x0B)
            PillRunState.STOPPING -> Color.rgb(0xF5, 0x9E, 0x0B)
            PillRunState.STOPPED, PillRunState.IDLE -> Color.rgb(0x94, 0xA3, 0xB8)
        }
        (statusDot?.background as? GradientDrawable)?.setColor(color)
        pauseIcon?.kind =
            if (runState == PillRunState.PAUSED) PillIconView.Kind.PLAY
            else PillIconView.Kind.PAUSE
        pauseIcon?.invalidate()
        micIcon?.active = listening
        micIcon?.contentDescription = if (listening) {
            "Listening — tap to stop listening"
        } else {
            "Talk to LETSDIVE — tap once, listening stays open"
        }
        micIcon?.invalidate()
        modeLabel?.text = "Cmd · " + ControlModeController.pillLabel()
        composerTalkChip?.text =
            if (listening) "● Listening — tap to stop" else "Talk"
        // Breathing status dot while the AI is working/listening.
        // One small property animator; cancelled the moment it is
        // idle, and never started under reduced motion.
        val live = runState == PillRunState.RUNNING || listening
        if (live && !settings.reducedMotion && statusPulse == null) {
            statusDot?.let { dot ->
                statusPulse = ObjectAnimator.ofFloat(dot, "alpha", 1f, 0.45f)
                    .apply {
                        duration = 820
                        repeatMode = ValueAnimator.REVERSE
                        repeatCount = ValueAnimator.INFINITE
                        interpolator = DecelerateInterpolator()
                        start()
                    }
            }
        } else if ((!live || settings.reducedMotion) && statusPulse != null) {
            statusPulse?.cancel(); statusPulse = null
            statusDot?.alpha = 1f
        }
    }

    private fun showPill() {
        ensureWindows()
        pillState = pillState.show()
        pillVisible = true
        pillView?.visibility = View.VISIBLE
        pillView?.let { animateIn(it, riseDp = 10) }
        scope.launch { settingsRepository.setFloatingEnabled(true) }
        updatePillUi()
        updateNotification()
    }

    private fun hidePill() {
        pillState = pillState.hide()
        pillVisible = false
        hideArc()
        pillView?.let { view ->
            animateOut(view) { view.visibility = View.GONE }
        }
        hideComposer()
        updateNotification()
    }

    /**
     * One command, whole: dispatch now, queue while busy, stop at
     * once, corrections amend. Replies are bubble text only — no
     * voice replies, no modes (Phase 13).
     */
    private fun dispatchCommand(
        text: String,
        attachments: List<AttachmentRef> = emptyList(),
    ) {
        // Command mode: route locally first (measured). Control
        // words act instantly with no model wait.
        val decision = CommandMode.routeTimed(text, AgentRunner.isRunning)
        if (decision.route == CommandRoute.LOCAL_CONTROL) {
            val t = text.trim().lowercase().trimEnd('.', '!')
            when (t) {
                "pause" -> pauseAgent()
                "resume", "continue" -> resumeAgent()
                "progress", "status", "what are you doing" ->
                    cursorView?.setCaption(
                        if (AgentRunner.isRunning) latestTaskText
                        else "Nothing running right now.",
                    )
                else -> { commandQueue.clear(); stopTask() }
            }
            if (decision.reply.isNotBlank()) {
                cursorView?.setCaption(
                    decision.reply + " (" + decision.timingLine() + ")",
                )
            }
            updatePillUi()
            return
        }
        val plan = ConversationalDispatch.plan(text, AgentRunner.isRunning)
        when {
            plan.stopRequested -> {
                commandQueue.clear()
                stopTask()
            }
            plan.amendment != null -> {
                AgentRunner.amend(plan.amendment)
                cursorView?.setCaption(plan.reply)
            }
            plan.dispatchTask != null -> {
                // The composer scrim is a full-screen touchable
                // window; it must never stay up while the agent taps
                // the app underneath (it would eat the gesture).
                hideComposer()
                if (AgentRunner.isRunning) {
                    // Busy: queue it; listening stays open meanwhile.
                    commandQueue.offer(plan.dispatchTask)
                    cursorView?.setCaption(
                        "Queued — I'll do that next: " +
                            plan.dispatchTask.take(60),
                    )
                    return
                }
                cursorView?.setCaption(plan.reply)
                val sessionId = ListeningSession.currentSessionId()
                ListeningSession.noteCommand()
                scope.launch {
                    val taskId = runCatching {
                        TaskRepository(
                            LetsdiveDatabase.get(applicationContext)
                                .taskDao(),
                        ).createTask(
                            title = plan.dispatchTask.take(80),
                            objective = plan.dispatchTask,
                            attachments = attachments,
                            sessionId = sessionId,
                        )
                    }.getOrNull()
                    AgentRunner.start(
                        applicationContext, plan.dispatchTask,
                        taskId, attachments,
                    )
                }
            }
            plan.reply.isNotBlank() -> {
                cursorView?.setCaption(plan.reply)
                handler.postDelayed({ cursorView?.setCaption(null) }, 4200)
            }
            else -> {
                cursorView?.setCaption("Thinking…")
                scope.launch {
                    val reply = AgentRunner.chatReply(
                        applicationContext, text,
                    )
                    handler.post {
                        cursorView?.setCaption(reply)
                        handler.postDelayed(
                            { cursorView?.setCaption(null) }, 6000,
                        )
                    }
                }
            }
        }
    }

    /**
     * Mic tap once = listening stays open (Phase 13). Tap again =
     * stop listening. Whole command heard first; partials only show
     * in the bubble and never start work.
     */
    private fun toggleVoice() {
        val controller = voice
            ?: VoiceController(applicationContext).also { voice = it }
        if (listening) {
            controller.stopContinuous()
            listening = false
            ListeningSession.setListening(false)
            updatePillUi()
            cursorView?.setCaption(null)
            return
        }
        if (!controller.hasMicPermission) {
            cursorView?.setCaption(
                "Tap the mic on Home first to allow the microphone",
            )
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return
        }
        val problem = controller.startContinuous(
            onLiveText = { live ->
                handler.post {
                    cursorView?.setCaption(
                        live.ifBlank { "Listening… speak now" },
                    )
                    if (composerView?.visibility == View.VISIBLE &&
                        live.isNotBlank()
                    ) {
                        composerInput?.setText(live)
                        composerInput?.setSelection(live.length)
                    }
                }
            },
            onCommand = { command ->
                handler.post { dispatchCommand(command) }
            },
            onProblem = { problemText ->
                handler.post {
                    cursorView?.setCaption(problemText)
                    handler.postDelayed(
                        { cursorView?.setCaption(null) }, 3600,
                    )
                }
            },
            onStateChange = { active ->
                handler.post {
                    listening = active
                    ListeningSession.setListening(active)
                    updatePillUi()
                    if (active) {
                        cursorView?.setCaption(
                            "Listening… speak now",
                        )
                    }
                }
            },
        )
        if (problem != null) {
            cursorView?.setCaption(problem)
            handler.postDelayed({ cursorView?.setCaption(null) }, 3600)
        }
    }

    private fun togglePill() {
        if (!OverlayPermission.canDraw(this)) {
            Toast.makeText(this, "Allow display over other apps first.", Toast.LENGTH_SHORT)
                .show()
            return
        }
        ensureWindows()
        if (pillState.visible) hidePill() else showPill()
    }

    private inner class PillDragListener : View.OnTouchListener {
        private var downRawX = 0f
        private var downRawY = 0f
        private var startX = 0
        private var startY = 0
        private var dragging = false
        private val slop =
            ViewConfiguration.get(this@FloatingAssistantService).scaledTouchSlop.toFloat()

        override fun onTouch(view: View, event: MotionEvent): Boolean {
            val params = pillParams ?: return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX; downRawY = event.rawY
                    startX = params.x; startY = params.y
                    dragging = false
                    return false // let buttons receive their clicks
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!dragging && abs(dx) + abs(dy) > slop * 1.6f) {
                        dragging = true
                        hideArc()
                    }
                    if (dragging) {
                        val (screenW, screenH) = screenSize()
                        params.x = (startX + dx.toInt())
                            .coerceIn(dp(4), screenW - dp(200))
                        params.y = (startY + dy.toInt())
                            .coerceIn(dp(16), screenH - dp(80))
                        runCatching { windowManager.updateViewLayout(pillView, params) }
                        return true
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) {
                        val (screenW, screenH) = screenSize()
                        // Spring to the nearest edge so the pill never
                        // floats over the middle of the owner's app.
                        val pillW = pillView?.width?.takeIf { it > 0 } ?: dp(300)
                        val targetX = if (params.x + pillW / 2 < screenW / 2) {
                            dp(8)
                        } else {
                            (screenW - pillW - dp(8)).coerceAtLeast(dp(8))
                        }
                        val startX = params.x
                        pillAnimator?.cancel()
                        if (settings.reducedMotion || startX == targetX) {
                            params.x = targetX
                            runCatching {
                                windowManager.updateViewLayout(pillView, params)
                            }
                        } else {
                            pillAnimator = ValueAnimator.ofInt(startX, targetX)
                                .apply {
                                    duration = 340
                                    interpolator = OvershootInterpolator(0.7f)
                                    addUpdateListener { anim ->
                                        params.x = anim.animatedValue as Int
                                        runCatching {
                                            windowManager.updateViewLayout(
                                                pillView, params,
                                            )
                                        }
                                    }
                                    start()
                                }
                        }
                        val xFrac = targetX.toFloat() /
                            (screenW - dp(196)).coerceAtLeast(1)
                        val yFrac = params.y.toFloat() /
                            (screenH - dp(56)).coerceAtLeast(1)
                        scope.launch {
                            settingsRepository.setPillPosition(xFrac, yFrac)
                        }
                        dragging = false
                        return true
                    }
                }
            }
            return false
        }
    }


    // ---- capsule arc ---------------------------------------------------------
    // Tap the mode word on the pill: shortcuts fan out in an arc above
    // the pill with a staggered spring. Every shortcut is a real,
    // existing action in simple words — nothing decorative, nothing
    // that needs data LETSDIVE does not have yet (saved tasks land
    // here when the saved-tasks store exists).
    private fun toggleArc() {
        if (arcView?.visibility == View.VISIBLE) hideArc() else showArc()
    }

    private fun hideArc() {
        arcView?.let { view ->
            if (view.visibility == View.VISIBLE) {
                animateOut(view) { view.visibility = View.GONE }
            }
        }
    }

    private fun showArc() {
        ensureWindows()
        if (arcView == null) buildArc()
        val view = arcView ?: return
        // Sit just above the pill, clamped on screen.
        val params = view.layoutParams as? WindowManager.LayoutParams
        val pill = pillParams
        if (params != null && pill != null) {
            val (screenW, _) = screenSize()
            params.x = (pill.x - dp(30)).coerceIn(
                dp(8), (screenW - dp(320)).coerceAtLeast(dp(8)),
            )
            params.y = (pill.y - dp(118)).coerceAtLeast(dp(24))
            runCatching { windowManager.updateViewLayout(view, params) }
        }
        view.visibility = View.VISIBLE
        // Staggered fan-out: each chip springs from the pill upward.
        if (!settings.reducedMotion) {
            for (i in 0 until view.childCount) {
                val chip = view.getChildAt(i)
                chip.alpha = 0f
                chip.translationY = dp(26).toFloat()
                chip.scaleX = 0.8f; chip.scaleY = 0.8f
                chip.animate()
                    .alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                    .setStartDelay(i * 25L)
                    .setDuration(320)
                    .setInterpolator(OvershootInterpolator(1.15f))
                    .start()
            }
        } else {
            for (i in 0 until view.childCount) {
                view.getChildAt(i).alpha = 1f
            }
        }
    }

    private fun buildArc() {
        val frame = android.widget.FrameLayout(this)
        fun arcChip(
            label: String,
            xDp: Int,
            yDp: Int,
            onClick: () -> Unit,
        ): TextView = TextView(this).apply {
            text = label
            textSize = 13.5f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            contentDescription = label
            background = glassBg(50, alpha = 218)
            elevation = dp(10).toFloat()
            minHeight = dp(48)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setOnClickListener { hideArc(); onClick() }
            layoutParams = android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                dp(48),
            ).apply {
                leftMargin = dp(xDp)
                topMargin = dp(yDp)
            }
        }
        // Single source of truth: shortcut set/order comes from the
        // tested core CapsuleConfig; this service only maps each
        // shortcut to its real action and fan position. Positions
        // are fixed offsets inside a 320x112dp window — cheap, no
        // per-frame layout. SAVED_TASKS joins when its store exists
        // (no fake shortcut); NEW_TASK/OPEN_APP are not defaults.
        val positions = mapOf(
            CapsuleShortcut.ASK_SCREEN to (0 to 58),
            CapsuleShortcut.TALK to (118 to 6),
            CapsuleShortcut.TYPE to (196 to 6),
            CapsuleShortcut.PROGRESS to (96 to 58),
            CapsuleShortcut.HIDE to (216 to 58),
        )
        val labels = mapOf(
            CapsuleShortcut.ASK_SCREEN to "Ask screen",
            CapsuleShortcut.PROGRESS to "Progress",
        )
        for (shortcut in CapsuleConfig.DEFAULT_SHORTCUTS) {
            val (x, y) = positions[shortcut] ?: continue
            val action: () -> Unit = when (shortcut) {
                CapsuleShortcut.ASK_SCREEN -> {
                    { askScreenMode = true; showComposer() }
                }
                CapsuleShortcut.TALK -> { { toggleVoice() } }
                CapsuleShortcut.TYPE -> {
                    { askScreenMode = false; showComposer() }
                }
                CapsuleShortcut.PROGRESS -> {
                    {
                        cursorView?.setCaption(
                            if (AgentRunner.isRunning) latestTaskText
                            else "Nothing running right now.",
                        )
                        handler.postDelayed(
                            { cursorView?.setCaption(null) }, 4200,
                        )
                    }
                }
                CapsuleShortcut.HIDE -> { { hidePill() } }
                else -> continue
            }
            frame.addView(
                arcChip(labels[shortcut] ?: shortcut.plainWords, x, y, action),
            )
        }
        frame.visibility = View.GONE
        arcView = frame
        val params = WindowManager.LayoutParams(
            dp(320), dp(112),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START }
        applyBlurBehind(params, radiusDp = 22)
        windowManager.addView(frame, params)
    }

    // ---- agent control -------------------------------------------------------

    private fun pauseAgent() {
        // Pause keeps the pill on screen (PillStopEffects.onPause).
        if (!pillVisible) showPill()
        AgentRunner.pause()
        runState = PillStopMachine.onPause(runState)
        scope.launch { settingsRepository.setFloatingPaused(true) }
        updatePillUi()
    }

    private fun resumeAgent() {
        AgentRunner.resume()
        runState = PillStopMachine.onResume(runState)
        scope.launch { settingsRepository.setFloatingPaused(false) }
        updatePillUi()
    }

    /**
     * Stop (Phase 11): agent stops, pill is REMOVED, screen-watching
     * stops, bubble/composer close. Bring it back from Home, the
     * notification ("Show pill"), or Settings. Pause keeps the pill.
     */
    private fun stopTask() {
        val effects = PillStopEffects.onStop()
        runState = PillStopMachine.onStop(runState)
        if (effects.stopAgent) AgentRunner.stop()
        runState = PillStopMachine.onStopped(runState)
        voice?.stopContinuous()
        listening = false
        ListeningSession.setListening(false)
        commandQueue.clear()
        if (effects.stopScreenWatching) {
            runCatching {
                app.letsdive.capture.ScreenCaptureController.stop(applicationContext)
            }
        }
        if (effects.clearBubble) cursorView?.stop()
        if (effects.closeComposer) hideComposer()
        scope.launch { settingsRepository.setFloatingEnabled(false) }
        if (effects.removePill) hidePill()
        updatePillUi()
        updateNotification()
    }

    // ---- composer --------------------------------------------------------------

    private fun toggleComposer() {
        if (composerView?.visibility == View.VISIBLE) hideComposer() else showComposer()
    }

    private fun showComposer() {
        ensureWindows()
        if (composerView == null) buildComposer()
        hideArc()
        composerTitle?.text = if (askScreenMode) {
            "Ask about this screen"
        } else {
            "Ask LETSDIVE"
        }
        composerInput?.hint = if (askScreenMode) {
            "What do you want to know about this screen?"
        } else {
            "Ask anything…"
        }
        scrimView?.visibility = View.VISIBLE
        composerTalkChip?.visibility = View.VISIBLE
        composerView?.visibility = View.VISIBLE
        composerView?.let { animateIn(it, riseDp = 22) }
        composerInput?.requestFocus()
        // Ask Android to show the keyboard for the composer.
        composerInput?.post {
            val imm = getSystemService(
                android.view.inputmethod.InputMethodManager::class.java,
            )
            imm?.showSoftInput(
                composerInput,
                android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT,
            )
        }
    }

    private fun hideComposer() {
        composerView?.let { view ->
            if (view.visibility == View.VISIBLE) {
                animateOut(view) { view.visibility = View.GONE }
            }
        }
        scrimView?.visibility = View.GONE
        val imm = getSystemService(
            android.view.inputmethod.InputMethodManager::class.java,
        )
        composerInput?.windowToken?.let { imm?.hideSoftInputFromWindow(it, 0) }
    }

    private fun buildComposer() {
        composerInput = EditText(this).apply {
            hint = "Ask anything…"
            setHintTextColor(Color.argb(160, 255, 255, 255))
            setTextColor(Color.WHITE)
            textSize = 16f
            maxLines = 4
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE
            imeOptions = EditorInfo.IME_ACTION_SEND
            background = null
            contentDescription = "Task for LETSDIVE"
            setPadding(dp(6), dp(8), dp(6), dp(8))
        }
        attachLabel = TextView(this).apply {
            textSize = 12.5f
            setTextColor(Color.argb(200, 255, 255, 255))
            visibility = View.GONE
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(6), 0, dp(6), dp(4))
        }
        fun chip(label: String, gradient: Boolean, onClick: () -> Unit): TextView =
            TextView(this).apply {
                text = label
                textSize = 14f
                setTextColor(Color.WHITE)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                contentDescription = label
                // White acts: the one primary chip is white with dark
            // text; quiet chips are frosted. No purple anywhere.
            if (gradient) setTextColor(Color.rgb(0x07, 0x09, 0x0D))
            background = GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    if (gradient) intArrayOf(
                        Color.WHITE,
                        Color.rgb(0xE8, 0xEE, 0xF1),
                    ) else intArrayOf(
                        Color.argb(52, 255, 255, 255),
                        Color.argb(34, 255, 255, 255),
                    ),
                ).apply {
                    cornerRadius = dp(50).toFloat()
                    setStroke(dp(1), Color.argb(46, 255, 255, 255))
                }
                minHeight = dp(48)
                setPadding(dp(18), dp(12), dp(18), dp(12))
                setOnClickListener { onClick() }
            }
        // Scrim: tap outside closes the composer and eats the tap
        // (never passes through to the app underneath).
        scrimView = View(this).apply {
            setBackgroundColor(Color.argb(70, 0, 0, 0))
            visibility = View.GONE
            contentDescription = "Close composer"
            setOnClickListener { hideComposer() }
        }
        windowManager.addView(
            scrimView,
            WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT,
            ).apply { gravity = Gravity.TOP or Gravity.START },
        )
        val closeButton = TextView(this).apply {
            text = "✕"
            textSize = 18f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            contentDescription = "Close"
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(70, 255, 255, 255))
            }
            setOnClickListener { hideComposer() }
        }
        composerView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glassBg(26, alpha = 218)
            setPadding(dp(16), dp(12), dp(16), dp(14))
            elevation = dp(14).toFloat()
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                composerTitle = TextView(context).apply {
                    text = "Ask LETSDIVE"
                    textSize = 15f
                    setTextColor(Color.WHITE)
                    typeface = Typeface.DEFAULT_BOLD
                }
                addView(composerTitle, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(closeButton, LinearLayout.LayoutParams(dp(48), dp(48)))
            })
            addView(composerInput)
            addView(attachLabel)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                composerTalkChip = chip(
                    if (listening) "● Listening — tap to stop" else "Talk",
                    gradient = false,
                ) { toggleVoice() }
                addView(composerTalkChip)
                addView(View(context), LinearLayout.LayoutParams(dp(10), 1))
                addView(chip("Attach", gradient = false) { pickAttachments() })
                addView(View(context), LinearLayout.LayoutParams(dp(10), 1))
                composerSendChip = chip("Send", gradient = true) {
                    sendComposer()
                }
                addView(composerSendChip)
            })
            visibility = View.GONE
        }
        fun refreshSendChip() {
            val canSend = !composerInput?.text.isNullOrBlank() ||
                pendingAttachments.isNotEmpty()
            composerSendChip?.alpha = if (canSend) 1f else 0.45f
        }
        composerInput?.addTextChangedListener(
            object : android.text.TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence?, start: Int, count: Int, after: Int,
                ) = Unit
                override fun onTextChanged(
                    s: CharSequence?, start: Int, before: Int, count: Int,
                ) = Unit
                override fun afterTextChanged(s: android.text.Editable?) {
                    refreshSendChip()
                }
            },
        )
        refreshSendChip()
        val (screenW, _) = screenSize()
        val params = WindowManager.LayoutParams(
            screenW - dp(28), WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // No FLAG_LAYOUT_IN_SCREEN: the window must respect the
            // keyboard (IME) inset so it rises above it.
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(84)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
        }
        applyBlurBehind(params, radiusDp = 30)
        windowManager.addView(composerView, params)
        // Rise above the keyboard as it opens/closes.
        composerView?.setOnApplyWindowInsetsListener { view, insets ->
            val imeBottom = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.getInsets(android.view.WindowInsets.Type.ime()).bottom
            } else {
                @Suppress("DEPRECATION") insets.systemWindowInsetBottom
            }
            params.y = if (imeBottom > 0) imeBottom + dp(14) else dp(84)
            runCatching { windowManager.updateViewLayout(view, params) }
            insets
        }
    }

    private fun pickAttachments() {
        AttachActivity.onPicked = { refs ->
            handler.post {
                pendingAttachments = pendingAttachments + refs
                attachLabel?.apply {
                    visibility = View.VISIBLE
                    text = pendingAttachments.joinToString("  ·  ") {
                        it.displayName
                    }
                }
                composerSendChip?.alpha = 1f
                showComposer()
            }
        }
        startActivity(
            Intent(this, AttachActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    private fun sendComposer() {
        val text = composerInput?.text?.toString()?.trim().orEmpty()
        if (text.isEmpty() && pendingAttachments.isEmpty()) return
        val attachments = pendingAttachments
        pendingAttachments = emptyList()
        attachLabel?.visibility = View.GONE
        composerInput?.text = null
        hideComposer()
        showPill()
        val objective = when {
            askScreenMode && text.isNotEmpty() ->
                "Look at my screen and answer this: $text"
            text.isEmpty() -> "Work with the attached files."
            else -> text
        }
        askScreenMode = false
        if (attachments.isEmpty()) {
            // Talk AND do (or smalltalk/chat/stop/correction).
            dispatchCommand(objective)
        } else {
            cursorView?.setCaption("On it…")
            scope.launch {
                val taskId = runCatching {
                    TaskRepository(LetsdiveDatabase.get(applicationContext).taskDao())
                        .createTask(
                            title = objective.lineSequence().first().take(80),
                            objective = objective,
                            attachments = attachments,
                            sessionId = ListeningSession
                                .currentSessionId(),
                        )
                }.getOrNull()
                AgentRunner.start(applicationContext, objective, taskId, attachments)
            }
        }
    }

    // ---- hooks / demo ------------------------------------------------------------

    private fun registerAgentHooks() {
        AgentRunner.visualiseHook = { primitive, target, label ->
            handler.post {
                // Overlay pass-through: the cursor layer is already
                // FLAG_NOT_TOUCHABLE. The composer scrim (full-screen,
                // touchable) comes down, and if the pill happens to
                // cover the tap target it goes non-touchable until
                // the tap has landed, then owner controls return.
                if (composerView?.visibility == View.VISIBLE) {
                    hideComposer()
                }
                if (target != null) {
                    passThroughPillIfCovering(target)
                }
                // Control modes (v1.7.0): No-Cursor (default) = bubble
                // + landing ripple, ink only when explaining; Cursor =
                // travelling cursor. Borrowed cursor after a failed
                // step shows here automatically via the controller.
                if (!settings.floatingPaused) {
                    val seamless = ControlModeController.effective ==
                        app.letsdive.core.control.ControlMode.NO_CURSOR
                    if (seamless || settings.cursorEnabled) {
                        ensureWindows()
                        cursorView?.play(
                            primitive, settings.reducedMotion, target,
                            label, demo = false, seamless = seamless,
                        )
                    }
                }
            }
        }
        AgentRunner.captionHook = { text ->
            handler.post {
                // Bubble shows in both modes (it is the voice of
                // No-Cursor mode); only its own toggle silences it.
                if (windowsAdded && settings.captionEnabled) {
                    cursorView?.setSeamlessCaptionMode(
                        ControlModeController.effective ==
                            app.letsdive.core.control.ControlMode.NO_CURSOR,
                    )
                    cursorView?.setCaption(text)
                }
            }
        }
        AgentRunner.pillHook = { show ->
            handler.post {
                when {
                    show -> showPill()
                    AgentRunner.status.value.state == AgentState.STOPPED -> hidePill()
                    !AgentRunner.isRunning -> hideComposer()
                }
            }
        }
        AgentRunner.reviewHook = { summary, deferred ->
            handler.post { showReviewCard(summary, deferred) }
        }
    }

    /**
     * If the pill window covers [target], make it non-touchable for
     * the duration of the tap so an injected gesture reaches the app
     * underneath instead of LETSDIVE's own buttons. Restored shortly
     * after; pause/stop remain available from the notification.
     */
    private fun passThroughPillIfCovering(target: Pt) {
        val view = pillView ?: return
        val params = pillParams ?: return
        if (view.visibility != View.VISIBLE) return
        val pillW = if (view.width > 0) view.width else dp(232)
        val pillH = if (view.height > 0) view.height else dp(56)
        val covering = target.x >= params.x && target.x <= params.x + pillW &&
            target.y >= params.y && target.y <= params.y + pillH
        if (!covering) return
        pillPassThroughRestore?.let { handler.removeCallbacks(it) }
        params.flags = params.flags or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        runCatching { windowManager.updateViewLayout(view, params) }
        val restore = Runnable {
            params.flags = params.flags and
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            pillView?.let {
                runCatching { windowManager.updateViewLayout(it, params) }
            }
            pillPassThroughRestore = null
        }
        pillPassThroughRestore = restore
        handler.postDelayed(restore, 1_600)
    }

    private fun playDemoCursor(primitive: CursorPrimitive) {
        if (!demoAllowed()) return
        cursorView?.play(primitive, settings.reducedMotion)
    }

    private fun playDemoSequence() {
        if (!demoAllowed()) return
        showPill()
        cursorView?.playDemoSequence(settings.reducedMotion)
    }

    private fun demoAllowed(): Boolean {
        if (!OverlayPermission.canDraw(this)) {
            Toast.makeText(this, "Allow display over other apps first.", Toast.LENGTH_SHORT)
                .show()
            return false
        }
        ensureWindows()
        showPill()
        if (!settings.cursorEnabled) {
            Toast.makeText(this, "Cursor is off in Settings.", Toast.LENGTH_SHORT).show()
            return false
        }
        return true
    }

    /** Exact-content review card: Approve / Edit / Stop, glass styled. */
    private fun showReviewCard(summary: String, deferred: CompletableDeferred<ReviewDecision>) {
        ensureWindows()
        reviewView?.let { runCatching { windowManager.removeView(it) } }
        val editField = EditText(this).apply {
            hint = "Edited text"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.argb(160, 255, 255, 255))
            textSize = 15f
            maxLines = 4
            visibility = View.GONE
            contentDescription = "Edit the exact text before approving"
        }
        fun finish(decision: ReviewDecision) {
            reviewView?.let { runCatching { windowManager.removeView(it) } }
            reviewView = null
            if (!deferred.isCompleted) deferred.complete(decision)
        }
        fun chip(
            label: String,
            gradient: Boolean = false,
            danger: Boolean = false,
            onClick: () -> Unit,
        ): TextView = TextView(this).apply {
            text = label
            textSize = 14f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            contentDescription = label
            background = if (gradient) {
                GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(
                        Color.rgb(0x14, 0x8A, 0x7D),
                        Color.rgb(0x0B, 0x5F, 0x56),
                    ),
                ).apply { cornerRadius = dp(50).toFloat() }
            } else {
                GradientDrawable().apply {
                    cornerRadius = dp(50).toFloat()
                    setColor(
                        if (danger) Color.rgb(0xDC, 0x26, 0x26)
                        else Color.argb(70, 255, 255, 255),
                    )
                }
            }
            minHeight = dp(48)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setOnClickListener { onClick() }
        }
        reviewView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glassBg(26, alpha = 228)
            setPadding(dp(18), dp(16), dp(18), dp(16))
            elevation = dp(14).toFloat()
            addView(TextView(context).apply {
                text = "Review before this goes out"
                textSize = 17f
                setTextColor(Color.WHITE)
                typeface = Typeface.DEFAULT_BOLD
            })
            // Long exact-content summaries scroll inside the card;
            // unbounded, the buttons could leave the screen entirely.
            addView(object : android.widget.ScrollView(context) {
                override fun onMeasure(
                    widthMeasureSpec: Int,
                    heightMeasureSpec: Int,
                ) {
                    super.onMeasure(
                        widthMeasureSpec,
                        MeasureSpec.makeMeasureSpec(
                            dp(260), MeasureSpec.AT_MOST,
                        ),
                    )
                }
            }.apply {
                isVerticalScrollBarEnabled = true
                addView(TextView(context).apply {
                    text = summary
                    textSize = 14.5f
                    setTextColor(Color.argb(230, 255, 255, 255))
                    setPadding(0, dp(8), 0, dp(12))
                })
            })
            addView(editField)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(chip("Approve", gradient = true) {
                    finish(ReviewDecision.Approved)
                })
                addView(View(context), LinearLayout.LayoutParams(dp(8), 1))
                addView(chip("Edit") {
                    if (editField.visibility == View.GONE) {
                        editField.visibility = View.VISIBLE
                    } else {
                        val edited = editField.text.toString().trim()
                        if (edited.isNotEmpty()) finish(ReviewDecision.Edited(edited))
                    }
                })
                addView(View(context), LinearLayout.LayoutParams(dp(8), 1))
                addView(chip("Stop", danger = true) {
                    finish(ReviewDecision.Stopped)
                })
            })
        }
        val (screenW, _) = screenSize()
        val params = WindowManager.LayoutParams(
            minOf(dp(330), screenW - dp(28)),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.CENTER
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        applyBlurBehind(params, radiusDp = 30)
        windowManager.addView(reviewView, params)
        reviewView?.let { animateIn(it, riseDp = 16) }
    }

    // ---- notification ------------------------------------------------------------

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID, "Floating assistant", NotificationManager.IMPORTANCE_LOW,
            ).apply { description = "Shows while the LETSDIVE control pill is on screen." },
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
        val paused = runState == PillRunState.PAUSED
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(
                when {
                    !pillVisible -> "LETSDIVE stopped"
                    paused -> "LETSDIVE paused"
                    else -> "LETSDIVE is with you"
                },
            )
            .setContentText(
                if (!pillVisible) "Tap Show pill to bring LETSDIVE back."
                else latestTaskText,
            )
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        if (!pillVisible) {
            return builder
                .addAction(0, "Show pill", servicePendingIntent(ACTION_SHOW, 13))
                .build()
        }
        return builder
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

    /** Compact drawn icon button: gradient Ask, mic, pause/play, stop. */
    class PillIconView(context: Context, initialKind: Kind) : View(context) {
        enum class Kind { ASK, MIC, PAUSE, PLAY, STOP, MODE }

        var kind: Kind = initialKind
        var active: Boolean = false

        private val density = resources.displayMetrics.density
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val path = Path()
        private val rect = RectF()

        init {
            isClickable = true
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
            // Springy press: shrink under the finger, overshoot back.
            // Returns false so the click still lands normally.
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> view.animate()
                        .scaleX(0.88f).scaleY(0.88f).setDuration(90).start()
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                        view.animate().scaleX(1f).scaleY(1f)
                            .setDuration(260)
                            .setInterpolator(OvershootInterpolator(2.2f))
                            .start()
                }
                false
            }
        }

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            val r = minOf(width, height) / 2f - 3f * density
            when (kind) {
                Kind.ASK -> {
                    paint.shader = android.graphics.LinearGradient(
                        cx - r, cy - r, cx + r, cy + r,
                        intArrayOf(
                            Color.rgb(0x3E, 0xE6, 0xC4),
                            Color.rgb(0x0F, 0x76, 0x6E),
                        ), null, android.graphics.Shader.TileMode.CLAMP,
                    )
                    paint.style = Paint.Style.FILL
                    canvas.drawCircle(cx, cy, r, paint)
                    paint.shader = null
                    // Four-point sparkle.
                    paint.color = Color.WHITE
                    val s = r * 0.52f
                    path.reset()
                    path.moveTo(cx, cy - s)
                    path.quadTo(cx, cy, cx + s, cy)
                    path.quadTo(cx, cy, cx, cy + s)
                    path.quadTo(cx, cy, cx - s, cy)
                    path.quadTo(cx, cy, cx, cy - s)
                    canvas.drawPath(path, paint)
                }
                Kind.STOP -> {
                    paint.style = Paint.Style.FILL
                    paint.color = Color.rgb(0xDC, 0x26, 0x26)
                    canvas.drawCircle(cx, cy, r, paint)
                    paint.color = Color.WHITE
                    val s = r * 0.34f
                    rect.set(cx - s, cy - s, cx + s, cy + s)
                    canvas.drawRoundRect(rect, 2.5f * density, 2.5f * density, paint)
                }
                Kind.PAUSE -> {
                    paint.style = Paint.Style.FILL
                    paint.color = Color.argb(46, 255, 255, 255)
                    canvas.drawCircle(cx, cy, r, paint)
                    paint.color = Color.WHITE
                    val bw = 3.4f * density
                    val bh = 13f * density
                    rect.set(cx - bw - 2.6f * density, cy - bh / 2, cx - 2.6f * density, cy + bh / 2)
                    canvas.drawRoundRect(rect, bw / 2, bw / 2, paint)
                    rect.set(cx + 2.6f * density, cy - bh / 2, cx + bw + 2.6f * density, cy + bh / 2)
                    canvas.drawRoundRect(rect, bw / 2, bw / 2, paint)
                }
                Kind.PLAY -> {
                    paint.style = Paint.Style.FILL
                    paint.color = Color.argb(46, 255, 255, 255)
                    canvas.drawCircle(cx, cy, r, paint)
                    paint.color = Color.WHITE
                    val s = 8f * density
                    path.reset()
                    path.moveTo(cx - s * 0.7f, cy - s)
                    path.lineTo(cx + s, cy)
                    path.lineTo(cx - s * 0.7f, cy + s)
                    path.close()
                    canvas.drawPath(path, paint)
                }
                Kind.MODE -> {
                    paint.style = Paint.Style.FILL
                    paint.color = if (active) Color.argb(90, 0x14, 0xB8, 0xA6)
                    else Color.argb(46, 255, 255, 255)
                    canvas.drawCircle(cx, cy, r, paint)
                    paint.color = Color.WHITE
                    // Three level bars = the three modes.
                    val bw = 3.2f * density
                    listOf(6f, 11f, 16f).forEachIndexed { i, h ->
                        val x = cx + (i - 1) * 6.5f * density
                        rect.set(x - bw / 2, cy - h * density / 2, x + bw / 2, cy + h * density / 2)
                        canvas.drawRoundRect(rect, bw / 2, bw / 2, paint)
                    }
                }
                Kind.MIC -> {
                    paint.style = Paint.Style.FILL
                    paint.color = if (active) Color.argb(110, 0x14, 0xB8, 0xA6)
                    else Color.argb(46, 255, 255, 255)
                    canvas.drawCircle(cx, cy, r, paint)
                    paint.color = Color.WHITE
                    // Capsule mic + arc + stem.
                    val mw = 5.5f * density
                    val mh = 11f * density
                    rect.set(cx - mw / 2, cy - mh / 2 - 2f * density, cx + mw / 2, cy + mh / 2 - 2f * density)
                    canvas.drawRoundRect(rect, mw / 2, mw / 2, paint)
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 2f * density
                    paint.strokeCap = Paint.Cap.ROUND
                    rect.set(cx - 7f * density, cy - 7f * density, cx + 7f * density, cy + 7f * density)
                    canvas.drawArc(rect, 15f, 150f, false, paint)
                    canvas.drawLine(cx, cy + 7f * density, cx, cy + 10.5f * density, paint)
                }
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
        private const val PERMISSION_CHECK_MS = 10_000L

        const val ACTION_SHOW = "app.letsdive.action.SHOW_FLOATING"
        const val ACTION_PAUSE = "app.letsdive.action.PAUSE_FLOATING"
        const val ACTION_RESUME = "app.letsdive.action.RESUME_FLOATING"
        const val ACTION_STOP = "app.letsdive.action.STOP_FLOATING"
        const val ACTION_DEMO_CURSOR = "app.letsdive.action.DEMO_CURSOR"
        const val ACTION_DEMO_SEQUENCE = "app.letsdive.action.DEMO_SEQUENCE"
        const val ACTION_TOGGLE_PILL = "app.letsdive.action.TOGGLE_PILL"
        const val EXTRA_PRIMITIVE = "primitive"

        private val _runningFlow = MutableStateFlow(false)

        /** Live service state for Settings (Phase 10 bug 5). */
        val runningFlow: StateFlow<Boolean> = _runningFlow

        @Volatile
        var isRunning: Boolean = false
            private set

        private fun setRunning(value: Boolean) {
            isRunning = value
            _runningFlow.value = value
        }

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, FloatingAssistantService::class.java).setAction(ACTION_SHOW),
            )
        }

        fun stop(context: Context) {
            AgentRunner.stop()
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
