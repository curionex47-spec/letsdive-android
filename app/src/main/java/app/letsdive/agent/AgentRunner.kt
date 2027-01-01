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
import app.letsdive.core.learning.LessonDistiller
import app.letsdive.core.learning.TaskTrace
import app.letsdive.core.learning.TraceStep
import app.letsdive.core.local.DispatchDecision
import app.letsdive.core.local.EngineStateResolver
import app.letsdive.core.local.LocalCapability
import app.letsdive.core.local.LocalRouter
import app.letsdive.core.skills.IntentClassifier
import app.letsdive.core.skills.SkillMatcher
import app.letsdive.core.skills.SkillSelector
import app.letsdive.core.skills.WorkflowPlanner
import app.letsdive.core.workflow.ActivityEvent
import app.letsdive.core.workflow.ActivityKind
import app.letsdive.core.workflow.TodoEngine
import app.letsdive.core.workflow.TodoItem
import app.letsdive.core.workflow.TodoState
import app.letsdive.data.ActivityRepository
import app.letsdive.core.agent.SkillContext
import app.letsdive.core.ui.ExplainGate
import app.letsdive.core.ui.ChatIntent
import app.letsdive.data.AttachmentContent
import app.letsdive.domain.AttachmentRef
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
 * fabricates actions.
 *
 * Phase 13 (owner directive): ONE silent mode — replies are text in
 * the bubble below the cursor, never voice, no modes. When the
 * accessibility tree is empty (YouTube Shorts/video) and the owner is
 * screen-sharing, the captured frame goes to a vision provider
 * (Gemini first) for one validated tap point; the cursor travels to
 * that exact centre. Frames are never sent on password screens, never
 * stored, and only while sharing is active.
 */
object AgentRunner {

    data class Status(
        val state: AgentState = AgentState.IDLE,
        val message: String = "Idle",
        val task: String? = null,
        val running: Boolean = false,
        /** Real measured last-step timings; 0 = not measured yet. */
        val lastModelMillis: Long = 0,
        val lastExecuteMillis: Long = 0,
        /** Command-mode route label + measured local routing time. */
        val commandLabel: String = "",
        val routingMillis: Long = 0,
    )

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status

    val controls = AgentControls()

    /**
     * Phase 13: the bubble below the cursor is the only reply
     * channel. No voice replies, no modes.
     */
    fun captionOnly(text: String?) {
        captionHook?.invoke(text)
    }
    // Agent work (model calls, observation, journal) runs off the UI
    // thread; overlay hooks hop to Main where they touch views.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile private var switchJob: Job? = null
    @Volatile private var runGeneration: Long = 0L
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

    fun currentTaskText(): String? = currentTask

    /** Barge-in correction: queue for the loop, show in bubble now. */
    fun amend(correction: String) {
        controls.amend(correction)
        captionHook?.invoke("Adjusting: $correction")
    }

    /**
     * Conversational general chat: short natural reply from the keyed
     * provider (same fallback chain), or an honest no-key line.
     * Smalltalk never reaches here (ChatIntent fast path).
     */
    suspend fun chatReply(context: Context, text: String): String {
        val settings = SettingsRepository(context).settings.first()
        // Local-only / ask policies apply to chat too: no silent cloud.
        val localDecision = LocalRouter.decide(
            prefs = settings.localPrefs,
            capability = LocalCapability.LOCAL_INFERENCE,
            localReady = EngineStateResolver.usableEngine(
                LocalCapability.LOCAL_INFERENCE,
                settings.localPrefs,
                settings.localEngineRecords,
            ) != null,
            cloudAvailable = true, // key checked below
        )
        if (localDecision.decision != DispatchDecision.USE_CLOUD) {
            return if (localDecision.decision ==
                DispatchDecision.ASK_USER
            ) {
                localDecision.plainMessage +
                    " For chat, change the rule in Settings → " +
                    "On-phone AI, or start it as a task and I'll " +
                    "ask on screen."
            } else {
                localDecision.plainMessage
            }
        }
        if (!hasKey(context, settings)) {
            return "I can chat properly once you add a free key in " +
                "Settings → AI providers. Tasks work the same way."
        }
        return when (val r = ProviderService(context).chatMessages(
            settings,
            listOf(
                ChatMessage(
                    "system",
                    "You are LETSDIVE, a friendly phone assistant. Reply " +
                        "in 1-2 short natural sentences, simple words.",
                ),
                ChatMessage("user", text.take(500)),
            ),
            sensitivity = DataSensitivity.PERSONAL,
        )) {
            is ChatResult.Success -> ChatIntent.shortenReply(r.response.text)
            is ChatResult.Failure ->
                "I couldn't reach the AI just now. Try again in a moment."
        }
    }

    /**
     * Task-complete call conversation: answer from the real task
     * record only (summary + steps + journal in the context).
     * Local answers first; model only for open questions; honest
     * no-key line. Never invents what was done.
     */
    suspend fun completionChat(
        context: Context,
        summary: app.letsdive.core.call.CompletionSummary,
        history: List<Pair<String, String>>,
        text: String,
    ): String {
        summary.localAnswer(text)?.let { return it }
        val settings = SettingsRepository(context).settings.first()
        if (!hasKey(context, settings)) {
            return "I can talk through the details once you add a " +
                "free key in Settings. From my record: " +
                summary.summary
        }
        val messages = mutableListOf(
            ChatMessage("system", summary.conversationContext()),
        )
        history.takeLast(8).forEach { (role, line) ->
            messages += ChatMessage(role, line.take(500))
        }
        messages += ChatMessage("user", text.take(500))
        return when (val r = ProviderService(context).chatMessages(
            settings, messages,
            sensitivity = DataSensitivity.PERSONAL,
        )) {
            is ChatResult.Success -> ChatIntent.shortenReply(
                r.response.text, maxChars = 420,
            )
            is ChatResult.Failure ->
                "I couldn't reach the AI just now. From my record: " +
                    summary.summary
        }
    }

