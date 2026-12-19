package app.letsdive.agent

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import app.letsdive.accessibility.AccessibilityActionExecutor
import app.letsdive.accessibility.AccessibilityBridge
import app.letsdive.core.agent.AgentAction
import app.letsdive.core.agent.AgentActionType
import app.letsdive.core.agent.AgentControls
import app.letsdive.core.agent.AgentDevice
import app.letsdive.core.agent.AgentLoop
import app.letsdive.core.agent.AgentModel
import app.letsdive.core.agent.AgentRunResult
import app.letsdive.core.agent.AgentState
import app.letsdive.core.agent.ConfirmationPolicy
import app.letsdive.core.agent.ExecuteOutcome
import app.letsdive.core.agent.ModelReply
import app.letsdive.core.agent.ReviewDecision
import app.letsdive.core.agent.ReviewGate
import app.letsdive.core.automation.ActionOutcome
import app.letsdive.core.automation.ActionRequest
import app.letsdive.core.automation.ActionVerb
import app.letsdive.core.automation.AutomationEngine
import app.letsdive.core.automation.Postcondition
import app.letsdive.core.automation.ScreenSnapshot
import app.letsdive.core.automation.Selector
import app.letsdive.core.automation.SwipeDirection
import app.letsdive.core.overlay.CursorPrimitive
import app.letsdive.core.overlay.Pt
import app.letsdive.core.provider.ChatMessage
import app.letsdive.core.provider.ChatResult
import app.letsdive.core.provider.DataSensitivity
import app.letsdive.core.risk.ActionKind
import app.letsdive.data.AppSettings
import app.letsdive.data.TaskRepository
import app.letsdive.domain.TaskStatus
import app.letsdive.data.LetsdiveDatabase
import app.letsdive.data.RoomJournalStore
import app.letsdive.data.SecureKeyStore
import app.letsdive.core.memory.AgentCheckpoint
import app.letsdive.core.memory.MemoryEntry
import app.letsdive.core.memory.MemoryKind
import app.letsdive.core.memory.ResumePolicy
import app.letsdive.data.MemoryRepository
import app.letsdive.data.SettingsRepository
import app.letsdive.data.SkillRepository
import app.letsdive.core.skills.SkillLearner
import app.letsdive.core.skills.SkillMatcher
import app.letsdive.provider.ProviderService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Android wiring for the agent loop: model = Phase 5 verified-free
 * provider route (Zero-Spend firewall + quota ledger on every call),
 * device = Accessibility executor through the existing AutomationEngine
 * (journal, idempotency, risk policy, postcondition verification),
 * visualisation + review card = floating overlay service hooks.
 *
 * No key saved => honest "add your free key" state; the loop never
 * fabricates actions. Vision fallback: the verified-free route is
 * text-only, so frames are not uploaded; semantic observation is the
 * input and unsupported screens stop honestly.
 */
object AgentRunner {

    data class Status(
        val state: AgentState = AgentState.IDLE,
        val message: String = "Idle",
        val task: String? = null,
        val running: Boolean = false,
    )

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status

    val controls = AgentControls()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null

    val isRunning: Boolean get() = job?.isActive == true

    // Last checkpoint context, so owner pause/stop can persist their exact
    // state immediately (auto-resume must never override the owner).
    @Volatile private var currentRunId: String? = null
    @Volatile private var currentTask: String? = null
    @Volatile private var currentTaskId: Long? = null
    @Volatile private var pendingReview: CompletableDeferred<ReviewDecision>? = null
    @Volatile private var currentStep: Int = 0
    @Volatile private var currentHistory: List<String> = emptyList()
    @Volatile private var currentProviderId: String = ""
    @Volatile private var currentModelId: String = ""
    @Volatile private var appContextRef: Context? = null

    /** Overlay hooks, registered by FloatingAssistantService while alive. */
    @Volatile var visualiseHook: ((CursorPrimitive, Pt?, String?) -> Unit)? = null
    @Volatile var captionHook: ((String?) -> Unit)? = null
    @Volatile var reviewHook: ((String, CompletableDeferred<ReviewDecision>) -> Unit)? = null
    @Volatile var pillHook: ((Boolean) -> Unit)? = null

    fun hasKey(context: Context, settings: AppSettings): Boolean =
        SecureKeyStore(context).hasKey(settings.selectedProviderId)

    fun start(context: Context, task: String, taskId: Long? = null) =
        startInternal(context, task, null, taskId)

