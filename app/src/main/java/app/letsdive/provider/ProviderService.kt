package app.letsdive.provider

import android.content.Context
import app.letsdive.core.provider.Capability
import app.letsdive.core.provider.ChatAdapter
import app.letsdive.core.provider.ChatMessage
import app.letsdive.core.provider.ChatRequest
import app.letsdive.core.provider.ChatResult
import app.letsdive.core.provider.DataSensitivity
import app.letsdive.core.provider.ErrorClassifier
import app.letsdive.core.provider.ProviderErrorKind
import app.letsdive.core.provider.ProviderFailure
import app.letsdive.core.provider.ProviderRegistry
import app.letsdive.core.provider.ProviderRouter
import app.letsdive.core.provider.QuotaMath
import app.letsdive.core.provider.RouteUsage
import app.letsdive.core.provider.RoutingDecision
import app.letsdive.core.provider.RoutingRequest
import app.letsdive.core.provider.toRoute
import app.letsdive.core.zerospend.Decision
import app.letsdive.core.zerospend.ZeroSpendFirewall
import app.letsdive.data.AppSettings
import app.letsdive.data.LetsdiveDatabase
import app.letsdive.data.ProviderRepository
import app.letsdive.data.QuotaLedgerEntity
import app.letsdive.data.SecureKeyStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Orchestration for one provider call (spec §8.3-8.5, Phase 5 exit criteria).
 *
 * Order of operations, every time, with no bypass:
 * 1. Router selects among registry routes (capability/privacy/firewall/
 *    cooldown/health). No usable verified-free route ⇒ Paused, no network.
 * 2. API key must exist in [SecureKeyStore]; absent ⇒ honest local failure.
 * 3. Zero-Spend Firewall re-evaluated immediately before sending with the
 *    freshest local ledger count (pre-flight). Block ⇒ ledger records
 *    BLOCKED_LOCALLY, no network call is made.
 * 4. Adapter call on IO. Outcome + token counts (provider-reported or
 *    labelled estimate) + latency recorded in the quota ledger; health and
 *    429 cooldown updated. Prompt/response text is never stored.
 *
 * There is deliberately no code path that retries on a paid route, raises a
 * cap automatically, or sends a request after a firewall Block.
 */
class ProviderService(
    context: Context,
    private val adapters: Map<String, ChatAdapter> = mapOf(
        "openrouter" to OpenAiCompatibleAdapter.openRouter(),
        "groq" to OpenAiCompatibleAdapter.groq(),
    ),
) {
    private val appContext = context.applicationContext
    private val repository = ProviderRepository(
        LetsdiveDatabase.get(appContext).providerDao(),
    )
    private val keyStore = SecureKeyStore(appContext)

    suspend fun chat(
        settings: AppSettings,
        prompt: String,
        sensitivity: DataSensitivity = DataSensitivity.PERSONAL,
        nowMillis: Long = System.currentTimeMillis(),
    ): ChatResult = chatMessages(
        settings, listOf(ChatMessage("user", prompt)), sensitivity, nowMillis,
    )

    /** Multi-message variant (agent loop system+user protocol). Same
     *  routing, firewall pre-flight, ledger and health recording. */
    suspend fun chatMessages(
        settings: AppSettings,
        messages: List<ChatMessage>,
        sensitivity: DataSensitivity = DataSensitivity.PERSONAL,
        nowMillis: Long = System.currentTimeMillis(),
    ): ChatResult {
        val usageByProvider = ProviderRegistry.ALL.associate { provider ->
            provider.providerId to RouteUsage(
                requestsToday = repository.requestsToday(provider.providerId, nowMillis),
                localDailyCap = settings.providerDailyCap,
                reserveRequests = settings.providerReserveRequests,
            )
        }
        val healthByProvider = ProviderRegistry.ALL.associate { provider ->
            provider.providerId to repository.health(provider.providerId)
        }
        val decision = ProviderRouter.route(
            request = RoutingRequest(
                requiredCapabilities = setOf(Capability.TEXT),
                sensitivity = sensitivity,
                preferredProviderId = settings.selectedProviderId,
            ),
            providers = ProviderRegistry.ALL,
            usageByProvider = usageByProvider,
            healthByProvider = healthByProvider,
            zeroSpendEnabled = settings.zeroSpendEnabled,
            nowMillis = nowMillis,
        )
        val selected = when (decision) {
            is RoutingDecision.Paused -> return ChatResult.Failure(
                ProviderFailure(
                    ProviderErrorKind.BLOCKED_LOCALLY,
                    decision.reasons.first(),
                ),
            )
            is RoutingDecision.Selected -> decision
        }
        val provider = selected.provider
        val model = selected.model

        val apiKey = keyStore.readKey(provider.providerId)
            ?: return ChatResult.Failure(
                ProviderFailure(
                    ProviderErrorKind.BLOCKED_LOCALLY,
                    "No API key saved for ${provider.displayName}. Add your own " +
                        "free key in Provider Center — never paste it into chat.",
                ),
            )

        // Pre-flight firewall with the freshest ledger count.
        val freshUsage = RouteUsage(
            requestsToday = repository.requestsToday(provider.providerId, nowMillis),
            localDailyCap = settings.providerDailyCap,
            reserveRequests = settings.providerReserveRequests,
        )
        when (val d = ZeroSpendFirewall.evaluate(
            model.toRoute(provider.providerId, freshUsage),
            settings.zeroSpendEnabled, nowMillis,
        )) {
            is Decision.Block -> {
                record(provider.providerId, model.modelId, "BLOCKED_LOCALLY",
                    0, 0, estimated = true, latencyMs = null, nowMillis)
                return ChatResult.Failure(
                    ProviderFailure(ProviderErrorKind.BLOCKED_LOCALLY, d.explanation),
                )
            }
            Decision.Allow -> Unit
        }

        val adapter = adapters[provider.providerId]
            ?: return ChatResult.Failure(
                ProviderFailure(
                    ProviderErrorKind.BLOCKED_LOCALLY,
                    "No adapter implemented for ${provider.displayName} in this build.",
                ),
            )
        val request = ChatRequest(
            modelId = model.modelId,
            messages = messages,
        )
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
                        lastErrorKind = failure.kind.name,
                    ),
                )
            }
        }
        return result
    }

    /** Connection test = one tiny real request through the full pipeline. */
    suspend fun connectionTest(settings: AppSettings): ChatResult =
        chat(settings, prompt = "Reply with the single word: ok")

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
