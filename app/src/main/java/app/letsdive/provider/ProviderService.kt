package app.letsdive.provider

import android.content.Context
import app.letsdive.core.local.DispatchDecision
import app.letsdive.core.local.EngineStateResolver
import app.letsdive.core.local.LocalCapability
import app.letsdive.core.local.LocalRouter
import app.letsdive.core.provider.Capability
import app.letsdive.core.provider.ChainCandidate
import app.letsdive.core.provider.ChatAdapter
import app.letsdive.core.provider.ChatMessage
import app.letsdive.core.provider.ChatRequest
import app.letsdive.core.provider.ChatResult
import app.letsdive.core.provider.DataSensitivity
import app.letsdive.core.provider.ErrorClassifier
import app.letsdive.core.provider.FallbackChain
import app.letsdive.core.provider.Handoff
import app.letsdive.core.provider.RefusalDetector
import app.letsdive.core.provider.UpstreamDedup
import app.letsdive.core.provider.ModelProfile
import app.letsdive.core.provider.ProviderErrorKind
import app.letsdive.core.provider.ProviderFailure
import app.letsdive.core.provider.ProviderProfile
import app.letsdive.core.provider.ProviderRegistry
import app.letsdive.core.provider.QuotaMath
import app.letsdive.core.provider.RateLimiter
import app.letsdive.core.provider.RateLimitSnapshot
import app.letsdive.core.provider.RouteUsage
import app.letsdive.core.provider.WaitResumePolicy
import app.letsdive.data.AppSettings
import app.letsdive.data.LetsdiveDatabase
import app.letsdive.data.ProviderRepository
import app.letsdive.data.QuotaLedgerEntity
import app.letsdive.data.SecureKeyStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * One provider call with automatic fallback (owner directives, Phase 11):
 *
 * - Saving a key is the owner's consent: any keyed provider with an
 *   adapter is usable, Gemini included. A provider is NEVER called
 *   without a saved key.
 * - Chain order: owner-selected first, then other keyed providers —
 *   free models first, then healthier/faster (see [FallbackChain]).
 * - On rate-limit/quota, timeout/5xx or auth failure mid-call, the
 *   SAME messages are re-sent to the next provider (task state/memory
 *   already live in the prompt) and [switchEvents] emits bubble text
 *   like "Switching to Gemini…". Auth failure also marks that provider
 *   to be skipped until its key is re-saved. Attempts are bounded.
 * - No app-imposed request cap (v1.6.0); provider limits only.
 *   removes a provider from the chain instead of surprising the owner.
 * - Every attempt is recorded in the quota ledger with health/cooldown
 *   updates. Prompt/response text is never stored; keys never logged.
 *
 * [chat]/[chatMessages] signatures are unchanged for AgentRunner and
 * ProjectWorker; fallback happens entirely inside.
 */