    /**
     * Any keyed provider counts (fallback chain decides the order) —
     * not only the selected one. Phase 13: includes custom providers.
     */
    fun hasKey(context: Context, settings: AppSettings): Boolean {
        val store = SecureKeyStore(context)
        if (store.hasKey(settings.selectedProviderId)) return true
        val catalogueKeyed =
            app.letsdive.core.provider.ProviderRegistry.CHAT_PROVIDERS
                .any { store.hasKey(it.keyProviderId) }
        if (catalogueKeyed) return true
        return app.letsdive.provider.CustomProviderStore(context)
            .all().any { store.hasKey(it.providerId) }
    }

    fun start(
        context: Context, task: String, taskId: Long? = null,
        attachments: List<AttachmentRef> = emptyList(),
    ) = startInternal(context, task, null, taskId, attachments)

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
        attachments: List<AttachmentRef> = emptyList(),
    ) {
        if (job?.isActive == true) return
        val generation = ++runGeneration
        val appContext = context.applicationContext
        appContextRef = appContext
        currentTask = task
        currentTaskId = taskId
        controls.reset()
        job = scope.launch {
            val settings = SettingsRepository(appContext).settings.first()
            // Optional local intelligence (Phase 11): Local-only and
            // local-only policy block cloud dispatch here with a plain
            // bubble + saved checkpoint; Ask-each-time asks on the
            // review card. ProviderService re-checks on every call.
            var localAskApprovedCloud = false
            val localDecision = LocalRouter.decide(
                prefs = settings.localPrefs,
                capability = LocalCapability.LOCAL_INFERENCE,
                localReady = EngineStateResolver.usableEngine(
                    LocalCapability.LOCAL_INFERENCE,
                    settings.localPrefs,
                    settings.localEngineRecords,
                ) != null,
                cloudAvailable = true, // key checked below
            )
            if (localDecision.decision == DispatchDecision.ASK_USER) {
                val hook = reviewHook
                val answer = if (hook == null) {
                    null
                } else {
                    val deferred = CompletableDeferred<ReviewDecision>()
                    pendingReview = deferred
                    try {
                        withContext(Dispatchers.Main) {
                            hook(
                                "Ask each time is on for on-phone AI. " +
                                    "Use the cloud for this task? " +
                                    "Approve = cloud this once. " +
                                    "Stop = stay on this phone and stop.",
                                deferred,
                            )
                        }
                        withTimeoutOrNull(REVIEW_TIMEOUT_MILLIS) {
                            deferred.await()
                        }
                    } finally {
                        if (pendingReview === deferred) pendingReview = null
                    }
                }
                if (answer == ReviewDecision.Approved) {
                    localAskApprovedCloud = true
                } else {
                    blockForLocalPolicy(
                        appContext, settings, task, resumeFrom,
                        "You chose to stay on this phone, so I stopped. " +
                            "Your place is saved; switch the rule in " +
                            "Settings → On-phone AI to use the cloud.",
                    )
                    return@launch
                }
            } else if (
                localDecision.decision != DispatchDecision.USE_CLOUD
            ) {
                blockForLocalPolicy(
                    appContext, settings, task, resumeFrom,
                    localDecision.plainMessage,
                )
                return@launch
            }
            if (!hasKey(appContext, settings)) {
                _status.value = Status(
                    AgentState.FAILED,
                    "Add a free key in Settings → AI providers to run live tasks.",
                    task, running = false,
                )
                captionHook?.invoke("Add a free key in Settings → AI providers")
                updateTaskRecord(
                    appContext, TaskStatus.BLOCKED,
                    "No API key yet — add your free key to run this.",
                )
                return@launch
            }
            val commandDecision =
                app.letsdive.core.agent.CommandMode.routeTimed(
                    task, taskRunning = false,
                )
            _status.value = Status(
                AgentState.OBSERVING, "Connecting…", task, running = true,
                commandLabel = commandDecision.stateLabel,
                routingMillis = commandDecision.routingMillis,
            )
            captionOnly("On it: ${task.take(80)}")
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
                buildLoop(
                        appContext, settings, task, memory, runId,
                        liveHistory, attachments, localAskApprovedCloud,
                    )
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
                // Learning from work (Phase 11): after every finished
                // task — success or failure — distil a redacted lesson
                // into memory (the "Learned from your work" feed) and,
                // when enough steps worked, a DRAFT skill. Drafts do
                // nothing until the owner approves them in Skills;
                // approved skills are then applied automatically.
                // Owner-stopped/paused runs are not distilled.
                if (result.finalState == AgentState.DONE ||
                    result.finalState == AgentState.FAILED ||
                    result.finalState == AgentState.STALLED ||
                    result.finalState == AgentState.LOOP_DETECTED ||
                    result.finalState == AgentState.STEP_LIMIT
                ) {
                    LessonDistiller.distil(
                        TaskTrace(
                            task = task,
                            success =
                                result.finalState == AgentState.DONE,
                            summary = result.summary,
                            steps = result.steps.map { step ->
                                TraceStep(
                                    caption = step.caption,
                                    actionSignature = step.actionSignature,
                                    outcome = step.outcome,
                                )
                            },
                        ),
                        System.currentTimeMillis(),
                    )?.let { lesson ->
                        memory.saveEntry(lesson.memoryEntry)
                        lesson.draftSkill?.let { draft ->
                            SkillRepository(
                                LetsdiveDatabase.get(appContext).skillDao(),
                            ).save(draft)
                        }
                    }
                }
              }
            }
            if (generation == runGeneration) {
                switchJob?.cancel(); switchJob = null
            }
            _status.value = Status(
                result.finalState, result.summary, task, running = false,
                lastModelMillis = result.steps.lastOrNull { it.modelMillis > 0 }
                    ?.modelMillis ?: 0,
                lastExecuteMillis = result.steps.lastOrNull { it.executeMillis > 0 }
                    ?.executeMillis ?: 0,
            )
            // v1.6: bubble always; spoken only in Voice mode
            // (Quiet default stays silent). Deepgram preferred,
            // on-device fallback inside VoiceSpeaker.
            if (result.finalState == AgentState.STOPPED) {
                captionHook?.invoke(null)
                app.letsdive.voice.VoiceSpeaker.stop()
            } else if (result.summary.isNotBlank()) {
                app.letsdive.voice.VoiceSpeaker
                    .speakIfVoiceMode(appContext, result.summary)
            }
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
            // v2 task-complete call: ring/banner like an incoming
            // call on real endings only (never owner stop/pause).
            // Summary is built from the real result + step records
            // + journal history; Quiet/setting/permission policy
            // decides full-screen vs silent banner vs nothing.
            app.letsdive.core.call.CompletionCallPolicy
                .shouldRing(result.finalState.name)?.let { outcome ->
                    runCatching {
                        val failedWords = listOf(
                            "fail", "not found", "refus", "blocked",
                            "could not", "ambiguous",
                        )
                        val completion =
                            app.letsdive.core.call.CompletionSummary(
                                task = task,
                                outcome = outcome,
                                summary = result.summary,
                                didSteps = result.steps.filter { step ->
                                    failedWords.none {
                                        it in step.outcome.lowercase()
                                    }
                                }.map { it.caption },
                                didNotSteps = result.steps.filter { step ->
                                    failedWords.any {
                                        it in step.outcome.lowercase()
                                    }
                                }.map {
                                    "${it.caption} — ${it.outcome}"
                                },
                                journalLines = liveHistory.toList(),
                                providerId = settings.selectedProviderId,
                                modelId = settings.selectedModelId,
                                finishedAtMillis =
                                    System.currentTimeMillis(),
                                taskId = currentTaskId,
                            )
                        app.letsdive.completion.CompletionCallNotifier
                            .notify(appContext, settings, completion)
                    }
                }
            pillHook?.invoke(false)
        }
    }

    /**
     * Local policy blocked cloud dispatch: plain bubble, saved
     * checkpoint (PAUSED = manual resume only, never auto-resume),
     * truthful task record. Nothing was sent anywhere.
     */
    private suspend fun blockForLocalPolicy(
        context: Context,
        settings: AppSettings,
        task: String,
        resumeFrom: AgentCheckpoint?,
        plainMessage: String,
    ) {
        runCatching {
            MemoryRepository(
                LetsdiveDatabase.get(context).memoryDao(),
            ).saveCheckpoint(
                AgentCheckpoint(
                    resumeFrom?.runId
                        ?: "run-" + System.currentTimeMillis(),
                    task, "PAUSED", resumeFrom?.step ?: 0,
                    resumeFrom?.history ?: emptyList(),
                    settings.selectedProviderId,
                    settings.selectedModelId,
                    System.currentTimeMillis(),
                ),
            )
        }
        _status.value = Status(
            AgentState.FAILED, plainMessage, task, running = false,
        )
        captionHook?.invoke(plainMessage)
        updateTaskRecord(context, TaskStatus.BLOCKED, plainMessage)
        pillHook?.invoke(false)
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
        if (!isRunning) return
        controls.pauseRequested = true
        persistOwnerState("PAUSED_BY_OWNER")
        if (_status.value.running) {
            _status.value = _status.value.copy(
                state = AgentState.PAUSED, message = "Paused",
            )
        }
    }

    fun resume() {
        // Resume only un-pauses a live run. When idle it must never
        // rewrite a stopped/finished checkpoint back to RUNNING
        // (that would resurrect it on the next auto-resume check).
        if (!isRunning) return
        controls.pauseRequested = false
        persistOwnerState("RUNNING")
    }

    /**
     * Stop lands immediately (Phase 10 bug 3): flag + job cancellation +
     * status/caption cleared synchronously, so the pill can never sit on
     * "Stopping…" while a provider call blocks. Works when idle too.
     */
    fun stop() {
        runGeneration++
        switchJob?.cancel(); switchJob = null
        controls.requestStop()
        persistOwnerState("STOPPED_BY_OWNER")
        pendingReview?.complete(ReviewDecision.Stopped)
        pendingReview = null
        job?.cancel()
        job = null
        appContextRef?.let {
            updateTaskRecord(it, TaskStatus.PAUSED, "Stopped by you — resume any time")
        }
        pillHook?.invoke(false)
        // Stop also ends screen-watching (Phase 11 pill stop).
        appContextRef?.let {
            runCatching { app.letsdive.capture.ScreenCaptureController.stop(it) }
        }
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
        attachments: List<AttachmentRef> = emptyList(),
        localAskApprovedCloud: Boolean = false,
    ): AgentLoop {
        val providerService = ProviderService(context)
        // Provider fallback bubble: "Switching to X…" (sibling contract:
        // ProviderService.switchEvents: StateFlow<String?>).
        switchJob?.cancel()
        switchJob = scope.launch {
            providerService.switchEvents.collect { message ->
                // Sibling emits full bubble text, e.g. "Switching to Gemini…".
                if (!message.isNullOrBlank() && isRunning) {
                    captionOnly(message)
                    runCatching {
                        ActivityRepository(LetsdiveDatabase.get(context).activityDao())
                            .record(ActivityEvent(taskId = runId, kind = ActivityKind.PROVIDER_SWITCHED,
                                title = message, detail = "Task, todo and progress kept; resuming same step.",
                                providerId = settings.selectedProviderId,
                                atMillis = System.currentTimeMillis()))
                    }
                }
            }
        }
        val model = AgentModel { system, user ->
            when (val r = providerService.chatMessages(
                settings,
                listOf(ChatMessage("system", system), ChatMessage("user", user)),
                sensitivity = DataSensitivity.PERSONAL,
                localAskApprovedCloud = localAskApprovedCloud,
                isPaused = { controls.pauseRequested },
            )) {
                is ChatResult.Success -> ModelReply.Text(r.response.text)
                is ChatResult.Failure -> ModelReply.Unavailable(
                    "Provider unavailable (${r.failure.kind}): ${r.failure.message}",
                )
            }
        }
        val device = AndroidAgentDevice(
            context, settings, providerService,
            visionProviderReady = runCatching {
                providerService.visionReady(settings)
            }.getOrDefault(false),
            localAskApprovedCloud = localAskApprovedCloud,
        )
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
        val allSkills = runCatching {
            SkillRepository(LetsdiveDatabase.get(context).skillDao()).all()
        }.getOrDefault(emptyList())
        val interpretation = IntentClassifier.classify(task, attachments.isNotEmpty())
        val chain = SkillSelector.selectChain(task, allSkills)
        val plan = WorkflowPlanner.plan(runId, chain)
        val activity = ActivityRepository(LetsdiveDatabase.get(context).activityDao())
        val todoItems = plan.nodes.map { node ->
            TodoItem(node.invocationId,
                chain.firstOrNull { it.skill.id == node.skillId }?.skill?.name ?: node.skillId,
                node.dependsOn, node.skillId, TodoState.PENDING,
                idempotencyKey = node.idempotencyKey,
                verification = chain.firstOrNull { it.skill.id == node.skillId }
                    ?.skill?.verification?.joinToString("; ") ?: "")
        }.ifEmpty {
            listOf(TodoItem("step-1", task.take(120), verification = "goal verified"))
        }
        runCatching {
            activity.record(ActivityEvent(taskId = runId, kind = ActivityKind.TASK_RECEIVED,
                title = "Task received", detail = task.take(300),
                atMillis = System.currentTimeMillis()))
            activity.record(ActivityEvent(taskId = runId, kind = ActivityKind.INTENT_UNDERSTOOD,
                title = "Understood as ${interpretation.kind.name.lowercase()} work",
                detail = interpretation.acceptanceCriteria.joinToString("; "),
                atMillis = System.currentTimeMillis()))
            activity.record(ActivityEvent(taskId = runId, kind = ActivityKind.PLAN_CREATED,
                title = plan.explanation,
                detail = todoItems.joinToString(" → ") { it.description },
                atMillis = System.currentTimeMillis()))
            chain.forEach { scored ->
                activity.record(ActivityEvent(taskId = runId, kind = ActivityKind.SKILL_SELECTED,
                    title = "Using skill: ${scored.skill.name}",
                    detail = scored.reasons.joinToString(", "),
                    skillId = scored.skill.id, atMillis = System.currentTimeMillis()))
                activity.recordInvocation(runId, "inv-${scored.skill.id}",
                    scored.skill.id, scored.skill.versionLabel, "SELECTED")
            }
            activity.saveTodo(runId, todoItems, "RUNNING")
        }
        val skillContext = chain.joinToString("\n\n") {
            SkillMatcher.promptBlock(it.skill)
        }.take(4_800)
        val attachmentContext = runCatching {
            AttachmentContent.summarizeAll(context, attachments)
        }.getOrDefault("")
        var lastSkillId = chain.firstOrNull()?.skill?.id ?: ""
        return AgentLoop(
            model = model,
            device = device,
            reviewGate = reviewGate,
            controls = controls,
            // No step limit (Phase 11).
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
                runCatching {
                    val failed = rec.outcome.contains("fail", ignoreCase = true)
                    activity.record(ActivityEvent(taskId = runId,
                        kind = if (failed) ActivityKind.ACTION_FAILED else ActivityKind.ACTION_DONE,
                        title = rec.caption.take(160), detail = rec.outcome.take(400),
                        atMillis = System.currentTimeMillis(), success = !failed))
                    val doneCount = liveHistory.size
                    val updated = todoItems.mapIndexed { idx, item ->
                        when {
                            idx < doneCount - 1 -> item.copy(state = TodoState.COMPLETED)
                            idx == doneCount - 1 -> item.copy(
                                state = if (failed) TodoState.BLOCKED else TodoState.RUNNING,
                                evidence = rec.outcome.take(200))
                            else -> item
                        }
                    }
                    activity.saveTodo(runId, updated,
                        if (controls.stopRequested) "CANCELLED" else "RUNNING")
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
            skillProvider = { taskText, snapshot ->
                val next = SkillSelector.rank(
                    taskText, allSkills, snapshot.packageName,
                    snapshot.nodes.map { it.label },
                ).firstOrNull()?.skill
                if (next != null && next.id != lastSkillId) {
                    val from = lastSkillId
                    lastSkillId = next.id
                    if (from.isNotBlank()) {
                        scope.launch {
                            runCatching {
                                activity.record(ActivityEvent(taskId = runId,
                                    kind = ActivityKind.SKILL_SWITCHED,
                                    title = "Switched approach to ${next.name}",
                                    detail = "From $from. Todo, memory and progress kept.",
                                    skillId = next.id,
                                    atMillis = System.currentTimeMillis()))
                            }
                        }
                    }
                }
                next?.let { SkillContext(it.id, it.name, SkillMatcher.promptBlock(it)) }
            },
            attachmentContext = attachmentContext,
        )
    }

    private const val REVIEW_TIMEOUT_MILLIS = 5 * 60_000L
}