    /** Resume a persisted checkpoint after process death / interruption. */
    fun resumeCheckpoint(context: Context, checkpoint: AgentCheckpoint) {
        if (!ResumePolicy.canResume(checkpoint)) return
        startInternal(context, checkpoint.task, checkpoint)
    }

    /** Auto-resume entry (policy already decided): caption + pill + loop. */
    fun autoResumeCheckpoint(context: Context, checkpoint: AgentCheckpoint) {
        if (isRunning) return
        captionHook?.invoke("Resuming task…")
        pillHook?.invoke(true)
        resumeCheckpoint(context, checkpoint)
    }

    private fun startInternal(
        context: Context, task: String, resumeFrom: AgentCheckpoint?,
        taskId: Long? = null,
    ) {
        if (job?.isActive == true) return
        val appContext = context.applicationContext
        appContextRef = appContext
        currentTask = task
        currentTaskId = taskId
        controls.reset()
        job = scope.launch {
            val settings = SettingsRepository(appContext).settings.first()
            if (!hasKey(appContext, settings)) {
                _status.value = Status(
                    AgentState.FAILED,
                    "Add your free API key in Settings → Provider Center to run " +
                        "live tasks. Demo mode still works without a key.",
                    task, running = false,
                )
                captionHook?.invoke("Add your free key in Provider Center")
                updateTaskRecord(
                    appContext, TaskStatus.BLOCKED,
                    "No API key yet — add your free key to run this.",
                )
                return@launch
            }
            _status.value = Status(AgentState.OBSERVING, "Connecting…", task, running = true)
            updateTaskRecord(appContext, TaskStatus.RUNNING, "Working on it now")
            pillHook?.invoke(true)
            val memory = MemoryRepository(
                LetsdiveDatabase.get(appContext).memoryDao(),
            )
            val runId = resumeFrom?.runId
                ?: "run-" + System.currentTimeMillis()
            val history = resumeFrom?.let { ResumePolicy.resumeHistory(it) }
                ?: emptyList()
            val liveHistory = history.toMutableList()
            currentRunId = runId
            currentStep = resumeFrom?.step ?: 0
            currentHistory = liveHistory.toList()
            currentProviderId = settings.selectedProviderId
            currentModelId = settings.selectedModelId
            // Checkpoint BEFORE first step: process death loses nothing.
            memory.saveCheckpoint(
                AgentCheckpoint(
                    runId, task, "RUNNING", resumeFrom?.step ?: 0, liveHistory,
                    settings.selectedProviderId, settings.selectedModelId,
                    System.currentTimeMillis(),
                ),
            )
            val result: AgentRunResult = try {
                buildLoop(appContext, settings, task, memory, runId, liveHistory)
                    .run(task, history)
            } catch (e: kotlinx.coroutines.CancellationException) {
                // Owner stop cancels the job: that is STOPPED, never FAILED,
                // and never overwrites STOPPED_BY_OWNER with a failure.
                AgentRunResult(AgentState.STOPPED, "Stopped by you.", emptyList())
            } catch (e: Exception) {
                AgentRunResult(
                    AgentState.FAILED,
                    "Agent stopped: ${e.message ?: "unexpected error"}",
                    emptyList(),
                )
            }
            // Persist final checkpoint + episodic memory + handoff so a
            // provider switch or process death preserves task state (§7).
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
              runCatching {
                memory.saveCheckpoint(
                    AgentCheckpoint(
                        runId, task, result.finalState.name,
                        (resumeFrom?.step ?: 0) + result.steps.size,
                        liveHistory, settings.selectedProviderId,
                        settings.selectedModelId, System.currentTimeMillis(),
                    ),
                )
                memory.saveEntry(
                    MemoryEntry(
                        kind = MemoryKind.EPISODIC,
                        title = task.take(120),
                        body = "Outcome: ${result.finalState.name}. ${result.summary}",
                        provenance = "agent-task", confidence = 0.8f,
                        userConfirmed = false,
                    ),
                )
                memory.generateHandoff(
                    task, settings.selectedProviderId, settings.selectedProviderId,
                    liveHistory,
                )
                // Phase 8 learning: successful trace -> DRAFT skill proposal
                // (never auto-activated; owner approves in Skills).
                if (result.finalState == AgentState.DONE) {
                    SkillLearner.draftFromTrace(
                        task, result.steps.map { it.caption },
                        System.currentTimeMillis(),
                    )?.let { draft ->
                        SkillRepository(
                            LetsdiveDatabase.get(appContext).skillDao(),
                        ).save(draft)
                    }
                }
              }
            }
            _status.value = Status(result.finalState, result.summary, task, running = false)
            if (result.finalState == AgentState.STOPPED) captionHook?.invoke(null)
            updateTaskRecord(
                appContext,
                when (result.finalState) {
                    AgentState.DONE -> TaskStatus.COMPLETED
                    AgentState.STOPPED -> TaskStatus.PAUSED
                    AgentState.PAUSED -> TaskStatus.PAUSED
                    else -> TaskStatus.FAILED
                },
                when (result.finalState) {
                    AgentState.DONE -> "Done"
                    AgentState.STOPPED -> "Stopped by you — resume any time"
                    else -> result.summary
                },
                result.summary,
            )
            pillHook?.invoke(false)
        }
    }

    /** Keep the task record truthful (Phase 10 bug 11/12). */
    private fun updateTaskRecord(
        context: Context, status: TaskStatus, reason: String?, summary: String? = null,
    ) {
        val id = currentTaskId ?: return
        scope.launch {
            runCatching {
                TaskRepository(LetsdiveDatabase.get(context).taskDao())
                    .updateStatus(id, status, reason, summary)
            }
        }
    }

    fun pause() {
        controls.pauseRequested = true
        persistOwnerState("PAUSED_BY_OWNER")
        if (_status.value.running) {
            _status.value = _status.value.copy(
                state = AgentState.PAUSED, message = "Paused",
            )
        }
    }

    fun resume() {
        controls.pauseRequested = false
        persistOwnerState("RUNNING")
    }

    /**
     * Stop lands immediately (Phase 10 bug 3): flag + job cancellation +
     * status/caption cleared synchronously, so the pill can never sit on
     * "Stopping…" while a provider call blocks. Works when idle too.
     */
    fun stop() {
        controls.stopRequested = true
        controls.pauseRequested = false
        persistOwnerState("STOPPED_BY_OWNER")
        pendingReview?.complete(ReviewDecision.Stopped)
        pendingReview = null
        job?.cancel()
        job = null
        appContextRef?.let {
            updateTaskRecord(it, TaskStatus.PAUSED, "Stopped by you — resume any time")
        }
        pillHook?.invoke(false)
        _status.value = Status(
            AgentState.STOPPED, "Stopped", currentTask ?: "", running = false,
        )
        captionHook?.invoke(null)
    }

    /**
     * Persist owner pause/stop immediately, even if the process dies before
     * the loop's next journal write. Only RUNNING checkpoints auto-resume.
     */
    private fun persistOwnerState(status: String) {
        val context = appContextRef ?: return
        val runId = currentRunId ?: return
        val task = currentTask ?: return
        scope.launch {
            runCatching {
                MemoryRepository(
                    LetsdiveDatabase.get(context).memoryDao(),
                ).saveCheckpoint(
                    AgentCheckpoint(
                        runId, task, status, currentStep, currentHistory,
                        currentProviderId, currentModelId,
                        System.currentTimeMillis(),
                    ),
                )
            }
        }
    }

    private suspend fun buildLoop(
        context: Context, settings: AppSettings, task: String,
        memory: MemoryRepository, runId: String,
        liveHistory: MutableList<String>,
    ): AgentLoop {
        val providerService = ProviderService(context)
        val model = AgentModel { system, user ->
            when (val r = providerService.chatMessages(
                settings,
                listOf(ChatMessage("system", system), ChatMessage("user", user)),
                sensitivity = DataSensitivity.PERSONAL,
            )) {
                is ChatResult.Success -> ModelReply.Text(r.response.text)
                is ChatResult.Failure -> ModelReply.Unavailable(
                    "Provider unavailable (${r.failure.kind}): ${r.failure.message}",
                )
            }
        }
        val device = AndroidAgentDevice(context, settings)
        val reviewGate = ReviewGate { _, summary ->
            val hook = reviewHook
            if (hook == null) {
                // No overlay to show the exact-content card: never approve blind.
                ReviewDecision.Stopped
            } else {
                val deferred = CompletableDeferred<ReviewDecision>()
                pendingReview = deferred
                try {
                    withContext(Dispatchers.Main) { hook(summary, deferred) }
                    withTimeoutOrNull(REVIEW_TIMEOUT_MILLIS) { deferred.await() }
                        ?: ReviewDecision.Stopped
                } finally {
                    if (pendingReview === deferred) pendingReview = null
                }
            }
        }
        val skillContext = runCatching {
            val skills = SkillRepository(
                LetsdiveDatabase.get(context).skillDao(),
            ).all()
            SkillMatcher.match(task, skills)
                ?.let { SkillMatcher.promptBlock(it) } ?: ""
        }.getOrDefault("")
        return AgentLoop(
            model = model,
            device = device,
            reviewGate = reviewGate,
            controls = controls,
            stepLimit = settings.agentStepLimit.coerceIn(5, 60),
            onState = { state, message ->
                _status.value = Status(state, message, task, running = true)
            },
            // Checkpoint after EVERY step (process-death safe).
            journal = { rec ->
                liveHistory += "Step ${rec.step}: ${rec.caption} -> ${rec.outcome}"
                currentStep = rec.step
                currentHistory = liveHistory.toList()
                runCatching {
                    val pkg = AccessibilityBridge.service()
                        ?.rootInActiveWindow?.packageName?.toString() ?: ""
                    SkillRepository(
                        LetsdiveDatabase.get(context).skillDao(),
                    ).recordSelectorOutcome(
                        pkg, pkg,
                        hit = !rec.outcome.contains("fail", ignoreCase = true) &&
                            !rec.outcome.contains("not found", ignoreCase = true),
                    )
                }
                memory.saveCheckpoint(
                    AgentCheckpoint(
                        runId, task,
                        when {
                            controls.stopRequested -> "STOPPED_BY_OWNER"
                            controls.pauseRequested -> "PAUSED_BY_OWNER"
                            else -> "RUNNING"
                        },
                        rec.step, liveHistory.toList(),
                        settings.selectedProviderId, settings.selectedModelId,
                        System.currentTimeMillis(),
                    ),
                )
            },
            memoryContext = runCatching { memory.contextForTask(task) }
                .getOrDefault(""),
            skillContext = skillContext,
        )
    }

    private const val REVIEW_TIMEOUT_MILLIS = 5 * 60_000L
}

