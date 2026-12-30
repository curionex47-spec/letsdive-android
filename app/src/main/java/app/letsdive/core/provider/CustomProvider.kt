package app.letsdive.core.provider

import app.letsdive.core.zerospend.PricingState

/**
 * Phase 13 custom providers + test-before-save (owner directive).
 *
 * The owner can add any provider by name + base/endpoint URL + API key
 * + model ID, in one of two wire shapes:
 *  - [CustomApiShape.OPENAI_COMPATIBLE] — POST {base}/chat/completions,
 *    `Authorization: Bearer <key>` (the shape most gateways speak).
 *  - [CustomApiShape.ANTHROPIC_COMPATIBLE] — POST {base}/v1/messages,
 *    `x-api-key` + `anthropic-version` headers, Messages API body.
 *
 * Flow is always Test FIRST with the entered (unsaved) key, green
 * "Connected", THEN Save. A custom provider joins the fallback chain
 * at the owner's chosen position. Its cost is honestly UNKNOWN — the
 * owner configured and tested it, so it is usable, but it is never
 * described as free. Pure Kotlin, JVM-testable; the key itself never
 * lives in this file's types (SecureKeyStore only).
 */
enum class CustomApiShape(val label: String) {
    OPENAI_COMPATIBLE("OpenAI-compatible"),
    ANTHROPIC_COMPATIBLE("Anthropic-compatible"),
}

data class CustomProviderDef(
    /** Stable id, "custom-<slug>"; also the SecureKeyStore key id. */
    val providerId: String,
    val displayName: String,
    /** Base URL as entered, normalised (https, no trailing slash). */
    val baseUrl: String,
    val shape: CustomApiShape,
    val modelId: String,
    /** Owner-chosen position in the fallback order (0 = first). */
    val chainPosition: Int = Int.MAX_VALUE,
    /** Owner says this model can see images (vision grounding). */
    val visionCapable: Boolean = false,
) {
    /** Host (no port) the adapter pins requests to. */
    val apiHost: String
        get() = CustomProviderRules.hostOf(baseUrl)

    /** Explicit port from the base URL, or -1 for the https default. */
    val apiPort: Int
        get() = CustomProviderRules.portOf(baseUrl)

    /** Full chat endpoint for the chosen shape. */
    val endpointUrl: String
        get() = when {
            // Owner pasted a full endpoint already; respect it.
            baseUrl.endsWith("/chat/completions") ||
                baseUrl.endsWith("/messages") -> baseUrl
            shape == CustomApiShape.OPENAI_COMPATIBLE ->
                if (baseUrl.endsWith("/v1")) "$baseUrl/chat/completions"
                else "$baseUrl/v1/chat/completions"
            else ->
                if (baseUrl.endsWith("/v1")) "$baseUrl/messages"
                else "$baseUrl/v1/messages"
        }

    /** Path component of [endpointUrl] for the pinned-host adapter. */
    val endpointPath: String
        get() {
            val authority = if (apiPort > 0) "$apiHost:$apiPort" else apiHost
            return endpointUrl.removePrefix("https://$authority")
                .ifBlank { "/" }
        }

    /** Catalogue-shaped profile so routing/fallback treat it uniformly. */
    fun toProfile(): ProviderProfile = ProviderProfile(
        providerId = providerId,
        displayName = displayName,
        apiHost = apiHost,
        docsUrl = "",
        pricingUrl = "",
        consoleUrl = "",
        privacyClass = PrivacyClass.UNKNOWN,
        privacySummary = "Your own provider — you chose where this goes.",
        cardRequiredForFree = null,
        regionNote = "",
        lastVerifiedDate = "",
        models = listOf(
            ModelProfile(
                modelId = modelId,
                displayName = modelId,
                capabilities = buildSet {
                    add(Capability.TEXT)
                    add(Capability.REASONING)
                    add(Capability.STRUCTURED_OUTPUT)
                    if (visionCapable) add(Capability.VISION)
                },
                pricingState = PricingState.UNKNOWN,
                freeStatus = FreeStatus.UNKNOWN,
                note = "Added by you. Cost depends on your account there.",
            ),
        ),
        adapterImplemented = true,
        category = ProviderCategory.GENERAL_AI,
        freeStatus = FreeStatus.UNKNOWN,
        integration = IntegrationStatus.CHAT_ADAPTER,
        endpoint = endpointUrl,
        keyProviderId = providerId,
        plainNote = "Added by you · ${shape.label}",
        authNote = when (shape) {
            CustomApiShape.OPENAI_COMPATIBLE ->
                "API key in Authorization header"
            CustomApiShape.ANTHROPIC_COMPATIBLE ->
                "API key in x-api-key header"
        },
    )
}

object CustomProviderRules {

