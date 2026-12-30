package app.letsdive.core.provider

/**
 * Provider-neutral chat contract, error classification, quota-ledger math and
 * secret redaction (spec §8.3-8.5, §15.4). Pure Kotlin, JVM-tested.
 * No type here can carry an API key into a log/journal: [ChatRequest] has no
 * key field, and [Redactor] scrubs key-shaped strings from any text that is
 * recorded.
 */

/**
 * One chat message. [imageBase64] is set only for vision grounding
 * (Phase 13): a downscaled screenshot frame the owner is already
 * screen-sharing, sent to a vision-capable provider so the agent can
 * find the exact thing to tap when the accessibility tree is empty.
 * Never a password screen; never stored.
 */
data class ChatMessage(
    val role: String,
    val content: String,
    val imageBase64: String? = null,
    val imageMimeType: String = "image/jpeg",
)

data class ChatRequest(
    val modelId: String,
    val messages: List<ChatMessage>,
    val maxOutputTokens: Int = 1024,
    val temperature: Double = 0.2,
) {
    /** Rough local token estimate (~4 chars/token), labelled an estimate. */
    fun estimatedInputTokens(): Int =
        messages.sumOf { (it.content.length + 3) / 4 + 4 }
}

data class TokenUsage(
    val inputTokens: Int? = null,
    val outputTokens: Int? = null,
    val totalTokens: Int? = null,
    /** True when numbers came from the provider response, false = local estimate. */
    val fromProvider: Boolean = false,
)

data class ChatResponse(
    val text: String,
    /** Model the provider says actually answered (routers may substitute). */
    val actualModelId: String?,
    val usage: TokenUsage,
    val latencyMs: Long,
    /** Rate limits this response's headers taught us (v1.5.1). */
    val rateLimit: RateLimitSnapshot? = null,
)

enum class ProviderErrorKind {
    /** 401/403 — bad/missing key or forbidden model. Permanent until owner acts. */
    AUTH,
    /** 429 — rate limit / quota. Cool down; never retry-storm, never pay. */
    RATE_LIMITED,
    /** 400/404/422 — malformed request or unknown model. Permanent. */
    BAD_REQUEST,
    /** 5xx / timeout / IO — transient; bounded retry allowed. */
    TRANSIENT,
    /** Response could not be parsed. Permanent for this request shape. */
    MALFORMED_RESPONSE,
    /** Blocked locally before any network call (quota/no key). */
    BLOCKED_LOCALLY,
    /** Provider safety refusal. NEVER bypassed by switching providers. */
    SAFETY_REFUSAL,
}

data class ProviderFailure(
    val kind: ProviderErrorKind,
    val message: String,
    val httpStatus: Int? = null,
    val retryAfterMillis: Long? = null,
    /** Rate limits this response's headers taught us (v1.5.1). */
    val rateLimit: RateLimitSnapshot? = null,
) {
    val retryable: Boolean get() = kind == ProviderErrorKind.TRANSIENT
}

sealed interface ChatResult {
    data class Success(val response: ChatResponse) : ChatResult
    data class Failure(val failure: ProviderFailure) : ChatResult
}

/**
 * One provider adapter. Implementations receive the key only at call time,
 * must send it only to the provider's pinned official host over HTTPS, must
 * not log it, and must classify every failure.
 */
interface ChatAdapter {
    val providerId: String
    fun chat(request: ChatRequest, apiKey: String): ChatResult
}

/** Deterministic fake for tests and offline UI states. Never touches network. */
class FakeChatAdapter(
    override val providerId: String = "fake",
    private val scripted: List<ChatResult> = listOf(
        ChatResult.Success(
            ChatResponse("fake response", "fake-model", TokenUsage(10, 5, 15, true), 1),
        ),
    ),
) : ChatAdapter {
    var calls: Int = 0
        private set
    val seenRequests = mutableListOf<ChatRequest>()

    override fun chat(request: ChatRequest, apiKey: String): ChatResult {
        seenRequests += request
        val result = scripted[minOf(calls, scripted.lastIndex)]
        calls++
        return result
    }
}

object ErrorClassifier {
    fun fromHttpStatus(
        status: Int,
        retryAfterHeader: String?,
        rateLimit: RateLimitSnapshot? = null,
    ): ProviderFailure {
        val retryAfterMs = rateLimit?.retryAfterMillis
            ?: retryAfterHeader?.let {
                RateLimitHeaders.parseRetryAfter(it, System.currentTimeMillis())
            }
        return when (status) {
            401, 403 -> ProviderFailure(
                ProviderErrorKind.AUTH,
                "Provider rejected the API key or model access (HTTP $status). " +
                    "Check the key in Providers and try again.",
                status,
            )
            429 -> ProviderFailure(
                ProviderErrorKind.RATE_LIMITED,
                "Rate limit or daily limit reached (HTTP 429). " +
                    "LETSDIVE will try another connected AI if you have one.",
                status, retryAfterMs, rateLimit,
            )
            400, 404, 422 -> ProviderFailure(
                ProviderErrorKind.BAD_REQUEST,
                "Provider rejected the request shape or model id (HTTP $status).",
                status,
            )
            in 500..599 -> ProviderFailure(
                ProviderErrorKind.TRANSIENT,
                "Provider server error (HTTP $status). Bounded retry only.",
                status, retryAfterMs, rateLimit,
            )
            else -> ProviderFailure(
                ProviderErrorKind.BAD_REQUEST,
                "Unexpected provider response (HTTP $status).",
                status,
            )
        }
    }