private class AndroidAgentDevice(
    private val context: Context,
    private val settings: AppSettings,
) : AgentDevice {

    private val executor = AccessibilityActionExecutor()
    private val engine = AutomationEngine(
        executor = executor,
        journal = RoomJournalStore(
            LetsdiveDatabase.get(context).actionJournalDao(),
        ),
        verifyTimeoutMillis = 1_800,
        verifyPollMillis = 300,
    )

    override fun observe(): ScreenSnapshot? = executor.observe()

    override fun caption(text: String?) {
        AgentRunner.captionHook?.invoke(text)
    }

    override suspend fun visualise(action: AgentAction, snapshot: ScreenSnapshot) {
        val node = action.elementIndex?.let { idx ->
            snapshot.nodes.firstOrNull { it.index == idx }
        }
        val target = node?.let {
            Pt(it.bounds.centerX.toFloat(), it.bounds.centerY.toFloat())
        }
        val primitive = when (action.type) {
            AgentActionType.TAP -> CursorPrimitive.TAP_PULSE
            AgentActionType.LONG_PRESS -> CursorPrimitive.LONG_PRESS_RING
            AgentActionType.SWIPE, AgentActionType.SCROLL -> CursorPrimitive.SWIPE_TRAIL
            AgentActionType.SET_TEXT -> CursorPrimitive.TARGET_HIGHLIGHT
            else -> CursorPrimitive.TARGET_HIGHLIGHT
        }
        withContext(Dispatchers.Main) {
            AgentRunner.captionHook?.invoke(action.caption)
            AgentRunner.visualiseHook?.invoke(primitive, target, node?.label)
        }
        // Let the cursor travel + hover before the action lands.
        if (!settings.reducedMotion) delay(650)
    }

    override suspend fun execute(
        action: AgentAction,
        snapshot: ScreenSnapshot,
    ): ExecuteOutcome = when (action.type) {
        AgentActionType.BACK -> global(AccessibilityService.GLOBAL_ACTION_BACK, "back")
        AgentActionType.HOME -> global(AccessibilityService.GLOBAL_ACTION_HOME, "home")
        AgentActionType.OPEN_APP -> openApp(action)
        AgentActionType.TAP, AgentActionType.LONG_PRESS, AgentActionType.SWIPE,
        AgentActionType.SCROLL, AgentActionType.SET_TEXT,
        -> executeOnElement(action, snapshot)
        else -> ExecuteOutcome(false, "action ${action.type} is not executable here")
    }

    private fun global(actionId: Int, name: String): ExecuteOutcome {
        val service = AccessibilityBridge.service()
            ?: return ExecuteOutcome(false, "Accessibility service not connected")
        val ok = service.performGlobalAction(actionId)
        return ExecuteOutcome(ok, if (ok) "performed $name" else "platform refused $name")
    }

    private fun openApp(action: AgentAction): ExecuteOutcome {
        val pm = context.packageManager
        var intent: Intent? = action.appPackage?.let { pm.getLaunchIntentForPackage(it) }
        if (intent == null && action.appLabel != null) {
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val matches = pm.queryIntentActivities(launcher, 0).filter {
                it.loadLabel(pm).toString().equals(action.appLabel, ignoreCase = true) ||
                    it.loadLabel(pm).toString().contains(action.appLabel, ignoreCase = true)
            }
            val chosen = matches.firstOrNull {
                it.loadLabel(pm).toString().equals(action.appLabel, ignoreCase = true)
            } ?: matches.singleOrNull()
            if (chosen != null) {
                intent = pm.getLaunchIntentForPackage(chosen.activityInfo.packageName)
            }
        }
        if (intent == null) {
            return ExecuteOutcome(
                false,
                "app not found: ${action.appPackage ?: action.appLabel}",
            )
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return ExecuteOutcome(true, "opened ${action.appLabel ?: action.appPackage}")
    }

    private suspend fun executeOnElement(
        action: AgentAction,
        snapshot: ScreenSnapshot,
    ): ExecuteOutcome {
        val node = action.elementIndex?.let { idx ->
            snapshot.nodes.firstOrNull { it.index == idx }
        } ?: return ExecuteOutcome(false, "element ${action.elementIndex} not on screen")
        val selector = Selector(
            viewId = node.viewId,
            contentDescription = node.contentDescription,
            text = node.text,
            className = node.className,
            coordinates = node.bounds,
        )
        val verb = when (action.type) {
            AgentActionType.TAP -> ActionVerb.TAP
            AgentActionType.LONG_PRESS -> ActionVerb.LONG_PRESS
            AgentActionType.SWIPE -> ActionVerb.SWIPE
            AgentActionType.SCROLL -> ActionVerb.SCROLL
            AgentActionType.SET_TEXT -> ActionVerb.SET_TEXT
            else -> return ExecuteOutcome(false, "unsupported verb")
        }
        val kind = when (action.externalEffect?.lowercase()) {
            "send" -> ActionKind.SEND_MESSAGE
            "post", "publish" -> ActionKind.POST_CONTENT
            "submit" -> ActionKind.SUBMIT_PUBLIC_FORM
            "payment" -> ActionKind.PAYMENT
            "delete" -> ActionKind.DELETE_IMPORTANT_DATA
            else -> if (ConfirmationPolicy.requiresReview(action, node.label)) {
                ActionKind.SEND_MESSAGE
            } else {
                when (action.type) {
                    AgentActionType.SCROLL, AgentActionType.SWIPE -> ActionKind.SCROLL
                    AgentActionType.SET_TEXT -> ActionKind.PREPARE_LOCAL_DRAFT
                    else -> ActionKind.NAVIGATE
                }
            }
        }
        // The loop's review card is the point-of-action confirmation for
        // external effects; the engine still enforces its own gate, which
        // this confirm satisfies only after that review happened.
        val reviewed = ConfirmationPolicy.requiresReview(action, node.label)
        val report = engine.run(
            ActionRequest(
                verb = verb,
                kind = kind,
                selector = selector,
                textPayload = action.text,
                direction = when (action.direction) {
                    "down" -> SwipeDirection.DOWN
                    "left" -> SwipeDirection.LEFT
                    "right" -> SwipeDirection.RIGHT
                    else -> SwipeDirection.UP
                },
                intendedResult = action.caption,
                postcondition = Postcondition.ScreenReadable,
                allowHighRiskWithConfirmation = reviewed,
            ),
            confirm = { _, _ -> reviewed },
        )
        return ExecuteOutcome(
            success = report.outcome == ActionOutcome.COMPLETED,
            detail = "${report.outcome}: ${report.detail}",
        )
    }
}