    /** Plain-words validation problem, or null when the form is usable. */
    fun validationProblem(
        name: String,
        baseUrl: String,
        modelId: String,
        apiKey: String,
    ): String? = when {
        name.isBlank() -> "Give it a name, like \"My gateway\"."
        baseUrl.isBlank() -> "Paste the base URL, like https://api.example.com/v1"
        !normaliseBaseUrl(baseUrl).startsWith("https://") ->
            "The URL must start with https:// so your key stays private."
        authorityProblem(baseUrl) != null -> authorityProblem(baseUrl)
        hostOf(normaliseBaseUrl(baseUrl)).isBlank() ||
            '.' !in hostOf(normaliseBaseUrl(baseUrl)) ->
            "That URL doesn't look complete — check the host part."
        modelId.isBlank() ->
            "Fetch the models and pick one, or type a model ID."
        apiKey.isBlank() -> "Paste your API key — stored encrypted on this phone, sent only to that provider."
        apiKey.any { it.isWhitespace() } ->
            "The key has spaces in it — paste it again without spaces."
        else -> null
    }

    /**
     * Problem blocking Detect & fetch models (Phase 13.1): only the
     * base URL + key are needed — the model is fetched, not typed.
     */
    fun fetchValidationProblem(
        baseUrl: String,
        apiKey: String,
    ): String? = when {
        baseUrl.isBlank() -> "Paste the base URL, like https://api.example.com/v1"
        !normaliseBaseUrl(baseUrl).startsWith("https://") ->
            "The URL must start with https:// so your key stays private."
        authorityProblem(baseUrl) != null -> authorityProblem(baseUrl)
        hostOf(normaliseBaseUrl(baseUrl)).isBlank() ||
            '.' !in hostOf(normaliseBaseUrl(baseUrl)) ->
            "That URL doesn't look complete — check the host part."
        apiKey.isBlank() -> "Paste your API key — stored encrypted on this phone, sent only to that provider."
        apiKey.any { it.isWhitespace() } ->
            "The key has spaces in it — paste it again without spaces."
        else -> null
    }

    /** Trim, drop trailing slashes, keep only scheme+host+path. */
    fun normaliseBaseUrl(raw: String): String {
        var url = raw.trim().trimEnd('/')
        // Strip any query/fragment the owner pasted by accident.
        url = url.substringBefore('?').substringBefore('#').trimEnd('/')
        return url
    }

    fun hostOf(url: String): String =
        url.removePrefix("https://").removePrefix("http://")
            .substringBefore('/').substringBefore('@')
            .substringBefore(':').lowercase()

    fun portOf(url: String): Int {
        val authority = url.removePrefix("https://")
            .removePrefix("http://").substringBefore('/')
            .substringAfter('@')
        return authority.substringAfter(':', "")
            .toIntOrNull()?.takeIf { it in 1..65535 } ?: -1
    }

    /** Plain-words problem with the URL authority, or null. */
    fun authorityProblem(baseUrl: String): String? {
        val url = normaliseBaseUrl(baseUrl)
        val authority = url.removePrefix("https://")
            .substringBefore('/')
        if ('@' in authority) {
            return "Remove the username/password part from the URL."
        }
        val host = hostOf(url)
        val portText = authority.substringAfter(':', "")
        if (portText.isNotEmpty() &&
            portText.toIntOrNull()?.let { it in 1..65535 } != true
        ) {
            return "That port number in the URL is not valid."
        }
        val privateHost = host == "localhost" ||
            host.endsWith(".local") ||
            Regex("^(10|127)\\.").containsMatchIn(host) ||
            Regex("^192\\.168\\.").containsMatchIn(host) ||
            Regex("^172\\.(1[6-9]|2[0-9]|3[01])\\.").containsMatchIn(host) ||
            Regex("^169\\.254\\.").containsMatchIn(host)
        if (privateHost) {
            return "That address points inside your own network, " +
                "so LETSDIVE will not send your key there."
        }
        return null
    }

    /** Stable id from the display name; collisions get a numeric tail. */
    fun providerIdFor(name: String, existingIds: Set<String>): String {
        val slug = name.lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .ifBlank { "provider" }
        var candidate = "custom-$slug"
        var n = 2
        while (candidate in existingIds) {
            candidate = "custom-$slug-${n++}"
        }
        return candidate
    }
}

/**
 * Test-before-save state for one provider card (built-in or custom).
 *
 * The rule (owner directive): Test runs with the entered, unsaved key;
 * Save unlocks only after that exact combination tested green. Editing
 * the key, URL, model or shape after a green test locks Save again —
 * what was tested is what gets saved, nothing else.
 */