private class AndroidAgentDevice(
    private val context: Context,
    private val settings: AppSettings,
    private val providerService: ProviderService,
    private val visionProviderReady: Boolean,
    private val localAskApprovedCloud: Boolean = false,
) : AgentDevice {

    private val executor = AccessibilityActionExecutor(context)
    private val engine = AutomationEngine(
        executor = executor,
        journal = RoomJournalStore(
            LetsdiveDatabase.get(context).actionJournalDao(),
        ),
        verifyTimeoutMillis = 1_800,
        verifyPollMillis = 300,
    )

    init {
        app.letsdive.helper.ShizukuHelper
            .configure(settings.shizukuHelperEnabled)
        app.letsdive.overlay.ControlModeController.syncPreferred(
            app.letsdive.core.control.ControlMode
                .fromStored(settings.controlMode),
        )
    }

    override fun observe(): ScreenSnapshot? = executor.observe()

    /**
     * Vision grounding is available only while the owner is actively
     * screen-sharing AND a vision-capable provider is keyed/tested.
     */
    override val helperTapAvailable: Boolean
        get() = app.letsdive.helper.ShizukuHelper
            .ladderAvailable(settings.shizukuHelperEnabled)

    override fun onControlStepFailed() =
        app.letsdive.overlay.ControlModeController.onStepFailed()

    override fun onControlStepFinished() =
        app.letsdive.overlay.ControlModeController.onStepFinished()

    override val visionAvailable: Boolean
        get() = visionProviderReady &&
            app.letsdive.capture.ScreenCaptureController
                .machine.isActive

    override suspend fun visionGround(
        task: String,
        history: List<String>,
    ): app.letsdive.core.agent.Grounding.VisionTarget? {
        if (!visionAvailable) return null
        // Never send a frame of a password screen anywhere. The
        // snapshot must exist and be fresh: an unreadable tree is
        // exactly when a password field could be hiding.
        val snapshot = observe() ?: return null
        if (snapshot.nodes.any { it.password }) return null
        if (System.currentTimeMillis() - snapshot.capturedAtMillis > 5_000) {
            return null
        }
        val frame = freshFrame() ?: return null
        // Re-check after the frame wait: the screen may have moved
        // onto a password field while the frame was captured.
        val recheck = observe() ?: return null
        if (recheck.nodes.any { it.password }) return null
        if (recheck.packageName != snapshot.packageName) return null
        val encoded = withContext(Dispatchers.Default) {
            val stream = java.io.ByteArrayOutputStream()
            frame.compress(
                android.graphics.Bitmap.CompressFormat.JPEG, 80, stream,
            )
            android.util.Base64.encodeToString(
                stream.toByteArray(), android.util.Base64.NO_WRAP,
            )
        }
        val result = providerService.visionChat(
            settings,
            app.letsdive.core.agent.Grounding.visionPrompt(task, history),
            encoded,
        )
        val text = (result as? ChatResult.Success)?.response?.text
            ?: return null
        val display = context.resources.displayMetrics
        return app.letsdive.core.agent.Grounding.parseVisionTarget(
            reply = text,
            frameWidth = frame.width,
            frameHeight = frame.height,
            screenWidth = snapshot.screenWidth
                .takeIf { it > 0 } ?: display.widthPixels,
            screenHeight = snapshot.screenHeight
                .takeIf { it > 0 } ?: display.heightPixels,
        )
    }

    /** Request one fresh frame from the active sharing session. */
    private suspend fun freshFrame(): android.graphics.Bitmap? {
        val controller = app.letsdive.capture.ScreenCaptureController
        val before = controller.latestFrame.value
        controller.requestOneFrame(context)
        // Wait briefly for a new frame; fall back to the latest one
        // (sampling keeps it current while sharing).
        repeat(10) {
            delay(150)
            val now = controller.latestFrame.value
            if (now != null && now !== before && !now.isRecycled &&
                controller.frameAgeMillis() <= MAX_FRAME_AGE_MILLIS
            ) {
                return now
            }
        }
        // No fresh frame arrived. A cached frame could show a
        // different (possibly private) screen than the one now in
        // front, so it is never sent.
        return null
    }

    override fun caption(text: String?) {
        AgentRunner.captionOnly(text)
    }

    override suspend fun visualise(action: AgentAction, snapshot: ScreenSnapshot) {
        val node = action.elementIndex?.let { idx ->
            snapshot.nodes.firstOrNull { it.index == idx }
        }
        // Cursor ALWAYS travels to the exact point the tap will land
        // on before it lands — clamped visible centre, offset rung
        // point, or vision-grounded point.
        val target = node?.let {
            val point = app.letsdive.core.automation.TapLadder.pointFor(
                action.tapStrategy
                    ?: app.letsdive.core.automation.TapStrategy.AUTO,
                it.bounds, snapshot.screenWidth, snapshot.screenHeight,
            )
            point?.let { p -> Pt(p.first.toFloat(), p.second.toFloat()) }
                ?: Pt(it.bounds.centerX.toFloat(), it.bounds.centerY.toFloat())
        } ?: if (action.targetX != null && action.targetY != null) {
            Pt(action.targetX.toFloat(), action.targetY.toFloat())
        } else {
            null
        }
        // Default visual: cursor + tiny ripple + bubble ONLY. Highlight /
        // annotation / drawing only when the owner asked to explain/show.
        val explaining = ExplainGate.explaining(
            AgentRunner.currentTaskText().orEmpty(),
        )
        val primitive = when (action.type) {
            AgentActionType.TAP, AgentActionType.SET_TEXT,
            AgentActionType.SUBMIT, AgentActionType.OPEN_APP,
            -> if (explaining) CursorPrimitive.TARGET_HIGHLIGHT
                else CursorPrimitive.TAP_PULSE
            AgentActionType.LONG_PRESS -> CursorPrimitive.LONG_PRESS_RING
            AgentActionType.SWIPE, AgentActionType.SCROLL -> CursorPrimitive.SWIPE_TRAIL
            else -> CursorPrimitive.TAP_PULSE
        }
        withContext(Dispatchers.Main) {
            AgentRunner.captionOnly(action.caption)
            AgentRunner.visualiseHook?.invoke(
                primitive, target, node?.label ?: action.targetLabel,
            )
        }
        // Cursor mode: let it travel + hover before the action lands.
        // No-Cursor mode: only a brief ripple beat, work stays snappy.
        if (!settings.reducedMotion) {
            val seamless = app.letsdive.overlay.ControlModeController
                .effective ==
                app.letsdive.core.control.ControlMode.NO_CURSOR
            delay(if (seamless) 120 else 420)
        }
    }

    override suspend fun execute(
        action: AgentAction,
        snapshot: ScreenSnapshot,
    ): ExecuteOutcome = when (action.type) {
        AgentActionType.BACK -> global(AccessibilityService.GLOBAL_ACTION_BACK, "back")
        AgentActionType.SUBMIT -> submitSearch(action, snapshot)
        AgentActionType.HOME -> global(AccessibilityService.GLOBAL_ACTION_HOME, "home")
        AgentActionType.OPEN_APP -> openApp(action, snapshot)
        AgentActionType.TAP, AgentActionType.LONG_PRESS, AgentActionType.SWIPE,
        AgentActionType.SCROLL, AgentActionType.SET_TEXT,
        -> executeOnElement(action, snapshot)
        else -> ExecuteOutcome(false, "action ${action.type} is not executable here")
    }

    /**
     * Keyboard search/enter key on the focused field (YouTube/Chrome
     * search flow). Falls back to tapping a labelled Search/Go button.
     */
    private suspend fun submitSearch(
        action: AgentAction,
        snapshot: ScreenSnapshot,
    ): ExecuteOutcome {
        val service = AccessibilityBridge.service()
            ?: return ExecuteOutcome(false, "Accessibility service not connected")
        // Focused field may live in a non-active window (keyboard
        // window is active while typing); search every app window,
        // not only rootInActiveWindow.
        val focused = findFocusedEditable(service)
        val focusedLabel = snapshot.nodes.firstOrNull {
            it.focused && it.editable
        }?.label ?: action.targetLabel
        if (!action.ownerApproved &&
            ConfirmationPolicy.requiresReview(action, focusedLabel)
        ) {
            return ExecuteOutcome(
                false,
                "submit needs your check first — nothing was sent",
            )
        }
        if (focused != null && android.os.Build.VERSION.SDK_INT >=
            android.os.Build.VERSION_CODES.R
        ) {
            val ok = try {
                focused.performAction(
                    android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id,
                )
            } finally {
                @Suppress("DEPRECATION") focused.recycle()
            }
            if (ok) return ExecuteOutcome(true, "pressed keyboard search key")
        } else if (focused != null) {
            @Suppress("DEPRECATION") focused.recycle()
        }
        val button = app.letsdive.core.agent.ElementFinder.submitButton(snapshot)
        if (button != null) {
            return executeOnElement(
                    AgentAction(
                        AgentActionType.TAP, elementIndex = button.index,
                        caption = "Searching…",
                        targetLabel = button.label,
                        // The loop already reviewed this SUBMIT (or
                        // classified it as a search submit).
                        ownerApproved = action.ownerApproved,
                    ),
                snapshot,
            )
        }
        return ExecuteOutcome(false, "no keyboard search key or Search button found")
    }

    /** Focused editable node across all application windows. */
    private fun findFocusedEditable(
        service: AccessibilityService,
    ): android.view.accessibility.AccessibilityNodeInfo? {
        val roots = mutableListOf<android.view.accessibility.AccessibilityNodeInfo>()
        runCatching { service.windows }.getOrDefault(emptyList())
            .filter {
                it.type == android.view.accessibility.AccessibilityWindowInfo
                    .TYPE_APPLICATION
            }
            .forEach { window ->
                runCatching { window.root }.getOrNull()?.let { root ->
                    if (roots.none { it === root }) roots += root
                    else @Suppress("DEPRECATION") root.recycle()
                }
            }
        service.rootInActiveWindow?.let { root ->
            if (roots.none { it === root }) roots += root
            else @Suppress("DEPRECATION") root.recycle()
        }
        var found: android.view.accessibility.AccessibilityNodeInfo? = null
        for (root in roots) {
            if (found == null) {
                found = root.findFocus(
                    android.view.accessibility.AccessibilityNodeInfo.FOCUS_INPUT,
                )?.takeIf { it.isEditable && !it.isPassword }
            }
            @Suppress("DEPRECATION") root.recycle()
        }
        return found
    }

    private fun global(actionId: Int, name: String): ExecuteOutcome {
        val service = AccessibilityBridge.service()
            ?: return ExecuteOutcome(false, "Accessibility service not connected")
        val ok = service.performGlobalAction(actionId)
        return ExecuteOutcome(ok, if (ok) "performed $name" else "platform refused $name")
    }

    /**
     * Phase 13 app-open, like a human: go home, find the icon
     * (semantics first, vision on the shared frame second), travel
     * the cursor to it and tap. Launch intent is only the fallback,
     * and the bubble says so.
     */
    private suspend fun openApp(
        action: AgentAction,
        snapshot: ScreenSnapshot,
    ): ExecuteOutcome {
        val label = action.appLabel
            ?: action.appPackage?.substringAfterLast('.')
            ?: "the app"
        // Already in front?
        if (action.appPackage != null &&
            snapshot.packageName == action.appPackage
        ) {
            return ExecuteOutcome(true, "$label is already open")
        }
        // Icon visible on the current screen (drawer/home)?
        findIconNode(snapshot, label)?.let { node ->
            return tapNode(node.index, snapshot, "Tapping $label…")
        }
        // Go home and look for the icon there.
        global(AccessibilityService.GLOBAL_ACTION_HOME, "home")
        delay(700)
        var home = observe()
        if (home != null) {
            findIconNode(home, label)?.let { node ->
                return tapNode(node.index, home, "Tapping $label…")
            }
            // Vision on the shared frame: find the icon by sight.
            if (visionAvailable) {
                val target = visionGround(
                    "Tap the $label app icon", emptyList(),
                )
                if (target != null) {
                    val tap = AgentAction(
                        AgentActionType.TAP,
                        caption = "Tapping $label…",
                        targetX = target.x, targetY = target.y,
                        targetLabel = target.label,
                    )
                    visualise(tap, home)
                    return executeOnElement(tap, home)
                }
            }
            home = observe() ?: home
        }
        // Fallback: launch intent, honestly captioned.
        AgentRunner.captionOnly(
            "Couldn't see the $label icon — opening it directly…",
        )
        val pm = context.packageManager
        var intent: Intent? =
            action.appPackage?.let { pm.getLaunchIntentForPackage(it) }
        if (intent == null && action.appLabel != null) {
            val launcher = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
            val matches = pm.queryIntentActivities(launcher, 0).filter {
                it.loadLabel(pm).toString()
                    .equals(action.appLabel, ignoreCase = true) ||
                    it.loadLabel(pm).toString()
                        .contains(action.appLabel, ignoreCase = true)
            }
            val chosen = matches.firstOrNull {
                it.loadLabel(pm).toString()
                    .equals(action.appLabel, ignoreCase = true)
            } ?: matches.singleOrNull()
            if (chosen != null) {
                intent = pm.getLaunchIntentForPackage(
                    chosen.activityInfo.packageName,
                )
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
        return ExecuteOutcome(
            true, "opened $label directly (icon not visible)",
        )
    }

    private fun findIconNode(
        snapshot: ScreenSnapshot,
        label: String,
    ): app.letsdive.core.automation.NodeSnapshot? =
        snapshot.nodes.firstOrNull { node ->
            node.visible && node.enabled &&
                (node.clickable || node.longClickable) &&
                (node.text?.equals(label, ignoreCase = true) == true ||
                    node.contentDescription
                        ?.equals(label, ignoreCase = true) == true)
        } ?: snapshot.nodes.firstOrNull { node ->
            node.visible && node.enabled && node.clickable &&
                (node.text?.contains(label, ignoreCase = true) == true ||
                    node.contentDescription
                        ?.contains(label, ignoreCase = true) == true)
        }

    private suspend fun tapNode(
        index: Int,
        snapshot: ScreenSnapshot,
        caption: String,
    ): ExecuteOutcome {
        val tap = AgentAction(
            AgentActionType.TAP, elementIndex = index, caption = caption,
        )
        visualise(tap, snapshot)
        return executeOnElement(tap, snapshot)
    }

    private suspend fun executeOnElement(
        action: AgentAction,
        snapshot: ScreenSnapshot,
    ): ExecuteOutcome {
        val node = action.elementIndex?.let { idx ->
            snapshot.nodes.firstOrNull { it.index == idx }
        }
        // Phase 13 target resolution, in order:
        //  1. semantic node (ACTION_CLICK first, gesture at its exact
        //     bounds centre as fallback — executor handles both);
        //  2. vision-grounded coordinate point (validated + labelled);
        //  3. element-less scroll/swipe at screen centre (recovery
        //     scrolls and "play the short / next video" swipes).
        val selector: Selector
        val visionGrounded: Boolean
        var labelGroundedCoordinate = false
        val tapStrategy = action.tapStrategy
            ?: app.letsdive.core.automation.TapStrategy.AUTO
        when {
            node != null &&
                (tapStrategy ==
                    app.letsdive.core.automation.TapStrategy.GESTURE_CENTER ||
                    tapStrategy ==
                    app.letsdive.core.automation.TapStrategy.GESTURE_OFFSET ||
                    tapStrategy ==
                    app.letsdive.core.automation.TapStrategy.SHIZUKU_INJECT) -> {
                // Gesture rung: coordinates from the labelled node's
                // bounds only. Re-resolving by label here is what
                // used to die as "ambiguous" (parent + icon child
                // both "Search") before any tap was dispatched.
                selector = Selector(coordinates = node.bounds)
                visionGrounded = false
                labelGroundedCoordinate = true
            }
            node != null -> {
                // Semantic rung: strongest identity plus the bounds
                // hint of the exact node picked, so a same-label
                // parent/icon pair resolves to this control cluster
                // instead of refusing as ambiguous.
                selector = Selector(
                    viewId = node.viewId,
                    contentDescription = node.contentDescription,
                    text = node.text,
                    className = node.className,
                    coordinates = node.bounds,
                )
                visionGrounded = false
            }
            action.hasCoordinateTarget -> {
                val half = 24
                selector = Selector(
                    coordinates = app.letsdive.core.automation.NodeBounds(
                        left = action.targetX!! - half,
                        top = action.targetY!! - half,
                        right = action.targetX + half,
                        bottom = action.targetY + half,
                    ),
                )
                visionGrounded = true
            }
            action.type == AgentActionType.SCROLL ||
                action.type == AgentActionType.SWIPE -> {
                val w = snapshot.screenWidth.takeIf { it > 0 }
                    ?: context.resources.displayMetrics.widthPixels
                val h = snapshot.screenHeight.takeIf { it > 0 }
                    ?: context.resources.displayMetrics.heightPixels
                selector = Selector(
                    coordinates = app.letsdive.core.automation.NodeBounds(
                        left = w / 4, top = h / 4,
                        right = w * 3 / 4, bottom = h * 3 / 4,
                    ),
                )
                visionGrounded = snapshot.capability ==
                    app.letsdive.core.automation.ScreenCapability
                        .UNSUPPORTED
            }
            else -> return ExecuteOutcome(
                false, "element ${action.elementIndex} not on screen",
            )
        }
        val verb = when (action.type) {
            AgentActionType.TAP -> ActionVerb.TAP
            AgentActionType.LONG_PRESS -> ActionVerb.LONG_PRESS
            AgentActionType.SWIPE -> ActionVerb.SWIPE
            AgentActionType.SCROLL -> ActionVerb.SCROLL
            AgentActionType.SET_TEXT -> ActionVerb.SET_TEXT
            else -> return ExecuteOutcome(false, "unsupported verb")
        }
        val nodeUnderPoint = if (node == null && action.hasCoordinateTarget) {
            snapshot.nodes.filter { it.visible && it.enabled }
                .filter { n ->
                    action.targetX!! in n.bounds.left..n.bounds.right &&
                        action.targetY!! in n.bounds.top..n.bounds.bottom
                }
                .minByOrNull { it.bounds.width.toLong() * it.bounds.height }
        } else null
        val targetLabel = node?.label ?: nodeUnderPoint?.label
            ?: action.targetLabel
        val kind = when (action.externalEffect?.lowercase()) {
            "send" -> ActionKind.SEND_MESSAGE
            "post", "publish" -> ActionKind.POST_CONTENT
            "submit" -> ActionKind.SUBMIT_PUBLIC_FORM
            "payment" -> ActionKind.PAYMENT
            "delete" -> ActionKind.DELETE_IMPORTANT_DATA
            else -> if (ConfirmationPolicy.requiresReview(action, targetLabel)) {
                ActionKind.SEND_MESSAGE
            } else {
                when (action.type) {
                    AgentActionType.SCROLL, AgentActionType.SWIPE ->
                        ActionKind.SCROLL
                    AgentActionType.SET_TEXT -> ActionKind.PREPARE_LOCAL_DRAFT
                    else -> ActionKind.NAVIGATE
                }
            }
        }
        // The review card is the point-of-action confirmation. It
        // stamps ownerApproved on the exact action; nothing else can.
        // An external action arriving without that stamp is refused
        // here even if a caller forgot the review gate.
        val needsReview = ConfirmationPolicy.requiresReview(action, targetLabel)
        if (needsReview && !action.ownerApproved) {
            return ExecuteOutcome(
                false,
                "needs your check first — nothing was sent",
            )
        }
        val reviewed = needsReview && action.ownerApproved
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
                // Verify a real change, not mere dispatch. SET_TEXT
                // verifies the typed text; taps/scrolls verify the
                // screen moved on (splash -> content counts).
                postcondition = if (
                    action.type == AgentActionType.SET_TEXT &&
                    !action.text.isNullOrBlank()
                ) {
                    Postcondition.TextPresent(action.text)
                } else {
                    Postcondition.ScreenChanged.from(snapshot)
                },
                allowHighRiskWithConfirmation = reviewed,
                visionGrounded = visionGrounded,
                tapStrategy = tapStrategy,
                labelGroundedCoordinate = labelGroundedCoordinate,
            ),
            confirm = { _, _ -> reviewed },
        )
        return ExecuteOutcome(
            success = report.outcome == ActionOutcome.COMPLETED,
            detail = "${report.outcome} via ${tapStrategy.name}: " +
                "${report.detail} [${report.verification}]",
        )
    }

    private companion object {
        const val MAX_FRAME_AGE_MILLIS = 3_000L
    }
}
