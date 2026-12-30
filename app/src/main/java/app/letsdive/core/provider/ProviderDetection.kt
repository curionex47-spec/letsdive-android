package app.letsdive.core.provider

/**
 * Phase 13 custom-provider auto-detection (owner add): enter base
 * URL + key, the app works out OpenAI-compatible vs
 * Anthropic-compatible itself. Detection is integrated into the
 * test-first flow — Detect & Test shows the type and green Connected,
 * then Save. Manual override stays available when detection is
 * uncertain.
 *
 * How it decides, cheapest/safest first:
 *  1. URL hints: path ending /messages or an anthropic host =>
 *     Anthropic; /chat/completions or an openai host => OpenAI.
 *  2. A safe probe: GET {base}/models with the entered key. An
 *     OpenAI-shaped `{data:[{id:…}]}` reply means OpenAI-compatible.
 *  3. Minimal test requests in each shape (the same 1-word test the
 *     Test button runs), interpreting success and auth/error shapes:
 *     Anthropic errors look like
 *     `{"type":"error","error":{"type":"authentication_error",…}}`,
 *     OpenAI errors like `{"error":{"message":…,"type":…,"code":…}}`.
 *
 * The key is sent only to the host the owner entered, only in auth
 * headers, never logged. Pure decision logic here; HTTP lives in the
 * provider layer. JVM-tested with fixture responses.
 */
object ProviderDetection {

    enum class Confidence { CERTAIN, LIKELY, UNCERTAIN }

    data class Decision(
        val shape: CustomApiShape?,
        val confidence: Confidence,
        val reason: String,
    )

    /** Strong URL hint, or null when the URL says nothing. */
    fun hintFromUrl(baseUrl: String): CustomApiShape? {
        val url = CustomProviderRules.normaliseBaseUrl(baseUrl)
            .lowercase()
        val host = CustomProviderRules.hostOf(url)
        val path = url.removePrefix("https://$host")
        return when {
            path.endsWith("/messages") ||
                "anthropic" in host ||
                path.contains("/anthropic") ->
                CustomApiShape.ANTHROPIC_COMPATIBLE
            path.endsWith("/chat/completions") ||
                "openai" in host ->
                CustomApiShape.OPENAI_COMPATIBLE
            else -> null
        }
    }

    /** What a probe/test response looked like. */
    data class ProbeOutcome(
        val httpStatus: Int?,
        /** Response body (bounded by caller); never contains the key. */
        val body: String = "",
        /** True when the 1-word test reply succeeded. */
        val testSucceeded: Boolean = false,
    )

    /** OpenAI GET /models shape: {"data":[{"id":"…"}, …]}. */
    fun looksLikeOpenAiModels(body: String): Boolean {
        val root = runCatching { JsonParser(body).parseValue() }
            .getOrNull() as? Map<*, *> ?: return false
        val data = root["data"] as? List<*> ?: return false
        return data.any { (it as? Map<*, *>)?.get("id") is String }
    }

    /**
     * Anthropic GET /v1/models shape:
     * {"data":[{"type":"model","id":"…","display_name":"…"}]}.
     */
    fun looksLikeAnthropicModels(body: String): Boolean {
        val root = runCatching { JsonParser(body).parseValue() }
            .getOrNull() as? Map<*, *> ?: return false
        val data = root["data"] as? List<*> ?: return false
        return data.any {
            val entry = it as? Map<*, *> ?: return@any false
            entry["type"] == "model" && entry["id"] is String
        }
    }

    /** First model id from a /models reply, if present. */
    fun firstModelId(body: String): String? {
        val root = runCatching { JsonParser(body).parseValue() }
            .getOrNull() as? Map<*, *> ?: return null
        val data = root["data"] as? List<*> ?: return null
        return data.firstNotNullOfOrNull {
            (it as? Map<*, *>)?.get("id") as? String
        }
    }

    /** Anthropic error shape: {"type":"error","error":{"type":…}}. */
    fun looksLikeAnthropicError(body: String): Boolean {
        val root = runCatching { JsonParser(body).parseValue() }
            .getOrNull() as? Map<*, *> ?: return false
        if (root["type"] != "error") return false
        val error = root["error"] as? Map<*, *> ?: return false
        return error["type"] is String
    }

    /** OpenAI error shape: {"error":{"message":…,"type"/"code":…}}. */
    fun looksLikeOpenAiError(body: String): Boolean {
        val root = runCatching { JsonParser(body).parseValue() }
            .getOrNull() as? Map<*, *> ?: return false
        if (root["type"] == "error") return false // Anthropic shape
        val error = root["error"] as? Map<*, *> ?: return false
        return error["message"] is String &&
            (error["type"] is String || error["code"] != null)
    }

    /** Anthropic success shape: {"type":"message","content":[…]}. */
    fun looksLikeAnthropicMessage(body: String): Boolean {
        val root = runCatching { JsonParser(body).parseValue() }
            .getOrNull() as? Map<*, *> ?: return false
        return root["type"] == "message" && root["content"] is List<*>
    }

    /** OpenAI success shape: {"choices":[{"message":{…}}]}. */
    fun looksLikeOpenAiChat(body: String): Boolean {
        val root = runCatching { JsonParser(body).parseValue() }
            .getOrNull() as? Map<*, *> ?: return false
        return root["choices"] is List<*>
    }