    fun fromIo(message: String?): ProviderFailure = ProviderFailure(
        ProviderErrorKind.TRANSIENT,
        "Network error reaching the provider${message?.let { ": ${Redactor.scrub(it)}" } ?: ""}.",
    )

    /** Cooldown after a 429: honour Retry-After, else 60 s; capped at 1 h. */
    fun cooldownMillis(failure: ProviderFailure): Long =
        (failure.retryAfterMillis ?: 60_000L).coerceIn(1_000L, 3_600_000L)
}

/** Bounded retry: transient only, max 2 retries, exponential backoff. */
object RetryPolicy {
    const val MAX_RETRIES = 2
    fun shouldRetry(failure: ProviderFailure, attempt: Int): Boolean =
        failure.retryable && attempt < MAX_RETRIES

    fun backoffMillis(attempt: Int): Long = when (attempt) {
        0 -> 1_000L
        1 -> 4_000L
        else -> 16_000L
    }
}

/** Scrub anything key-shaped before text reaches logs, journal or UI errors. */
object Redactor {
    private val patterns = listOf(
        Regex("""sk-[A-Za-z0-9_\-]{8,}"""),
        Regex("""(?i)(api[_-]?key|authorization|bearer)\s*[:=]?\s*[A-Za-z0-9_\-\.]{8,}"""),
        Regex("""AIza[A-Za-z0-9_\-]{10,}"""),
        Regex("""gsk_[A-Za-z0-9]{10,}"""),
        Regex("""nvapi-[A-Za-z0-9_\-]{10,}"""),
        Regex("""jina_[A-Za-z0-9]{10,}"""),
    )

    fun scrub(text: String): String =
        patterns.fold(text) { acc, regex -> regex.replace(acc, "[redacted]") }

    fun containsSecret(text: String): Boolean = patterns.any { it.containsMatchIn(text) }
}

/**
 * Quota-ledger math. Days are UTC epoch days so behaviour is deterministic
 * and testable; the UI labels counts as a local estimate because the
 * provider's own counter (and its reset timezone) may differ.
 */
object QuotaMath {
    const val DAY_MILLIS = 86_400_000L

    fun epochDay(nowMillis: Long): Long = Math.floorDiv(nowMillis, DAY_MILLIS)

    fun dayStartMillis(epochDay: Long): Long = epochDay * DAY_MILLIS

    data class DayUsage(
        val requests: Int,
        val inputTokens: Int,
        val outputTokens: Int,
        val failures: Int,
    )

    /**
     * Daily-limit check: null when a request may proceed. With no local
     * cap and no published quota there is no numeric bound; the owner's
     * saved key is the consent boundary, so this also returns null.
     */
    fun pauseReason(usage: RouteUsage, publishedFreeRpd: Int?): String? {
        val limit = usage.effectiveLimit(publishedFreeRpd) ?: return null
        if (usage.requestsToday >= limit) {
            return "Daily limit reached (${usage.requestsToday}/$limit " +
                "requests counted on this phone today). Work pauses or " +
                "switches to another connected AI until tomorrow."
        }
        return null
    }
}

/**
 * Minimal JSON writer/parser for the OpenAI-compatible chat shape. Hand-rolled
 * so unit tests run on the JVM without android.jar stubs and no new dependency
 * is added. The writer never receives the API key (header-only auth).
 */
object ChatJson {

    fun buildRequestBody(request: ChatRequest): String {
        val sb = StringBuilder()
        sb.append("{\"model\":").append(quote(request.modelId))
        sb.append(",\"messages\":[")
        request.messages.forEachIndexed { i, m ->
            if (i > 0) sb.append(',')
            sb.append("{\"role\":").append(quote(m.role))
                .append(",\"content\":")
            if (m.imageBase64.isNullOrBlank()) {
                sb.append(quote(m.content))
            } else {
                // OpenAI-compatible vision shape (Gemini's compatible
                // endpoint included): text part + image_url data URI.
                sb.append("[{\"type\":\"text\",\"text\":")
                    .append(quote(m.content))
                    .append("},{\"type\":\"image_url\",\"image_url\":{\"url\":")
                    .append(quote("data:${m.imageMimeType};base64,${m.imageBase64}"))
                    .append("}}]")
            }
            sb.append('}')
        }
        sb.append("],\"max_tokens\":").append(request.maxOutputTokens)
        sb.append(",\"temperature\":").append(request.temperature)
        sb.append(",\"stream\":false}")
        return sb.toString()
    }