class ProviderService(
    context: Context,
    private val adapters: Map<String, ChatAdapter> = ChatAdapters.all(),
) {
    private val appContext = context.applicationContext
    private val repository = ProviderRepository(
        LetsdiveDatabase.get(appContext).providerDao(),
    )
    private val keyStore = SecureKeyStore(appContext)
    private val routingStore = ProviderRoutingStore(appContext)
    private val customStore = CustomProviderStore(appContext)

    /**
     * v1.5.1 per-provider sliding-window limiters, shared across
     * service instances so the agent loop, vision and project worker
     * all stay inside the same learned RPM window.
     */
    private fun limiterFor(
        provider: ProviderProfile,
        model: ModelProfile,
        health: app.letsdive.core.provider.ProviderHealth?,
    ): RateLimiter = limiters.getOrPut(provider.providerId) {
        // Seed ONCE at creation (process start): catalogue/learned
        // RPM, persisted remaining/reset, and the persisted call
        // window so process death mid-wait cannot cause a burst
        // over the RPM limit after restart. Live updates after that
        // come only from real responses (learn in attempt()).
        val now = System.currentTimeMillis()
        RateLimiter(
            catalogueRpm = health?.learnedRpm ?: model.publishedFreeRpm,
        ).also { limiter ->
            if (health != null) {
                limiter.learn(
                    RateLimitSnapshot(
                        remainingRequests = health.remainingRequests,
                        resetAtMillis = health.limitResetAtMillis,
                        learnedRpm = health.learnedRpm,
                    ),
                    now,
                )
            }
            limiter.seedCallTimes(loadWindow(provider.providerId), now)
        }
    }

    private val windowPrefs by lazy {
        appContext.getSharedPreferences("rate_windows", Context.MODE_PRIVATE)
    }

    private fun loadWindow(providerId: String): List<Long> =
        windowPrefs.getString(providerId, null)
            ?.split(',')
            ?.mapNotNull { it.toLongOrNull() }
            ?: emptyList()

    private fun saveWindow(providerId: String, limiter: RateLimiter) {
        val times = limiter.callTimesSnapshot(System.currentTimeMillis())
        windowPrefs.edit()
            .putString(providerId, times.joinToString(","))
            .apply()
    }

    /** Last routing explanation (primary/next/skipped reasons). */
    @Volatile
    var lastRoutingExplanation: String? = null
        private set

    private val _switchEvents = MutableStateFlow<String?>(null)

    /** Bubble text while switching providers; null when not switching. */
    val switchEvents: StateFlow<String?> = _switchEvents.asStateFlow()

    suspend fun chat(
        settings: AppSettings,
        prompt: String,
        sensitivity: DataSensitivity = DataSensitivity.PERSONAL,
        nowMillis: Long = System.currentTimeMillis(),
        localAskApprovedCloud: Boolean = false,
        isPaused: () -> Boolean = { false },
    ): ChatResult = chatMessages(
        settings, listOf(ChatMessage("user", prompt)), sensitivity,
        nowMillis, localAskApprovedCloud, isPaused = isPaused,
    )

    /** Multi-message variant (agent loop system+user protocol). */
    suspend fun chatMessages(
        settings: AppSettings,
        messages: List<ChatMessage>,
        sensitivity: DataSensitivity = DataSensitivity.PERSONAL,
        nowMillis: Long = System.currentTimeMillis(),
        localAskApprovedCloud: Boolean = false,
        requiredCapabilities: Set<Capability> = setOf(Capability.TEXT),
        waitResume: Boolean = true,
        isPaused: () -> Boolean = { false },
    ): ChatResult {
        // Optional local intelligence gate (Phase 11): Local-only and
        // local-only/ask policies stop here, before any external AI
        // API is touched. This covers the agent, chat and the project
        // worker alike. Private (SENSITIVE) content is never silently
        // sent out as a "fallback". [localAskApprovedCloud] is the
        // owner's one-time answer to an Ask-each-time prompt.
        val localDecision = LocalRouter.decide(
            prefs = settings.localPrefs,
            capability = LocalCapability.LOCAL_INFERENCE,
            localReady = EngineStateResolver.usableEngine(
                LocalCapability.LOCAL_INFERENCE,
                settings.localPrefs,
                settings.localEngineRecords,
            ) != null,
            cloudAvailable = true,
            privateContent = sensitivity == DataSensitivity.SENSITIVE,
            askAnswerUseCloud = if (localAskApprovedCloud) true else null,
        )
        if (localDecision.decision != DispatchDecision.USE_CLOUD) {
            return ChatResult.Failure(
                ProviderFailure(
                    ProviderErrorKind.BLOCKED_LOCALLY,
                    if (localDecision.decision ==
                        DispatchDecision.USE_LOCAL
                    ) {
                        "On-phone AI thinking is set to run here, " +
                            "but no on-phone model adapter is included " +
                            "in this version yet. Nothing was sent " +
                            "to the cloud."
                    } else {
                        localDecision.plainMessage
                    },
                ),
            )
        }
        // v1.5.1 wait-and-resume (owner directive): unlimited rounds.
        // A round tries the fallback chain (self-throttled inside
        // each provider's learned RPM window). If every route is
        // rate-limited/cooling, wait until the
        // earliest reset and retry the whole chain — never give up
        // after 5/10 rounds. Only owner stop/pause (cancellation),
        // success, or a permanent error ends this. Checkpoint/task
        // state lives with the caller and is untouched by waiting.
        var round = 1
        var liveSettings = settings
        while (true) {
            if (round > 1) {
                // Owner may add a key / switch provider mid-wait:
                // pick it up next round instead of waiting blind.
                runCatching {
                    val fresh = app.letsdive.data.SettingsRepository(
                        appContext,
).settings.first()
                    liveSettings = liveSettings.copy(
                        selectedProviderId = fresh.selectedProviderId,
                        selectedModelId = fresh.selectedModelId,
                    )
                }
            }
            val now = System.currentTimeMillis()
            val candidates = buildCandidates(
                liveSettings, now, requiredCapabilities,
            )
            val result = FallbackChain.orderWithReasons(
                candidates = candidates,
                preferredProviderId = liveSettings.selectedProviderId,
                requiredCapabilities = requiredCapabilities,
                sensitivity = sensitivity,
                nowMillis = now,
            )
            lastRoutingExplanation = result.explanation()
            val chain = result.chain
            var lastFailure: ProviderFailure? = null
            var sawWaitableFailure = false
            var previousProvider: String? = null
            val attemptedFamilies = mutableSetOf<String>()
            val remaining = chain.toMutableList()
            var firstAttempt = true
            while (remaining.isNotEmpty()) {
                // Dedup before acquiring: a skipped route must not
                // burn an RPM slot it never uses.
                remaining.removeAll { c ->
                    UpstreamDedup.shouldSkip(
                        c.provider.providerId, c.model!!.modelId,
                        attemptedFamilies,
                    )
                }
                if (remaining.isEmpty()) break
                // Self-throttle: prefer the earliest chain route whose
                // RPM window has a free slot; if all are full, wait
                // for the soonest slot instead of eating a 429.
                // tryAcquire is atomic, so concurrent commands cannot
                // both take the last slot. Long waits recheck at the
                // cap so a route freeing sooner is picked up.
                var candidate: ChainCandidate
                while (true) {
                    val pickNow = System.currentTimeMillis()
                    val waits = remaining.map { c ->
                        limiterFor(c.provider, c.model!!, c.health)
                            .waitMillis(pickNow)
                    }
                    val pickIndex =
                        waits.indices.minByOrNull { waits[it] } ?: 0
                    val picked = remaining[pickIndex]
                    val waitMs = waits[pickIndex]
                    if (waitMs > 0 && !waitResume) {
                        // Vision sub-step never waits: report waitable
                        // failure; the main loop call does the waiting.
                        lastFailure = ProviderFailure(
                            ProviderErrorKind.RATE_LIMITED,
                            "Waiting for ${picked.provider.displayName} " +
                                "limit; main task will resume after it.",
                        )
                        sawWaitableFailure = true
                        remaining.clear()
                        candidate = picked
                        break
                    }
                    if (waitMs > 0) {
                        waitWithStatus(
                            picked.provider.displayName,
                            minOf(
                                waitMs,
                                WaitResumePolicy.MAX_RECHECK_MILLIS,
                            ),
                            round,
                            isPaused,
                        )
                        if (waitMs >
                            WaitResumePolicy.MAX_RECHECK_MILLIS
                        ) {
                            continue // re-pick after recheck cap
                        }
                    }
                    // Pause gate: never fire while owner-paused.
                    while (isPaused()) {
                        _switchEvents.value =
                            "Paused — will continue after the " +
                                "${picked.provider.displayName} limit"
                        delay(500L)
                    }
                    val limiter = limiterFor(
                        picked.provider, picked.model!!, picked.health,
                    )
                    if (limiter.tryAcquire(
                            System.currentTimeMillis(),
                        ) == 0L
                    ) {
                        saveWindow(picked.provider.providerId, limiter)
                        candidate = remaining.removeAt(pickIndex)
                        break
                    }
                    // Lost the slot to a concurrent command: re-pick.
                }
                if (remaining.isEmpty() && lastFailure != null &&
                    !waitResume
                ) {
                    break
                }
                if (!firstAttempt) {
                    _switchEvents.value = FallbackChain.switchMessage(
                        candidate.provider,
                        fromName = previousProvider,
                        failure = lastFailure,
                    )
                }
                firstAttempt = false
                val attemptMessages = if (previousProvider == null) {
                    messages
                } else {
                    Handoff.messagesFor(
                        messages, previousProvider,
                        candidate.provider.displayName,
                    )
                }
                val attemptResult = try {
                    attempt(
                        candidate.provider, candidate.model!!,
                        attemptMessages,
                        alreadyCounted = true,
                    )
                } catch (e: CancellationException) {
                    _switchEvents.value = null
                    throw e
                }
                attemptedFamilies +=
                    UpstreamDedup.familyOf(candidate.model!!.modelId)
                previousProvider = candidate.provider.displayName
                when (attemptResult) {
                    is ChatResult.Success -> {
                        _switchEvents.value = null
                        return attemptResult
                    }
                    is ChatResult.Failure -> {
                        lastFailure = attemptResult.failure
                        if (!FallbackChain.shouldSwitch(
                                attemptResult.failure,
                            )
                        ) {
                            _switchEvents.value = null
                            return attemptResult
                        }
                        if (WaitResumePolicy.isWaitable(
                                attemptResult.failure,
                            )
                        ) {
                            sawWaitableFailure = true
                        }
                    }
                }
            }
            // Round exhausted. Wait only if time can heal it: a
            // waitable failure this round, or a route blocked solely
            // by cooldown/circuit. Permanent-only
            // failures and no-key/no-route states return honestly.
            val waitNow = System.currentTimeMillis()
            val waitable = candidates.mapNotNull { c ->
                FallbackChain.waitableReadyAt(c, waitNow)
                    ?.let { c.provider.displayName to it }
            }
            if (!waitResume || (!sawWaitableFailure && waitable.isEmpty())) {
                _switchEvents.value = null
                return ChatResult.Failure(
                    lastFailure ?: ProviderFailure(
                        ProviderErrorKind.BLOCKED_LOCALLY,
                        "No AI is ready to auto-run right now. " +
                            result.explanation(),
                    ),
                )
            }
            val earliest = waitable.minByOrNull { it.second }
            // Candidates snapshot predates this round's failures;
            // a fresh 429's own cooldown is the truer earliest.
            val failureReadyAt = lastFailure
                ?.takeIf { WaitResumePolicy.isWaitable(it) }
                ?.let {
                    waitNow + maxOf(
                        ErrorClassifier.cooldownMillis(it),
                        (it.rateLimit?.resetAtMillis ?: 0L) - waitNow,
                    )
                }
            val earliestReadyAt = listOfNotNull(
                earliest?.second, failureReadyAt,
            ).minOrNull()
            val waitMs = WaitResumePolicy.waitMillis(
                round = round,
                earliestReadyAtMillis = earliestReadyAt,
                nowMillis = waitNow,
                jitterSeed = liveSettings.selectedProviderId.hashCode()
                    .toLong(),
            )
            waitWithStatus(
                earliest?.first ?: previousProvider
                    ?: chain.firstOrNull()?.provider?.displayName
                    ?: "AI",
                waitMs,
                round,
                isPaused,
            )
            round++
        }
    }

    /**
     * Cancellable wait with plain-words bubble/Activity status.
     * Stop/pause cancels the coroutine, so the wait ends at once.
     * Status re-emits at most every 30 s (no Activity spam).
     */
    private suspend fun waitWithStatus(
        providerName: String,
        waitMs: Long,
        round: Int,
        isPaused: () -> Boolean = { false },
    ) {
        var left = waitMs
        var sinceEmit = Long.MAX_VALUE
        while (left > 0) {
            // Owner pause freezes the wait (nothing fires while
            // paused); resume continues it. Stop cancels outright.
            while (isPaused()) {
                _switchEvents.value =
                    "Paused — will continue after the " +
                        "$providerName limit"
                delay(500L)
            }
            if (sinceEmit >= 30_000L) {
                _switchEvents.value = WaitResumePolicy.statusLine(
                    providerName, left, round,
                )
                sinceEmit = 0L
            }
            val chunk = minOf(left, 1_000L)
            delay(chunk)
            left -= chunk
            sinceEmit += chunk
        }
    }

    /**
     * Phase 13 vision grounding: one frame + one question to a
     * vision-capable provider (Gemini first in the master order, then
     * any owner custom provider marked vision-capable). Only called
     * while the owner is screen-sharing and semantics are empty.
     */
    suspend fun visionChat(
        settings: AppSettings,
        prompt: String,
        imageBase64: String,
        imageMimeType: String = "image/jpeg",
    ): ChatResult = chatMessages(
        settings = settings,
        messages = listOf(
            ChatMessage(
                role = "user",
                content = prompt,
                imageBase64 = imageBase64,
                imageMimeType = imageMimeType,
            ),
        ),
        sensitivity = DataSensitivity.PERSONAL,
        requiredCapabilities = setOf(Capability.TEXT, Capability.VISION),
        // Vision is a sub-step: one round only. The main agent loop
        // call does the unlimited waiting, so grounding never hangs.
        waitResume = false,
    )

    /** True when some keyed, test-passed provider can see images. */
    suspend fun visionReady(settings: AppSettings): Boolean =
        buildChain(
            settings, DataSensitivity.PERSONAL,
            System.currentTimeMillis(),
            setOf(Capability.TEXT, Capability.VISION),
        ).chain.isNotEmpty()

    /**
     * Phase 13 test-before-save: one tiny real request with the
     * ENTERED, unsaved key. Nothing is persisted except the recorded
     * test pass (which only matters once a key is actually saved).
     * Works for catalogue and custom providers alike.
     */
    suspend fun testWithEnteredKey(
        provider: ProviderProfile,
        modelId: String,
        enteredKey: String,
        /** For a not-yet-saved custom provider definition. */
        adapterOverride: ChatAdapter? = null,
    ): ChatResult {
        val model = provider.models.firstOrNull { it.modelId == modelId }
            ?: provider.defaultModel
            ?: return ChatResult.Failure(
                ProviderFailure(
                    ProviderErrorKind.BLOCKED_LOCALLY,
                    "Pick a model first, then test.",
                ),
            )
        if (enteredKey.isBlank()) {
            return ChatResult.Failure(
                ProviderFailure(
                    ProviderErrorKind.BLOCKED_LOCALLY,
                    "Paste your API key first, then test.",
                ),
            )
        }
        val result = attempt(
            provider, model,
            listOf(ChatMessage("user", "Reply with the single word: ok")),
            apiKeyOverride = enteredKey.trim(),
            adapterOverride = adapterOverride,
        )
        if (result is ChatResult.Success &&
            !RefusalDetector.isRefusal(result.response.text)
        ) {
            routingStore.recordTestPass(provider.providerId)
        }
        return result
    }

    /**
     * Phase 13.1 Detect & fetch models for a custom provider: detect
     * OpenAI- vs Anthropic-compatible, fetch GET {base}/models with
     * the entered key (only to the entered host), and return ONLY
     * models usable in the LETSDIVE workflow, best first, for the
     * owner to pick. Fetch failure returns a plain reason and the
     * form falls back to manual model entry. Nothing is saved here;
     * Test of the selected model and Save still follow.
     *
     * Built-in catalogue providers deliberately do not fetch: their
     * models are already curated usable/free-verified, and a raw
     * /models list could surface paid or non-chat models against the
     * zero-spend rule. Fetching is a custom-provider feature.
     */
    suspend fun detectAndFetchModels(
        baseUrl: String,
        enteredKey: String,
        manualShape: app.letsdive.core.provider.CustomApiShape?,
    ): app.letsdive.core.provider.DetectFetchResult {
        val detection = app.letsdive.core.provider.ProviderDetection
        val discovery = app.letsdive.core.provider.ModelDiscovery
        val key = enteredKey.trim()
        val url = app.letsdive.core.provider.CustomProviderRules
            .normaliseBaseUrl(baseUrl)
        if (manualShape != null) {
            val outcome = withContext(Dispatchers.IO) {
                fetchModels(url, key, manualShape)
            }
            val models = if (outcome.httpStatus in 200..299) {
                discovery.discover(outcome.body)
            } else {
                null
            }
            return if (models != null) {
                app.letsdive.core.provider.DetectFetchResult(
                    shape = manualShape,
                    models = models,
                    failureReason = null,
                    message = "${manualShape.label} — " +
                        models.summaryLine() +
                        " Pick one, then Test.",
                )
            } else {
                val reason = app.letsdive.core.provider
                    .DetectFetchResult.failureReasonFor(
                        outcome.httpStatus, parsed = false,
                    )
                app.letsdive.core.provider.DetectFetchResult(
                    shape = manualShape,
                    models = null,
                    failureReason = reason,
                    message = reason,
                )
            }
        }
        val hint = detection.hintFromUrl(url)
        val probe = withContext(Dispatchers.IO) { probeModels(url, key) }
        val decision = detection.decide(hint, probe)
        val models = if (probe.httpStatus in 200..299) {
            discovery.discover(probe.body)
        } else {
            null
        }
        if (models != null && decision.shape != null) {
            return app.letsdive.core.provider.DetectFetchResult(
                shape = decision.shape,
                models = models,
                failureReason = null,
                message = "Detected: ${decision.shape.label} — " +
                    models.summaryLine() + " Pick one, then Test.",
            )
        }
        if (models != null) {
            // Model list answered but shape still ambiguous: fetch
            // again shape-specifically in hint/try order is wasteful;
            // default OpenAI-compatible (most gateways) and let Test
            // prove it, with manual override available.
            val shape = hint ?: app.letsdive.core.provider
                .CustomApiShape.OPENAI_COMPATIBLE
            return app.letsdive.core.provider.DetectFetchResult(
                shape = shape,
                models = models,
                failureReason = null,
                message = "Detected: ${shape.label} — " +
                    models.summaryLine() + " Pick one, then Test. " +
                    "If Test fails, pick the other kind above.",
            )
        }
        val reason = app.letsdive.core.provider.DetectFetchResult
            .failureReasonFor(probe.httpStatus, parsed = false)
        return app.letsdive.core.provider.DetectFetchResult(
            shape = decision.shape ?: hint,
            models = null,
            failureReason = reason,
            message = reason,
        )
    }

    /**
     * Phase 13 Detect & Test for a custom provider: work out
     * OpenAI-compatible vs Anthropic-compatible from the URL, a safe
     * GET /models probe, and minimal 1-word test requests — then
     * report the detected type and whether it connected. The entered
     * key goes only to the host the owner entered. [manualShape]
     * overrides detection when the owner picked a kind themselves.
     * Nothing is saved here; Save still happens after green.
     */
    suspend fun detectAndTestCustom(
        template: app.letsdive.core.provider.CustomProviderDef,
        enteredKey: String,
        manualShape: app.letsdive.core.provider.CustomApiShape?,
    ): app.letsdive.core.provider.ProviderDetection.Result {
        val detection = app.letsdive.core.provider.ProviderDetection
        val key = enteredKey.trim()
        if (manualShape != null) {
            val def = template.copy(shape = manualShape)
            val result = testWithEnteredKey(
                def.toProfile(), def.modelId, key,
                adapterOverride = customAdapterFor(def),
            )
            val connected = result is ChatResult.Success
            return app.letsdive.core.provider.ProviderDetection.Result(
                shape = manualShape,
                connected = connected,
                message = if (connected) {
                    "Connected ✓ (${manualShape.label}) — now Save."
                } else {
                    "Not connected — " +
                        (result as ChatResult.Failure).failure.message
                },
            )
        }
        val hint = detection.hintFromUrl(template.baseUrl)
        val modelsProbe = withContext(Dispatchers.IO) {
            probeModels(template.baseUrl, key)
        }
        // Phase 13.1: suggest only a model usable here, never the
        // raw first entry (which may be an embedding/TTS model).
        val suggestedModel = app.letsdive.core.provider.ModelDiscovery
            .discover(modelsProbe.body)?.autoPick?.id
        val probeDecision = detection.decide(hint, modelsProbe)
        // Try shapes in evidence order; a successful 1-word test is
        // both detection and connection proof.
        val order = if (probeDecision.shape != null &&
            probeDecision.confidence ==
            app.letsdive.core.provider.ProviderDetection.Confidence.CERTAIN
        ) {
            listOf(probeDecision.shape)
        } else {
            detection.tryOrder(hint)
        }
        var openAiOutcome:
            app.letsdive.core.provider.ProviderDetection
                .ProbeOutcome? = null
        var anthropicOutcome:
            app.letsdive.core.provider.ProviderDetection
                .ProbeOutcome? = null
        var lastFailure: String? = null
        for (shape in order) {
            val def = template.copy(shape = shape)
            val result = testWithEnteredKey(
                def.toProfile(), def.modelId, key,
                adapterOverride = customAdapterFor(def),
            )
            when (result) {
                is ChatResult.Success -> {
                    val decision = detection.decide(
                        hint, modelsProbe,
                        openAiTest = if (
                            shape == app.letsdive.core.provider
                                .CustomApiShape.OPENAI_COMPATIBLE
                        ) {
                            app.letsdive.core.provider.ProviderDetection.ProbeOutcome(
                                200, testSucceeded = true,
                            )
                        } else {
                            openAiOutcome
                        },
                        anthropicTest = if (
                            shape == app.letsdive.core.provider
                                .CustomApiShape.ANTHROPIC_COMPATIBLE
                        ) {
                            app.letsdive.core.provider.ProviderDetection.ProbeOutcome(
                                200, testSucceeded = true,
                            )
                        } else {
                            anthropicOutcome
                        },
                    )
                    return app.letsdive.core.provider.ProviderDetection.Result(
                        shape = shape,
                        connected = true,
                        message = detection.detectedLine(
                            decision, connected = true,
                        ),
                        suggestedModelId = suggestedModel,
                    )
                }
                is ChatResult.Failure -> {
                    lastFailure = result.failure.message
                    val outcome = app.letsdive.core.provider.ProviderDetection.ProbeOutcome(
                        httpStatus = result.failure.httpStatus,
                    )
                    if (shape == app.letsdive.core.provider
                            .CustomApiShape.OPENAI_COMPATIBLE
                    ) {
                        openAiOutcome = outcome
                    } else {
                        anthropicOutcome = outcome
                    }
                    // Auth failure in the hinted/certain shape means
                    // shape is right, key/model wrong: don't spray
                    // the other shape with the key unnecessarily.
                    if (result.failure.kind ==
                        ProviderErrorKind.AUTH &&
                        (hint == shape ||
                            probeDecision.confidence ==
                            app.letsdive.core.provider.ProviderDetection.Confidence.CERTAIN)
                    ) {
                        break
                    }
                }
            }
        }
        val decision = detection.decide(
            hint, modelsProbe, openAiOutcome, anthropicOutcome,
        )
        return app.letsdive.core.provider.ProviderDetection.Result(
            shape = decision.shape,
            connected = false,
            message = detection.detectedLine(decision, false) +
                (lastFailure?.let { " ($it)" } ?: ""),
            suggestedModelId = suggestedModel,
        )
    }

    /**
     * Connection test = one tiny real request to the SELECTED provider
     * only (never silently falls back, so "Connected" always means this
     * provider). Bypasses chain ordering, cooldown, auth-skip and the
     * cooldown because the owner explicitly asked; still needs a
     * saved key and still records ledger/health.
     */
    /**
     * v1.6 model team: from every keyed provider's catalogue models,
     * auto-choose best reasoning/main + vision (+voice) with
     * ModelRoles scoring, persist the synced pair, select main.
     * Zero-spend eligible = verified-free/free-limited only; trial
     * voice (owner credit) may fill VOICE only. Test-before-save
     * already happened in Provider Center before this is called.
     */
    suspend fun autoAssignModelTeam() {
        val candidates = ProviderRegistry.ALL
            .filter { runCatching { keyStore.hasKey(it.keyProviderId) }.getOrDefault(false) }
            .flatMap { provider ->
                provider.models.map { model ->
                    val caps = model.capabilities
                    app.letsdive.core.provider.RoleCandidate(
                        usable = app.letsdive.core.provider.UsableModel(
                            model = app.letsdive.core.provider.FetchedModel(
                                id = model.modelId,
                                displayName = model.displayName,
                                contextTokens = model.contextTokens,
                                inputModalities = buildList {
                                    add("text")
                                    if (Capability.VISION in caps) add("image")
                                },
                                outputModalities = listOf("text"),
                                capabilityWords = buildList {
                                    if (Capability.TOOL_CALLING in caps) add("tools")
                                    if (Capability.STRUCTURED_OUTPUT in caps) add("json")
                                    if (Capability.REASONING in caps) add("reasoning")
                                    if (Capability.TTS in caps) add("tts")
                                    if (Capability.TRANSCRIPTION in caps) add("transcription")
                                },
                            ),
                            vision = Capability.VISION in caps,
                            tools = Capability.TOOL_CALLING in caps,
                            json = Capability.STRUCTURED_OUTPUT in caps,
                            unverified = false,
                            score = 0,
                        ),
                        zeroSpendEligible = model.freeStatus ==
                            app.letsdive.core.provider.FreeStatus.VERIFIED_FREE ||
                            model.freeStatus ==
                            app.letsdive.core.provider.FreeStatus.FREE_LIMITED,
                        providerId = provider.providerId,
                    )
                }
            }
        if (candidates.isEmpty()) return
        val team = app.letsdive.core.provider.ModelRoles.assign(candidates)
        fun route(c: app.letsdive.core.provider.RoleCandidate?) =
            c?.let { it.providerId + " · " + it.id } ?: ""
        val repo = app.letsdive.data.SettingsRepository(appContext)
        val voiceRoute = when {
            runCatching { keyStore.hasKey("deepgram") }.getOrDefault(false) ->
                "deepgram · nova-3 + aura-2"
            team.voice != null -> route(team.voice)
            else -> "on this phone"
        }
        repo.setModelPair(route(team.main), route(team.vision), voiceRoute)
        team.main?.let { repo.setSelectedRoute(it.providerId, it.id) }
    }

    suspend fun connectionTest(settings: AppSettings): ChatResult {
        val provider = ProviderRegistry.provider(settings.selectedProviderId)
            ?: return ChatResult.Failure(
                ProviderFailure(
                    ProviderErrorKind.BLOCKED_LOCALLY,
                    "That provider is not in the catalogue.",
                ),
            )
        val model = provider.models.firstOrNull {
            it.modelId == settings.selectedModelId
        } ?: provider.defaultModel
        if (!provider.isChatUsable || model == null) {
            return ChatResult.Failure(
                ProviderFailure(
                    ProviderErrorKind.BLOCKED_LOCALLY,
                    "${provider.displayName} is not connected in this version yet.",
                ),
            )
        }
        val result = attempt(
            provider, model,
            listOf(ChatMessage("user", "Reply with the single word: ok")),
        )
        if (result is ChatResult.Success &&
            !RefusalDetector.isRefusal(result.response.text)
        ) {
            // Recorded Test pass = verification gate for auto-routing.
            routingStore.recordTestPass(provider.providerId)
        }
        return result
    }

    private suspend fun buildChain(
        settings: AppSettings,
        sensitivity: DataSensitivity,
        nowMillis: Long,
        requiredCapabilities: Set<Capability> = setOf(Capability.TEXT),
    ): app.letsdive.core.provider.ChainResult =
        FallbackChain.orderWithReasons(
            candidates = buildCandidates(
                settings, nowMillis, requiredCapabilities,
            ),
            preferredProviderId = settings.selectedProviderId,
            requiredCapabilities = requiredCapabilities,
            sensitivity = sensitivity,
            nowMillis = nowMillis,
        )

    private suspend fun buildCandidates(
        settings: AppSettings,
        nowMillis: Long,
        requiredCapabilities: Set<Capability> = setOf(Capability.TEXT),
    ): List<ChainCandidate> {
        val testPassed = routingStore.testPassedIds()
        val trialEnabled = routingStore.trialEnabledIds()
        val manualOrder = routingStore.manualOrder()
        val accountIdPresent =
            keyStore.hasKey(ProviderRoutingStore.CLOUDFLARE_ACCOUNT_KEY_ID)
        val customDefs = customStore.all()
        val allProviders = ProviderRegistry.CHAT_PROVIDERS +
            customDefs.map { it.toProfile() }
        val candidates = allProviders.map { provider ->
            ChainCandidate(
                provider = provider,
                model = if (provider.providerId == settings.selectedProviderId) {
                    provider.models.firstOrNull {
                        it.modelId == settings.selectedModelId
                    } ?: provider.defaultModel
                } else {
                    provider.defaultModel
                },
                hasKey = keyStore.hasKey(provider.keyProviderId),
                usage = RouteUsage(
                    requestsToday = repository.requestsToday(
                        provider.providerId, nowMillis,
                    ),
                ),
                health = repository.health(provider.providerId),
                testPassed = provider.providerId in testPassed,
                trialEnabled = provider.providerId in trialEnabled,
                accountIdPresent = accountIdPresent,
                manualRank = manualOrder.indexOf(provider.providerId)
                    .takeIf { it >= 0 }
                    ?: customDefs.firstOrNull {
                        it.providerId == provider.providerId
                    }?.chainPosition?.takeIf { it != Int.MAX_VALUE },
            )
        }
        return candidates
    }

    /** One attempt against one provider; records ledger + health. */
    private suspend fun attempt(
        provider: ProviderProfile,
        model: ModelProfile,
        messages: List<ChatMessage>,
        apiKeyOverride: String? = null,
        adapterOverride: ChatAdapter? = null,
        alreadyCounted: Boolean = false,
    ): ChatResult {
        val apiKey = apiKeyOverride
            ?: keyStore.readKey(provider.keyProviderId)
            ?: return ChatResult.Failure(
                ProviderFailure(
                    ProviderErrorKind.BLOCKED_LOCALLY,
                    "No API key saved for ${provider.displayName}. " +
                        "Add your key in Providers.",
                ),
            )
        val adapter = adapterOverride ?: adapterFor(provider)
            ?: return ChatResult.Failure(
                ProviderFailure(
                    ProviderErrorKind.BLOCKED_LOCALLY,
                    "${provider.displayName} is not connected in this version yet.",
                ),
            )
        val request = ChatRequest(modelId = model.modelId, messages = messages)
        // Count this call in the provider's RPM window before firing
        // (chain path already counted atomically in tryAcquire).
        if (!alreadyCounted) {
            val limiter = limiterFor(
                provider, model, repository.health(provider.providerId),
            )
            limiter.recordCall(System.currentTimeMillis())
            saveWindow(provider.providerId, limiter)
        }
        val result = withContext(Dispatchers.IO) { adapter.chat(request, apiKey) }
        // Learn this key's real limits from the response headers,
        // on Test/connect and on every call alike.
        val snapshot = when (result) {
            is ChatResult.Success -> result.response.rateLimit
            is ChatResult.Failure -> result.failure.rateLimit
        }
        if (snapshot != null && !snapshot.isEmpty) {
            limiterFor(provider, model, null)
                .learn(snapshot, System.currentTimeMillis())
        }
        val finishedAt = System.currentTimeMillis()
        when (result) {
            is ChatResult.Success -> {
                val usage = result.response.usage
                record(
                    provider.providerId, model.modelId, "SUCCESS",
                    inputTokens = usage.inputTokens ?: request.estimatedInputTokens(),
                    outputTokens = usage.outputTokens
                        ?: ((result.response.text.length + 3) / 4),
                    estimated = !usage.fromProvider,
                    latencyMs = result.response.latencyMs,
                    nowMillis = finishedAt,
                )
                repository.saveHealth(
                    repository.health(provider.providerId)
                        .withLearned(snapshot)
                        .copy(
                            lastCheckMillis = finishedAt,
                            lastSuccessMillis = finishedAt,
                            lastLatencyMs = result.response.latencyMs,
                            consecutiveFailures = 0,
                            cooldownUntilMillis = 0,
                            lastErrorKind = null,
                        ),
                )
            }
            is ChatResult.Failure -> {
                val failure = result.failure
                record(
                    provider.providerId, model.modelId, failure.kind.name,
                    inputTokens = request.estimatedInputTokens(),
                    outputTokens = 0,
                    estimated = true,
                    latencyMs = null,
                    nowMillis = finishedAt,
                )
                val health = repository.health(provider.providerId)
                    .withLearned(snapshot)
                repository.saveHealth(
                    health.copy(
                        lastCheckMillis = finishedAt,
                        consecutiveFailures = health.consecutiveFailures + 1,
                        cooldownUntilMillis = if (
                            failure.kind == ProviderErrorKind.RATE_LIMITED
                        ) {
                            maxOf(
                                finishedAt +
                                    ErrorClassifier.cooldownMillis(failure),
                                // Provider's own reset wins when later.
                                snapshot?.resetAtMillis ?: 0L,
                            )
                        } else {
                            health.cooldownUntilMillis
                        },
                        // AUTH here marks the provider: FallbackChain
                        // skips it until the key is re-saved (UI clears
                        // health on save) or a manual Test succeeds.
                        lastErrorKind = failure.kind.name,
                    ),
                )
            }
        }
        return result
    }

    /** Cloudflare needs the owner's account ID in the URL path. */
    private fun adapterFor(provider: ProviderProfile): ChatAdapter? {
        if (provider.providerId == "cloudflare-workers-ai") {
            val accountId = keyStore.readKey(
                ProviderRoutingStore.CLOUDFLARE_ACCOUNT_KEY_ID,
            )?.trim().orEmpty()
            if (!accountId.matches(Regex("[A-Za-z0-9_-]{8,64}"))) return null
            return OpenAiCompatibleAdapter(
                providerId = provider.providerId,
                apiHost = "api.cloudflare.com",
                path = "/client/v4/accounts/$accountId/ai/v1/chat/completions",
            )
        }
        customStore.all().firstOrNull {
            it.providerId == provider.providerId
        }?.let { return customAdapterFor(it) }
        return adapters[provider.providerId]
    }

    private suspend fun record(
        providerId: String,
        modelId: String,
        outcome: String,
        inputTokens: Int,
        outputTokens: Int,
        estimated: Boolean,
        latencyMs: Long?,
        nowMillis: Long,
    ) {
        repository.record(
            QuotaLedgerEntity(
                providerId = providerId,
                modelId = modelId,
                epochDay = QuotaMath.epochDay(nowMillis),
                outcome = outcome,
                inputTokens = inputTokens,
                outputTokens = outputTokens,
                tokensEstimated = estimated,
                latencyMs = latencyMs,
                createdAtMillis = nowMillis,
            ),
        )
    }

    companion object {
        /** Shared RPM windows per provider id (see [limiterFor]). */
        private val limiters =
            java.util.concurrent.ConcurrentHashMap<String, RateLimiter>()

        /** Data wipe: forget learned windows in memory + on disk. */
        fun clearRateState(context: Context) {
            limiters.clear()
            runCatching {
                context.applicationContext
                    .getSharedPreferences(
                        "rate_windows", Context.MODE_PRIVATE,
                    )
                    .edit().clear().commit()
            }
        }
    }
}

/** Merge header-learned limits into persisted health (never erase). */
private fun app.letsdive.core.provider.ProviderHealth.withLearned(
    snapshot: RateLimitSnapshot?,
): app.letsdive.core.provider.ProviderHealth {
    if (snapshot == null || snapshot.isEmpty) return this
    return copy(
        learnedRpm = snapshot.learnedRpm ?: learnedRpm,
        learnedRpd = snapshot.learnedRpd ?: learnedRpd,
        limitResetAtMillis = snapshot.resetAtMillis
            ?: limitResetAtMillis,
        remainingRequests = snapshot.remainingRequests
            ?: remainingRequests,
    )
}
