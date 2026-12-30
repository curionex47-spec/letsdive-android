package app.letsdive.provider

import app.letsdive.core.provider.ChatAdapter
import app.letsdive.core.provider.ChatJson
import app.letsdive.core.provider.ChatRequest
import app.letsdive.core.provider.ChatResult
import app.letsdive.core.provider.ErrorClassifier
import app.letsdive.core.provider.ProviderErrorKind
import app.letsdive.core.provider.ProviderFailure
import app.letsdive.core.provider.RateLimitHeaders
import app.letsdive.core.provider.RetryPolicy
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Real OpenAI-compatible chat adapter over [HttpURLConnection] (no new
 * dependency). Reused only for providers whose official docs verify an
 * OpenAI-compatible chat endpoint (see ProviderCatalogue): OpenRouter,
 * Gemini, Groq, SambaNova, Cohere, Z.AI, Cerebras, NVIDIA NIM,
 * Scaleway, OpenTyphoon, Requesty, AnyAPI, Merkium, LLM7,
 * Api.Airforce and UnoRouter. Cloudflare Workers AI and Alibaba Model
 * Studio also document compatible endpoints but need an account /
 * workspace ID in the URL, so they stay registry-only.
 *
 * Safety properties:
 * - Endpoint is pinned to the provider's official HTTPS host from the
 *   registry; any other host is refused before connecting.
 * - Redirects are never followed, so the Authorization header can never be
 *   replayed to a different origin.
 * - The API key travels only in the Authorization header, only to that
 *   host, and is never logged or included in errors.
 * - Timeouts are bounded; retries are transient-only, max
 *   [RetryPolicy.MAX_RETRIES], with backoff. 429/auth/bad-request never retry.
 * - Streaming is NOT implemented in Phase 5 (request sends stream=false);
 *   recorded as NOT RUN in docs rather than faked.
 */
class OpenAiCompatibleAdapter(
    override val providerId: String,
    private val apiHost: String,
    private val path: String,
    private val apiPort: Int = -1,
    private val sleeper: (Long) -> Unit = { Thread.sleep(it) },
    private val clock: () -> Long = { System.currentTimeMillis() },
) : ChatAdapter {

    override fun chat(request: ChatRequest, apiKey: String): ChatResult {
        val url = URL("https", apiHost, apiPort, path)
        if (url.protocol != "https" || url.host != apiHost || url.port != apiPort) {
            return ChatResult.Failure(
                ProviderFailure(
                    ProviderErrorKind.BLOCKED_LOCALLY,
                    "Endpoint host is not the pinned official host; request refused locally.",
                ),
            )
        }
        var attempt = 0
        while (true) {
            val result = singleAttempt(url, request, apiKey)
            if (result is ChatResult.Success) return result
            val failure = (result as ChatResult.Failure).failure
            if (!RetryPolicy.shouldRetry(failure, attempt)) return result
            sleeper(RetryPolicy.backoffMillis(attempt))
            attempt++
        }
    }

    private fun singleAttempt(url: URL, request: ChatRequest, apiKey: String): ChatResult {
        val started = clock()
        var connection: HttpURLConnection? = null
        return try {
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = false
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Authorization", "Bearer $apiKey")
                setRequestProperty("Accept", "application/json")
            }
            val body = ChatJson.buildRequestBody(request).toByteArray(Charsets.UTF_8)
            connection.outputStream.use { it.write(body) }
            val status = connection.responseCode
            val latency = clock() - started
            if (status in 300..399) {
                // Never follow a redirect with an auth header attached.
                return ChatResult.Failure(
                    ProviderFailure(
                        ProviderErrorKind.BAD_REQUEST,
                        "Provider attempted a redirect (HTTP $status); refused " +
                            "so credentials are never sent to another origin.",
                        status,
                    ),
                )
            }
            if (status !in 200..299) {
                // Drain a bounded error body for classification only; its
                // contents are never surfaced verbatim (may echo input).
                runCatching {
                    connection.errorStream?.use {
                        app.letsdive.core.security.BoundedRead.bytes(it, 65_536)
                    }
                }
                return ChatResult.Failure(
                    ErrorClassifier.fromHttpStatus(
                        status, connection.getHeaderField("Retry-After"),
                        RateLimitHeaders.parse(
                            connection.rateLimitHeaderMap(), clock(),
                        ),
                    ),
                )
            }
            val text = connection.inputStream.use {
                // Bounded: an oversized/hostile response cannot OOM the app.
                val bytes = app.letsdive.core.security.BoundedRead.bytes(
                    it, MAX_RESPONSE_BYTES.toLong(),
                ) ?: return ChatResult.Failure(
                    ProviderFailure(
                        ProviderErrorKind.BAD_REQUEST,
                        "Provider response exceeded $MAX_RESPONSE_BYTES bytes; refused.",
                        status,
                    ),
                )
                String(bytes, Charsets.UTF_8)
            }
            val parsed = ChatJson.parseResponse(text, latency)
            if (parsed is ChatResult.Success) {
                ChatResult.Success(
                    parsed.response.copy(
                        rateLimit = RateLimitHeaders.parse(
                            connection.rateLimitHeaderMap(), clock(),
                        ),
                    ),
                )
            } else {
                parsed
            }
        } catch (e: IOException) {
            ChatResult.Failure(ErrorClassifier.fromIo(e.message))
        } catch (e: Exception) {
            ChatResult.Failure(ErrorClassifier.fromIo(e.message))
        } finally {
            connection?.disconnect()
        }
    }

    companion object {
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 60_000
        const val MAX_RESPONSE_BYTES = 2_000_000
        const val MAX_ERROR_BYTES = 65_536

        fun openRouter(): OpenAiCompatibleAdapter = OpenAiCompatibleAdapter(
            providerId = "openrouter",
            apiHost = "openrouter.ai",
            path = "/api/v1/chat/completions",
        )

        fun groq(): OpenAiCompatibleAdapter = OpenAiCompatibleAdapter(
            providerId = "groq",
            apiHost = "api.groq.com",
            path = "/openai/v1/chat/completions",
        )

        /**
         * Build an adapter from a catalogue entry whose verified
         * endpoint is a plain https URL on its pinned host (no
         * {account_id}/{WorkspaceId} placeholders).
         */
        fun fromCatalogue(
            provider: app.letsdive.core.provider.ProviderProfile,
        ): OpenAiCompatibleAdapter? {
            val endpoint = provider.endpoint ?: return null
            if (!endpoint.startsWith("https://") || '{' in endpoint) return null
            val url = runCatching { URL(endpoint) }.getOrNull() ?: return null
            if (url.host != provider.apiHost) return null
            return OpenAiCompatibleAdapter(
                providerId = provider.providerId,
                apiHost = provider.apiHost,
                path = url.path,
            )
        }
    }
}

/** All chat adapters for catalogue providers verified compatible. */
object ChatAdapters {
    fun all(): Map<String, ChatAdapter> =
        app.letsdive.core.provider.ProviderRegistry.CHAT_PROVIDERS
            .mapNotNull { provider ->
                OpenAiCompatibleAdapter.fromCatalogue(provider)
                    ?.let { provider.providerId to it }
            }
            .toMap()
}

/** Flatten response headers for rate-limit learning (names lowercased later). */
internal fun HttpURLConnection.rateLimitHeaderMap(): Map<String, String> =
    headerFields.entries
        .filter { it.key != null }
        .associate { it.key to (it.value.firstOrNull() ?: "") }
