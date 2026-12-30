package app.letsdive.provider

import android.content.Context
import app.letsdive.core.provider.AnthropicJson
import app.letsdive.core.provider.ChatAdapter
import app.letsdive.core.provider.ChatRequest
import app.letsdive.core.provider.ChatResult
import app.letsdive.core.provider.CustomApiShape
import app.letsdive.core.provider.CustomProviderDef
import app.letsdive.core.provider.ErrorClassifier
import app.letsdive.core.provider.ProviderErrorKind
import app.letsdive.core.provider.ProviderFailure
import app.letsdive.core.provider.RateLimitHeaders
import app.letsdive.core.provider.RetryPolicy
import app.letsdive.core.provider.modelsUrl
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONArray
import org.json.JSONObject

/**
 * Phase 13 custom providers (owner directive): any base URL + key +
 * model, OpenAI-compatible or Anthropic-compatible, tested before
 * saving and joined to the fallback chain at the owner's position.
 *
 * Definitions live in private SharedPreferences; keys live only in
 * SecureKeyStore (Keystore AES-GCM), keyed by provider id. Same
 * safety properties as the catalogue adapters: pinned HTTPS host (the
 * host the owner entered), redirects never followed with a key
 * attached, bounded reads/timeouts, transient-only retries, key never
 * logged or echoed.
 */
class CustomProviderStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("custom_providers", Context.MODE_PRIVATE)

    fun all(): List<CustomProviderDef> {
        val raw = prefs.getString(KEY_DEFS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                CustomProviderDef(
                    providerId = o.optString("id"),
                    displayName = o.optString("name"),
                    baseUrl = o.optString("baseUrl"),
                    shape = runCatching {
                        CustomApiShape.valueOf(o.optString("shape"))
                    }.getOrDefault(CustomApiShape.OPENAI_COMPATIBLE),
                    modelId = o.optString("modelId"),
                    chainPosition = o.optInt(
                        "chainPosition", Int.MAX_VALUE,
                    ),
                    visionCapable = o.optBoolean("vision", false),
                ).takeIf {
                    it.providerId.isNotBlank() &&
                        it.baseUrl.startsWith("https://") &&
                        it.modelId.isNotBlank()
                }
            }
        }.getOrDefault(emptyList())
    }

    fun save(def: CustomProviderDef) {
        val next = all().filter { it.providerId != def.providerId } + def
        write(next)
    }

    fun remove(providerId: String) {
        write(all().filter { it.providerId != providerId })
    }

    private fun write(defs: List<CustomProviderDef>) {
        val array = JSONArray()
        defs.forEach { def ->
            array.put(
                JSONObject()
                    .put("id", def.providerId)
                    .put("name", def.displayName)
                    .put("baseUrl", def.baseUrl)
                    .put("shape", def.shape.name)
                    .put("modelId", def.modelId)
                    .put("chainPosition", def.chainPosition)
                    .put("vision", def.visionCapable),
            )
        }
        prefs.edit().putString(KEY_DEFS, array.toString()).apply()
    }

    private companion object {
        const val KEY_DEFS = "defs"
    }
}

/** Adapter for one custom provider definition, either wire shape. */
fun customAdapterFor(def: CustomProviderDef): ChatAdapter =
    when (def.shape) {
        CustomApiShape.OPENAI_COMPATIBLE -> OpenAiCompatibleAdapter(
            providerId = def.providerId,
            apiHost = def.apiHost,
            path = def.endpointPath,
            apiPort = def.apiPort,
        )
        CustomApiShape.ANTHROPIC_COMPATIBLE -> AnthropicCompatibleAdapter(
            providerId = def.providerId,
            apiHost = def.apiHost,
            path = def.endpointPath,
            apiPort = def.apiPort,
        )
    }

/**
 * Anthropic Messages API adapter: POST {base}/v1/messages with
 * `x-api-key` + `anthropic-version` headers. Body/parse shape lives
 * in [AnthropicJson] (JVM-tested); this class is HTTP only.
 */
