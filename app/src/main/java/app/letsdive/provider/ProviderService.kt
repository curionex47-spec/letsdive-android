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
import app.letsdive.core.provider.RouteUsage
import app.letsdive.data.AppSettings
import app.letsdive.data.LetsdiveDatabase
import app.letsdive.data.ProviderRepository
import app.letsdive.data.QuotaLedgerEntity
import app.letsdive.data.SecureKeyStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
 * - A local daily limit (owner setting, plus published free quotas)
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
    ): ChatResult = chatMessages(
        settings, listOf(ChatMessage("user", prompt)), sensitivity,
        nowMillis, localAskApprovedCloud,
    )

    /** Multi-message variant (agent loop system+user protocol). */
    suspend fun chatMessages(
        settings: AppSettings,
        messages: List<ChatMessage>,
        sensitivity: DataSensitivity = DataSensitivity.PERSONAL,
        nowMillis: Long = System.currentTimeMillis(),
        localAskApprovedCloud: Boolean = false,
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
        val result = buildChain(settings, sensitivity, nowMillis)
        lastRoutingExplanation = result.explanation()
        val chain = result.chain
        if (chain.isEmpty()) {
            return ChatResult.Failure(
                ProviderFailure(
                    ProviderErrorKind.BLOCKED_LOCALLY,
                    "No AI is ready to auto-run right now. " +
                        result.explanation(),
                ),
            )
        }
        var lastFailure: ProviderFailure? = null
        var previousProvider: String? = null
        val attemptedFamilies = mutableSetOf<String>()
        for ((index, candidate) in chain.withIndex()) {
            // Upstream dedup: never re-try the same upstream model
            // family via another gateway in the same task.
            if (UpstreamDedup.shouldSkip(
                    candidate.provider.providerId,
                    candidate.model!!.modelId,
                    attemptedFamilies,
                )
            ) {
                continue
            }
            if (index > 0) {
                _switchEvents.value =
                    FallbackChain.switchMessage(candidate.provider)
            }
            val attemptMessages = if (previousProvider == null) {
                messages
            } else {
                Handoff.messagesFor(
                    messages, previousProvider,
                    candidate.provider.displayName,
                )
            }
            val attemptResult = try {
                attempt(candidate.provider, candidate.model!!, attemptMessages)
            } catch (e: CancellationException) {
                // Cancellation is never bypassed by switching.
                _switchEvents.value = null
                throw e
            }
            attemptedFamilies +=
                UpstreamDedup.familyOf(candidate.model!!.modelId)
            previousProvider = candidate.provider.displayName
            when (attemptResult) {
                is ChatResult.Success -> {
                    attemptResult.response.actualModelId?.let {
                        attemptedFamilies += UpstreamDedup.familyOf(it)
                    }
                    _switchEvents.value = null
                    // A refusal is returned as-is, never bypassed by
                    // trying another provider.
                    return attemptResult
                }
                is ChatResult.Failure -> {
                    lastFailure = attemptResult.failure
                    if (!FallbackChain.shouldSwitch(attemptResult.failure)) {
                        _switchEvents.value = null
                        return attemptResult
                    }
                }
            }
        }
        _switchEvents.value = null
        return ChatResult.Failure(
            lastFailure ?: ProviderFailure(
                ProviderErrorKind.BLOCKED_LOCALLY,
                "No connected AI could answer right now.",
            ),
        )
    }

    /**
     * Connection test = one tiny real request to the SELECTED provider
     * only (never silently falls back, so "Connected" always means this
     * provider). Bypasses chain ordering, cooldown, auth-skip and the
     * daily limit because the owner explicitly asked; still needs a
     * saved key and still records ledger/health.
     */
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
    ): app.letsdive.core.provider.ChainResult {
        val testPassed = routingStore.testPassedIds()
        val trialEnabled = routingStore.trialEnabledIds()
        val manualOrder = routingStore.manualOrder()
        val accountIdPresent =
            keyStore.hasKey(ProviderRoutingStore.CLOUDFLARE_ACCOUNT_KEY_ID)
        val candidates = ProviderRegistry.CHAT_PROVIDERS.map { provider ->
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
                    localDailyCap = settings.providerDailyCap,
                    reserveRequests = settings.providerReserveRequests,
                ),
                health = repository.health(provider.providerId),
                testPassed = provider.providerId in testPassed,
                trialEnabled = provider.providerId in trialEnabled,
                accountIdPresent = accountIdPresent,
                manualRank = manualOrder.indexOf(provider.providerId)
                    .takeIf { it >= 0 },
            )
        }
        return FallbackChain.orderWithReasons(
            candidates = candidates,
            preferredProviderId = settings.selectedProviderId,
            requiredCapabilities = setOf(Capability.TEXT),
            sensitivity = sensitivity,
            nowMillis = nowMillis,
        )
    }

    /** One attempt against one provider; records ledger + health. */
    private suspend fun attempt(
        provider: ProviderProfile,
        model: ModelProfile,
        messages: List<ChatMessage>,
    ): ChatResult {
        val apiKey = keyStore.readKey(provider.keyProviderId)
            ?: return ChatResult.Failure(
                ProviderFailure(
                    ProviderErrorKind.BLOCKED_LOCALLY,
                    "No API key saved for ${provider.displayName}. " +
                        "Add your key in Providers.",
                ),
            )
        val adapter = adapterFor(provider)
            ?: return ChatResult.Failure(
                ProviderFailure(
                    ProviderErrorKind.BLOCKED_LOCALLY,
                    "${provider.displayName} is not connected in this version yet.",
                ),
            )
        val request = ChatRequest(modelId = model.modelId, messages = messages)
        val result = withContext(Dispatchers.IO) { adapter.chat(request, apiKey) }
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
                    repository.health(provider.providerId).copy(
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
                repository.saveHealth(
                    health.copy(
                        lastCheckMillis = finishedAt,
                        consecutiveFailures = health.consecutiveFailures + 1,
                        cooldownUntilMillis = if (
                            failure.kind == ProviderErrorKind.RATE_LIMITED
                        ) {
                            finishedAt + ErrorClassifier.cooldownMillis(failure)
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
}