data class TestBeforeSaveState(
    /** Fingerprint of the combination that tested green, if any. */
    val testedFingerprint: String? = null,
    val testing: Boolean = false,
    val lastProblem: String? = null,
) {
    fun fingerprint(
        providerId: String,
        baseUrl: String,
        shape: String,
        modelId: String,
        apiKey: String,
    ): String = listOf(
        providerId,
        CustomProviderRules.normaliseBaseUrl(baseUrl),
        shape,
        modelId.trim(),
        // Never store the key itself; length + a cheap hash is enough
        // to notice "the key changed since the test".
        "${apiKey.length}:${apiKey.hashCode()}",
    ).joinToString("|")

    fun canSave(currentFingerprint: String): Boolean =
        !testing && testedFingerprint != null &&
            testedFingerprint == currentFingerprint

    fun onTestStarted(): TestBeforeSaveState =
        copy(testing = true, lastProblem = null)

    fun onTestPassed(fingerprint: String): TestBeforeSaveState =
        copy(testing = false, testedFingerprint = fingerprint, lastProblem = null)

    fun onTestFailed(problem: String): TestBeforeSaveState =
        copy(testing = false, testedFingerprint = null, lastProblem = problem)

    /** Any edit invalidates a previous green test. */
    fun onEdited(): TestBeforeSaveState =
        if (testedFingerprint == null && lastProblem == null) this
        else copy(testedFingerprint = null, lastProblem = null)
}

/**
 * Anthropic Messages API shape (also spoken by Anthropic-compatible
 * gateways). Pure JSON building/parsing so it is JVM-tested; the
 * adapter only adds headers and HTTP.
 */
object AnthropicJson {

    const val VERSION_HEADER_VALUE = "2023-06-01"

    fun buildRequestBody(request: ChatRequest): String {
        val system = request.messages
            .filter { it.role == "system" }
            .joinToString("\n\n") { it.content }
        val turns = request.messages.filter { it.role != "system" }
            .ifEmpty { listOf(ChatMessage("user", "")) }
        val sb = StringBuilder()
        sb.append("{\"model\":").append(ChatJson.quote(request.modelId))
        sb.append(",\"max_tokens\":").append(request.maxOutputTokens)
        if (system.isNotBlank()) {
            sb.append(",\"system\":").append(ChatJson.quote(system))
        }
        sb.append(",\"messages\":[")
        turns.forEachIndexed { i, m ->
            if (i > 0) sb.append(',')
            val role = if (m.role == "assistant") "assistant" else "user"
            sb.append("{\"role\":").append(ChatJson.quote(role))
                .append(",\"content\":")
            if (m.imageBase64.isNullOrBlank()) {
                sb.append(ChatJson.quote(m.content))
            } else {
                sb.append("[{\"type\":\"image\",\"source\":{")
                    .append("\"type\":\"base64\",\"media_type\":")
                    .append(ChatJson.quote(m.imageMimeType))
                    .append(",\"data\":")
                    .append(ChatJson.quote(m.imageBase64))
                    .append("}},{\"type\":\"text\",\"text\":")
                    .append(ChatJson.quote(m.content))
                    .append("}]")
            }
            sb.append('}')
        }
        sb.append("]}")
        return sb.toString()
    }

    /** Parse content[].text + model + usage from a Messages response. */
    fun parseResponse(body: String, latencyMs: Long): ChatResult {
        val root = runCatching { JsonParser(body).parseValue() }
            .getOrNull() as? Map<*, *>
            ?: return malformed()
        if (root["type"] == "error") {
            val message = ((root["error"] as? Map<*, *>)?.get("message")
                as? String) ?: "The provider returned an error."
            return ChatResult.Failure(
                ProviderFailure(ProviderErrorKind.BAD_REQUEST, message),
            )
        }
        val content = root["content"] as? List<*> ?: return malformed()
        val text = content.mapNotNull { block ->
            val map = block as? Map<*, *> ?: return@mapNotNull null
            if (map["type"] == "text") map["text"] as? String else null
        }.joinToString("")
        if (text.isEmpty()) return malformed()
        val usageObj = root["usage"] as? Map<*, *>
        fun intField(name: String): Int? =
            (usageObj?.get(name) as? Number)?.toInt()
        return ChatResult.Success(
            ChatResponse(
                text = text,
                actualModelId = root["model"] as? String,
                usage = TokenUsage(
                    inputTokens = intField("input_tokens"),
                    outputTokens = intField("output_tokens"),
                    totalTokens = listOfNotNull(
                        intField("input_tokens"), intField("output_tokens"),
                    ).sum().takeIf { usageObj != null },
                    fromProvider = usageObj != null,
                ),
                latencyMs = latencyMs,
            ),
        )
    }

    private fun malformed() = ChatResult.Failure(
        ProviderFailure(
            ProviderErrorKind.MALFORMED_RESPONSE,
            "Provider response could not be parsed; nothing was " +
                "recorded as success.",
        ),
    )
}