class AnthropicCompatibleAdapter(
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
                    "Endpoint host is not the host you entered; " +
                        "request refused locally.",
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

    private fun singleAttempt(
        url: URL,
        request: ChatRequest,
        apiKey: String,
    ): ChatResult {
        val started = clock()
        var connection: HttpURLConnection? = null
        return try {
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = OpenAiCompatibleAdapter.CONNECT_TIMEOUT_MS
                readTimeout = OpenAiCompatibleAdapter.READ_TIMEOUT_MS
                instanceFollowRedirects = false
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("x-api-key", apiKey)
                setRequestProperty(
                    "anthropic-version",
                    AnthropicJson.VERSION_HEADER_VALUE,
                )
                setRequestProperty("Accept", "application/json")
            }
            val body = AnthropicJson.buildRequestBody(request)
                .toByteArray(Charsets.UTF_8)
            connection.outputStream.use { it.write(body) }
            val status = connection.responseCode
            val latency = clock() - started
            if (status in 300..399) {
                return ChatResult.Failure(
                    ProviderFailure(
                        ProviderErrorKind.BAD_REQUEST,
                        "Provider attempted a redirect (HTTP $status); " +
                            "refused so your key is never sent to " +
                            "another origin.",
                        status,
                    ),
                )
            }
            if (status !in 200..299) {
                runCatching {
                    connection.errorStream?.use {
                        app.letsdive.core.security.BoundedRead.bytes(
                            it, 65_536,
                        )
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
                val bytes = app.letsdive.core.security.BoundedRead.bytes(
                    it,
                    OpenAiCompatibleAdapter.MAX_RESPONSE_BYTES.toLong(),
                ) ?: return ChatResult.Failure(
                    ProviderFailure(
                        ProviderErrorKind.BAD_REQUEST,
                        "Provider response was too large; refused.",
                        status,
                    ),
                )
                String(bytes, Charsets.UTF_8)
            }
            val parsed = AnthropicJson.parseResponse(text, latency)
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
}

/**
 * Safe detection probe: GET {base}/models on the host the owner
 * entered, key in auth headers only (both common header names, so
 * either shape can answer), no redirects, bounded body. No tokens
 * spent. Returns status + bounded body for shape interpretation.
 */
fun probeModels(
    baseUrl: String,
    enteredKey: String,
): app.letsdive.core.provider.ProviderDetection.ProbeOutcome {
    val urlText = app.letsdive.core.provider.ProviderDetection
        .modelsUrl(baseUrl)
    val host = app.letsdive.core.provider.CustomProviderRules
        .hostOf(urlText)
    val url = runCatching { URL(urlText) }.getOrNull()
        ?: return app.letsdive.core.provider.ProviderDetection
            .ProbeOutcome(null)
    if (url.protocol != "https" || url.host != host) {
        return app.letsdive.core.provider.ProviderDetection
            .ProbeOutcome(null)
    }
    var connection: HttpURLConnection? = null
    return try {
        connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = OpenAiCompatibleAdapter.CONNECT_TIMEOUT_MS
            readTimeout = 20_000
            instanceFollowRedirects = false
            setRequestProperty("Authorization", "Bearer $enteredKey")
            setRequestProperty("x-api-key", enteredKey)
            setRequestProperty(
                "anthropic-version",
                AnthropicJson.VERSION_HEADER_VALUE,
            )
            setRequestProperty("Accept", "application/json")
        }
        val status = connection.responseCode
        val stream = if (status in 200..299) {
            connection.inputStream
        } else {
            connection.errorStream
        }
        val body = stream?.use {
            // Model lists can be long (gateways list hundreds);
            // still strictly bounded.
            app.letsdive.core.security.BoundedRead.bytes(
                it, MAX_MODELS_BYTES,
            )?.let { bytes -> String(bytes, Charsets.UTF_8) }
        } ?: ""
        app.letsdive.core.provider.ProviderDetection.ProbeOutcome(
            httpStatus = status,
            body = body,
        )
    } catch (e: Exception) {
        app.letsdive.core.provider.ProviderDetection.ProbeOutcome(null)
    } finally {
        connection?.disconnect()
    }
}

/** Hard cap for a /models reply body (4 MiB). */
const val MAX_MODELS_BYTES: Long = 4L * 1024 * 1024

/**
 * Phase 13.1 model fetch for a known shape: GET {base}/models with
 * only that shape's auth headers — OpenAI-compatible
 * `Authorization: Bearer`, Anthropic-compatible `x-api-key` +
 * `anthropic-version`. Key goes only to the host the owner entered,
 * redirects never followed, body/time bounded. Anthropic lists are
 * paginated (`has_more`/`last_id`); up to 3 pages are merged.
 * Returns status + body (merged `data` array when paginated) for
 * [app.letsdive.core.provider.ModelDiscovery] to classify.
 */
fun fetchModels(
    baseUrl: String,
    enteredKey: String,
    shape: CustomApiShape,
): app.letsdive.core.provider.ProviderDetection.ProbeOutcome {
    val first = fetchModelsPage(baseUrl, enteredKey, shape, null)
    if (shape != CustomApiShape.ANTHROPIC_COMPATIBLE ||
        first.httpStatus !in 200..299
    ) {
        return first
    }
    // Merge Anthropic pages: {"data":[…],"has_more":true,"last_id":…}
    val ids = mutableListOf<JSONObject>()
    var page = first
    var pages = 0
    while (pages < 3) {
        val root = runCatching { JSONObject(page.body) }.getOrNull()
            ?: break
        val data = root.optJSONArray("data") ?: break
        for (i in 0 until data.length()) {
            data.optJSONObject(i)?.let { ids += it }
        }
        pages++
        if (!root.optBoolean("has_more", false)) break
        val lastId = root.optString("last_id").takeIf { it.isNotBlank() }
            ?: break
        page = fetchModelsPage(baseUrl, enteredKey, shape, lastId)
        if (page.httpStatus !in 200..299) break
    }
    if (ids.isEmpty()) return first
    val merged = JSONObject().put(
        "data",
        JSONArray().also { array -> ids.forEach { array.put(it) } },
    )
    return app.letsdive.core.provider.ProviderDetection.ProbeOutcome(
        httpStatus = 200,
        body = merged.toString(),
    )
}

private fun fetchModelsPage(
    baseUrl: String,
    enteredKey: String,
    shape: CustomApiShape,
    afterId: String?,
): app.letsdive.core.provider.ProviderDetection.ProbeOutcome {
    var urlText = app.letsdive.core.provider.ProviderDetection
        .modelsUrl(baseUrl)
    if (afterId != null) {
        urlText += "?after_id=" +
            java.net.URLEncoder.encode(afterId, "UTF-8") + "&limit=100"
    }
    val host = app.letsdive.core.provider.CustomProviderRules
        .hostOf(urlText)
    val url = runCatching { URL(urlText) }.getOrNull()
        ?: return app.letsdive.core.provider.ProviderDetection
            .ProbeOutcome(null)
    if (url.protocol != "https" || url.host != host) {
        return app.letsdive.core.provider.ProviderDetection
            .ProbeOutcome(null)
    }
    var connection: HttpURLConnection? = null
    return try {
        connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = OpenAiCompatibleAdapter.CONNECT_TIMEOUT_MS
            readTimeout = 20_000
            instanceFollowRedirects = false
            when (shape) {
                CustomApiShape.OPENAI_COMPATIBLE ->
                    setRequestProperty(
                        "Authorization", "Bearer $enteredKey",
                    )
                CustomApiShape.ANTHROPIC_COMPATIBLE -> {
                    setRequestProperty("x-api-key", enteredKey)
                    setRequestProperty(
                        "anthropic-version",
                        AnthropicJson.VERSION_HEADER_VALUE,
                    )
                }
            }
            setRequestProperty("Accept", "application/json")
        }
        val status = connection.responseCode
        val stream = if (status in 200..299) {
            connection.inputStream
        } else {
            connection.errorStream
        }
        val body = stream?.use {
            app.letsdive.core.security.BoundedRead.bytes(
                it, MAX_MODELS_BYTES,
            )?.let { bytes -> String(bytes, Charsets.UTF_8) }
        } ?: ""
        app.letsdive.core.provider.ProviderDetection.ProbeOutcome(
            httpStatus = status,
            body = body,
        )
    } catch (e: Exception) {
        app.letsdive.core.provider.ProviderDetection.ProbeOutcome(null)
    } finally {
        connection?.disconnect()
    }
}