    fun quote(s: String): String {
        val sb = StringBuilder(s.length + 2)
        sb.append('"')
        for (c in s) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                else -> if (c.code < 0x20) {
                    sb.append(String.format("\\u%04x", c.code))
                } else sb.append(c)
            }
        }
        sb.append('"')
        return sb.toString()
    }

    /** Parse choices[0].message.content + model + usage from a response body. */
    fun parseResponse(body: String, latencyMs: Long): ChatResult {
        val root = try {
            JsonParser(body).parseValue()
        } catch (e: Exception) {
            return malformed()
        }
        val obj = root as? Map<*, *> ?: return malformed()
        val choices = obj["choices"] as? List<*> ?: return malformed()
        val first = choices.firstOrNull() as? Map<*, *> ?: return malformed()
        val message = first["message"] as? Map<*, *> ?: return malformed()
        val content = message["content"] as? String ?: return malformed()
        val usageObj = obj["usage"] as? Map<*, *>
        fun intField(name: String): Int? =
            (usageObj?.get(name) as? Number)?.toInt()
        return ChatResult.Success(
            ChatResponse(
                text = content,
                actualModelId = obj["model"] as? String,
                usage = TokenUsage(
                    inputTokens = intField("prompt_tokens"),
                    outputTokens = intField("completion_tokens"),
                    totalTokens = intField("total_tokens"),
                    fromProvider = usageObj != null,
                ),
                latencyMs = latencyMs,
            ),
        )
    }

    private fun malformed() = ChatResult.Failure(
        ProviderFailure(
            ProviderErrorKind.MALFORMED_RESPONSE,
            "Provider response could not be parsed; nothing was recorded as success.",
        ),
    )
}

/** Small strict JSON parser (objects, arrays, strings, numbers, literals). */
class JsonParser(private val text: String) {
    private var pos = 0

    fun parseValue(): Any? {
        skipWs()
        val value = readValue()
        skipWs()
        require(pos == text.length) { "trailing characters" }
        return value
    }

    private fun skipWs() {
        while (pos < text.length && text[pos] in " \t\n\r") pos++
    }

    private fun readValue(): Any? {
        require(pos < text.length) { "unexpected end" }
        return when (text[pos]) {
            '{' -> readObject()
            '[' -> readArray()
            '"' -> readString()
            't' -> { expect("true"); true }
            'f' -> { expect("false"); false }
            'n' -> { expect("null"); null }
            else -> readNumber()
        }
    }

    private fun expect(literal: String) {
        require(text.startsWith(literal, pos)) { "bad literal" }
        pos += literal.length
    }

    private fun readObject(): Map<String, Any?> {
        val map = LinkedHashMap<String, Any?>()
        pos++ // {
        skipWs()
        if (pos < text.length && text[pos] == '}') { pos++; return map }
        while (true) {
            skipWs()
            val key = readString()
            skipWs()
            require(pos < text.length && text[pos] == ':') { "expected :" }
            pos++
            skipWs()
            map[key] = readValue()
            skipWs()
            require(pos < text.length) { "unterminated object" }
            when (text[pos]) {
                ',' -> pos++
                '}' -> { pos++; return map }
                else -> throw IllegalArgumentException("expected , or }")
            }
        }
    }

    private fun readArray(): List<Any?> {
        val list = mutableListOf<Any?>()
        pos++ // [
        skipWs()
        if (pos < text.length && text[pos] == ']') { pos++; return list }
        while (true) {
            skipWs()
            list += readValue()
            skipWs()
            require(pos < text.length) { "unterminated array" }
            when (text[pos]) {
                ',' -> pos++
                ']' -> { pos++; return list }
                else -> throw IllegalArgumentException("expected , or ]")
            }
        }
    }

    private fun readString(): String {
        require(pos < text.length && text[pos] == '"') { "expected string" }
        pos++
        val sb = StringBuilder()
        while (pos < text.length) {
            val c = text[pos++]
            when (c) {
                '"' -> return sb.toString()
                '\\' -> {
                    require(pos < text.length) { "bad escape" }
                    when (val e = text[pos++]) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            require(pos + 4 <= text.length) { "bad unicode escape" }
                            sb.append(text.substring(pos, pos + 4).toInt(16).toChar())
                            pos += 4
                        }
                        else -> throw IllegalArgumentException("bad escape $e")
                    }
                }
                else -> sb.append(c)
            }
        }
        throw IllegalArgumentException("unterminated string")
    }

    private fun readNumber(): Number {
        val start = pos
        while (pos < text.length && text[pos] in "-+0123456789.eE") pos++
        require(pos > start) { "bad value" }
        val raw = text.substring(start, pos)
        return raw.toLongOrNull() ?: raw.toDouble()
    }
}