    /**
     * Decide from whatever evidence was gathered. Any successful test
     * is certain. Recognised error shapes are likely (right shape,
     * wrong key/model). A 404/405 on a shape's endpoint rules it out.
     */
    fun decide(
        hint: CustomApiShape?,
        modelsProbe: ProbeOutcome? = null,
        openAiTest: ProbeOutcome? = null,
        anthropicTest: ProbeOutcome? = null,
    ): Decision {
        if (anthropicTest?.testSucceeded == true ||
            looksLikeAnthropicMessage(anthropicTest?.body.orEmpty())
        ) {
            return Decision(
                CustomApiShape.ANTHROPIC_COMPATIBLE,
                Confidence.CERTAIN,
                "Anthropic-style reply received",
            )
        }
        if (openAiTest?.testSucceeded == true ||
            looksLikeOpenAiChat(openAiTest?.body.orEmpty())
        ) {
            return Decision(
                CustomApiShape.OPENAI_COMPATIBLE,
                Confidence.CERTAIN,
                "OpenAI-style reply received",
            )
        }
        if (modelsProbe != null &&
            modelsProbe.httpStatus in 200..299 &&
            looksLikeAnthropicModels(modelsProbe.body)
        ) {
            return Decision(
                CustomApiShape.ANTHROPIC_COMPATIBLE,
                Confidence.CERTAIN,
                "Model list answered in Anthropic style",
            )
        }
        if (modelsProbe != null &&
            modelsProbe.httpStatus in 200..299 &&
            looksLikeOpenAiModels(modelsProbe.body)
        ) {
            return Decision(
                CustomApiShape.OPENAI_COMPATIBLE,
                Confidence.CERTAIN,
                "Model list answered in OpenAI style",
            )
        }
        val anthropicRecognised = anthropicTest != null &&
            looksLikeAnthropicError(anthropicTest.body)
        val openAiRecognised = openAiTest != null &&
            looksLikeOpenAiError(openAiTest.body)
        val anthropicRuledOut = anthropicTest?.httpStatus in setOf(404, 405)
        val openAiRuledOut = openAiTest?.httpStatus in setOf(404, 405) ||
            (modelsProbe?.httpStatus in setOf(404, 405) &&
                anthropicRecognised)
        return when {
            anthropicRecognised && !openAiRecognised -> Decision(
                CustomApiShape.ANTHROPIC_COMPATIBLE,
                Confidence.LIKELY,
                "Anthropic-style error — shape recognised, " +
                    "check the key/model",
            )
            openAiRecognised && !anthropicRecognised -> Decision(
                CustomApiShape.OPENAI_COMPATIBLE,
                Confidence.LIKELY,
                "OpenAI-style error — shape recognised, " +
                    "check the key/model",
            )
            anthropicRuledOut && !openAiRuledOut -> Decision(
                CustomApiShape.OPENAI_COMPATIBLE,
                Confidence.LIKELY,
                "No Anthropic endpoint there",
            )
            openAiRuledOut && !anthropicRuledOut -> Decision(
                CustomApiShape.ANTHROPIC_COMPATIBLE,
                Confidence.LIKELY,
                "No OpenAI endpoint there",
            )
            hint != null -> Decision(
                hint,
                Confidence.LIKELY,
                "Detected from the URL",
            )
            else -> Decision(
                null,
                Confidence.UNCERTAIN,
                "Couldn't tell from the replies — pick the kind " +
                    "your provider documents",
            )
        }
    }

    /**
     * Order to try shapes in: hint first, then the other. With no
     * hint, OpenAI first (most gateways speak it; its /models probe
     * is free of token spend).
     */
    fun tryOrder(hint: CustomApiShape?): List<CustomApiShape> =
        when (hint) {
            CustomApiShape.ANTHROPIC_COMPATIBLE -> listOf(
                CustomApiShape.ANTHROPIC_COMPATIBLE,
                CustomApiShape.OPENAI_COMPATIBLE,
            )
            else -> listOf(
                CustomApiShape.OPENAI_COMPATIBLE,
                CustomApiShape.ANTHROPIC_COMPATIBLE,
            )
        }

    /** Outcome of Detect & Test, shown to the owner. */
    data class Result(
        val shape: CustomApiShape?,
        val connected: Boolean,
        val message: String,
        /** Model id seen in a /models reply, when owner left it blank. */
        val suggestedModelId: String? = null,
    )

    /** Plain-words line shown after Detect & Test. */
    fun detectedLine(decision: Decision, connected: Boolean): String {
        val shape = decision.shape ?: return decision.reason
        return "Detected: ${shape.label}" +
            if (connected) " ✓ Connected — now Save."
            else " — ${decision.reason}"
    }
}

/** GET /models URL for a base URL, whichever form was entered. */
fun ProviderDetection.modelsUrl(baseUrl: String): String {
    val url = CustomProviderRules.normaliseBaseUrl(baseUrl)
    return when {
        url.endsWith("/chat/completions") ->
            url.removeSuffix("/chat/completions") + "/models"
        url.endsWith("/messages") ->
            url.removeSuffix("/messages") + "/models"
        url.endsWith("/models") -> url
        url.endsWith("/v1") -> "$url/models"
        else -> "$url/v1/models"
    }
}
