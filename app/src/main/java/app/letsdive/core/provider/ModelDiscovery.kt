package app.letsdive.core.provider

/**
 * Phase 13.1 usable-model discovery (owner directive): when the
 * owner enters a custom provider's base/endpoint URL + API key, the
 * app fetches the provider's model list and shows/uses ONLY models
 * that can actually work in the LETSDIVE agent workflow — chat/text
 * generation (vision-capable is a bonus, tool/JSON support preferred).
 * Embeddings, rerank, speech, image/video generation, moderation and
 * other non-chat models are never shown as choices and never used.
 *
 * Pure Kotlin, JVM-tested with fixture lists. HTTP lives in the
 * provider layer; the key is sent only to the host the owner entered.
 * Classification is metadata-first (modalities/capabilities when the
 * provider publishes them), then conservative name heuristics:
 * clearly non-chat is excluded, unknown chat-like is included but
 * marked unverified so the owner sees the honesty, and Detect & Test
 * still proves the selected model before Save unlocks.
 */

/** One model exactly as the provider's /models reply described it. */
data class FetchedModel(
    val id: String,
    val displayName: String = "",
    val contextTokens: Int? = null,
    /** Lowercase modality words, e.g. ["text","image"]; empty = unknown. */
    val inputModalities: List<String> = emptyList(),
    val outputModalities: List<String> = emptyList(),
    /** Provider-published capability words, lowercase; empty = unknown. */
    val capabilityWords: List<String> = emptyList(),
    val deprecated: Boolean = false,
)

/** A model LETSDIVE can actually use, with what it is good for. */
data class UsableModel(
    val model: FetchedModel,
    /** Can see screen images (vision grounding). */
    val vision: Boolean,
    /** Tool/function calling supported (metadata or known family). */
    val tools: Boolean,
    /** Structured/JSON output supported (metadata or known family). */
    val json: Boolean,
    /** No metadata and no known family: chat-like by name only. */
    val unverified: Boolean,
    /** Auto-pick ranking score; higher is better for the agent. */
    val score: Int,
) {
    val id: String get() = model.id

    /** Short plain-words badges for the picker row. */
    fun badges(): List<String> = buildList {
        if (vision) add("sees images")
        if (tools) add("tools")
        if (json) add("JSON")
        model.contextTokens?.let { add("${it / 1000}k context") }
        if (unverified) add("unverified")
    }
}

/** Result of fetching + classifying one provider's model list. */
data class ModelListResult(
    val totalFound: Int,
    /** Usable models only, best first. Non-chat never appears here. */
    val usable: List<UsableModel>,
) {
    val excludedCount: Int get() = totalFound - usable.size

    /** Owner-facing count line, e.g. "12 models found, 5 usable here". */
    fun summaryLine(): String = when {
        totalFound == 0 ->
            "That address returned no models."
        usable.isEmpty() ->
            "$totalFound models found, none usable here — " +
                "none of them can chat, so LETSDIVE can't use them."
        excludedCount == 0 ->
            "$totalFound models found, all usable here."
        else ->
            "$totalFound models found, ${usable.size} usable here — " +
                "the rest can't chat, so I hid them."
    }

    /** Best model for the agent workflow, preselected for the owner. */
    val autoPick: UsableModel? get() = usable.firstOrNull()
}

object ModelDiscovery {

    /**
     * Parse a /models reply (either wire shape; both use
     * `{"data":[{"id":…}]}`) keeping whatever metadata is present:
     * context size, modalities (incl. OpenRouter-style
     * architecture.input_modalities / "text+image->text"), capability
     * words (supported_parameters, capabilities), deprecation flags.
     * Returns null when the body is not a model list at all.
     */
    fun parseModelList(body: String): List<FetchedModel>? {
        val root = runCatching { JsonParser(body).parseValue() }
            .getOrNull() as? Map<*, *> ?: return null
        val data = root["data"] as? List<*> ?: return null
        val models = data.mapNotNull { entry ->
            val map = entry as? Map<*, *> ?: return@mapNotNull null
            val id = (map["id"] as? String)?.trim()
                ?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            FetchedModel(
                id = id,
                displayName = (map["display_name"] as? String)
                    ?: (map["name"] as? String) ?: "",
                contextTokens = contextOf(map),
                inputModalities = modalitiesOf(map, input = true),
                outputModalities = modalitiesOf(map, input = false),
                capabilityWords = capabilityWordsOf(map),
                deprecated = isDeprecated(map),
            )
        }
        return models.takeIf { it.isNotEmpty() || data.isEmpty() }
    }

    /** Classify + rank. Only usable chat models come back. */
    fun classify(models: List<FetchedModel>): ModelListResult {
        val usable = models.mapNotNull { usableOrNull(it) }
            .sortedWith(
                compareByDescending<UsableModel> { it.score }
                    .thenBy { it.id },
            )
        return ModelListResult(totalFound = models.size, usable = usable)
    }

    /** Parse + classify in one step; null = not a model list. */
    fun discover(body: String): ModelListResult? =
        parseModelList(body)?.let { classify(it) }

    // ---- classification -------------------------------------------

    private fun usableOrNull(model: FetchedModel): UsableModel? {
        if (model.deprecated) return null
        val id = model.id.lowercase()
        val words = model.capabilityWords
        // Metadata verdicts first: a published output modality with
        // no text (embedding/audio/image/video) cannot chat.
        if (model.outputModalities.isNotEmpty() &&
            "text" !in model.outputModalities
        ) {
            return null
        }
        if (words.any { it in NON_CHAT_CAPABILITIES }) return null
        if (NON_CHAT_NAME_PARTS.any { it in id }) return null
        if (id in LEGACY_COMPLETION_IDS) return null
        // Realtime/websocket-only and search-only endpoints cannot
        // serve the chat-completions agent loop.
        if ("realtime" in id || id.endsWith("-search-api")) return null

        val knownFamily = KNOWN_CHAT_FAMILIES.any { id.startsWith(it) } ||
            KNOWN_CHAT_PARTS.any { it in id }
        val hasMetadata = model.inputModalities.isNotEmpty() ||
            model.outputModalities.isNotEmpty() ||
            words.isNotEmpty() || model.contextTokens != null
        val vision = "image" in model.inputModalities ||
            words.any { "vision" in it || "image" in it } ||
            VISION_NAME_PARTS.any { it in id }
        val tools = words.any {
            it == "tools" || it == "tool_choice" ||
                "function_call" in it || "tool_call" in it
        } || knownFamily
        val json = words.any {
            "response_format" in it || "structured" in it ||
                it == "json_mode" || it == "json"
        } || knownFamily
        val unverified = !knownFamily && !hasMetadata
        var score = 0
        if (vision) score += 40
        if (tools) score += 25
        if (json) score += 15
        if (knownFamily) score += 10
        if (unverified) score -= 10
        // Context helps long workflows; cap its influence.
        score += ((model.contextTokens ?: 0) / 16_000).coerceAtMost(12)
        // Prefer full-size over tiny variants when otherwise equal.
        if (TINY_NAME_PARTS.any { it in id }) score -= 6
        return UsableModel(model, vision, tools, json, unverified, score)
    }

    /** Name fragments that are never a chat model. */
    private val NON_CHAT_NAME_PARTS = listOf(
        "embed", "rerank", "whisper", "transcri", "tts", "speech",
        "dall-e", "dalle", "stable-diffusion", "flux", "imagen",
        "image-gen", "text-to-image", "sora", "veo", "video-gen",
        "moderation", "guard", "clip", "ocr", "voice-clone",
        "audio-only", "musicgen", "bark", "parakeet", "canary",
        "bge-", "e5-", "gte-", "jina-embeddings", "voyage-",
        "fine-tune-only", "distil-whisper",
    )

    private val LEGACY_COMPLETION_IDS = setOf(
        "text-davinci-003", "text-davinci-002", "davinci", "curie",
        "babbage", "ada", "text-curie-001", "text-babbage-001",
        "text-ada-001", "code-davinci-002",
    )

    private val NON_CHAT_CAPABILITIES = setOf(
        "embeddings", "embedding", "rerank", "transcription",
        "text-to-speech", "speech-to-text", "image-generation",
        "video-generation", "moderation", "audio-transcription",
    )

    private val KNOWN_CHAT_FAMILIES = listOf(
        "gpt-", "chatgpt-", "o1", "o3", "o4", "claude", "gemini",
        "gemma", "llama", "meta-llama", "qwen", "deepseek",
        "mistral", "mixtral", "ministral", "codestral", "phi-",
        "command", "grok", "kimi", "moonshot", "glm", "ernie",
        "hunyuan", "minimax", "abab", "yi-", "solar", "dbrx",
        "jamba", "nova-", "amazon.nova", "anthropic.claude",
        "meta.llama", "openai/gpt", "google/gemini",
        "anthropic/claude", "meta-llama/", "qwen/", "deepseek/",
        "mistralai/", "x-ai/", "moonshotai/",
    )

    private val KNOWN_CHAT_PARTS = listOf(
        "-instruct", "-chat", "instruct-", "chat-",
    )

    private val VISION_NAME_PARTS = listOf(
        "vision", "-vl", "vl-", "gpt-4o", "gpt-4.1", "gpt-5",
        "claude", "gemini", "pixtral", "llava", "moondream",
        "qwen2-vl", "qwen2.5-vl", "llama-3.2-11b", "llama-3.2-90b",
        "llama-4", "nova-lite", "nova-pro", "grok-2-vision",
        "grok-4", "kimi-vl", "glm-4v", "internvl", "minicpm-v",
        "o3", "o4",
    )

    private val TINY_NAME_PARTS = listOf(
        "mini", "nano", "tiny", "lite", "flash-lite", "1b", "3b",
    )

    // ---- metadata extraction --------------------------------------

    private fun contextOf(map: Map<*, *>): Int? {
        val keys = listOf(
            "context_length", "context_window", "max_context_length",
            "max_input_tokens", "context", "max_model_len",
        )
        for (key in keys) {
            (map[key] as? Number)?.toInt()?.takeIf { it > 0 }
                ?.let { return it }
        }
        val top = map["top_provider"] as? Map<*, *>
        return (top?.get("context_length") as? Number)?.toInt()
            ?.takeIf { it > 0 }
    }

    private fun modalitiesOf(
        map: Map<*, *>,
        input: Boolean,
    ): List<String> {
        val arch = map["architecture"] as? Map<*, *>
        val direct = if (input) {
            map["input_modalities"] ?: arch?.get("input_modalities")
        } else {
            map["output_modalities"] ?: arch?.get("output_modalities")
        }
        (direct as? List<*>)?.let { list ->
            return list.mapNotNull { (it as? String)?.lowercase() }
        }
        // OpenRouter modality string: "text+image->text".
        val modality = (arch?.get("modality") as? String)
            ?: (map["modality"] as? String) ?: return emptyList()
        val sides = modality.lowercase().split("->")
        val side = if (input) sides.firstOrNull() else sides.getOrNull(1)
        return side?.split("+")?.map { it.trim() }
            ?.filter { it.isNotEmpty() } ?: emptyList()
    }

    private fun capabilityWordsOf(map: Map<*, *>): List<String> {
        val words = mutableListOf<String>()
        (map["supported_parameters"] as? List<*>)?.forEach {
            (it as? String)?.let { w -> words += w.lowercase() }
        }
        (map["capabilities"] as? Map<*, *>)?.forEach { (k, v) ->
            if (v == true) (k as? String)?.let { words += it.lowercase() }
        }
        (map["capabilities"] as? List<*>)?.forEach {
            (it as? String)?.let { w -> words += w.lowercase() }
        }
        listOf("type", "category", "task", "pipeline_tag").forEach { key ->
            (map[key] as? String)?.let { words += it.lowercase() }
        }
        return words.distinct()
    }

    private fun isDeprecated(map: Map<*, *>): Boolean {
        if (map["deprecated"] == true) return true
        val status = (map["status"] as? String)?.lowercase()
        if (status == "deprecated" || status == "retired" ||
            status == "unavailable"
        ) {
            return true
        }
        val lifecycle = (map["lifecycle"] as? String)?.lowercase()
        return lifecycle == "deprecated" || lifecycle == "retired"
    }
}

/**
 * Picker state for the custom-provider form (Phase 13.1). URL or key
 * edits invalidate the fetched list, the selection and any green
 * test — re-fetch is required, so a stale model from another
 * endpoint can never be saved. Fetch failure falls back to manual
 * model entry with the plain reason kept visible.
 */
data class ModelFetchState(
    val fetching: Boolean = false,
    val result: ModelListResult? = null,
    val selectedModelId: String? = null,
    /** Plain reason the fetch failed; manual entry is then allowed. */
    val failureReason: String? = null,
) {
    val manualFallback: Boolean get() = failureReason != null
    val selected: UsableModel?
        get() = result?.usable?.firstOrNull { it.id == selectedModelId }

    fun onFetchStarted(): ModelFetchState =
        copy(fetching = true, failureReason = null)

    /** Success: auto-pick the best usable model, preselected. */
    fun onFetchSucceeded(result: ModelListResult): ModelFetchState =
        ModelFetchState(
            fetching = false,
            result = result,
            selectedModelId = result.autoPick?.id,
            failureReason = if (result.usable.isEmpty()) {
                result.summaryLine() +
                    " You can still type a model ID yourself."
            } else {
                null
            },
        )

    fun onFetchFailed(reason: String): ModelFetchState =
        ModelFetchState(fetching = false, failureReason = reason)

    fun onSelect(modelId: String): ModelFetchState =
        if (result?.usable?.any { it.id == modelId } == true) {
            copy(selectedModelId = modelId)
        } else {
            this
        }

    /** URL/key/shape changed: list, selection and test are stale. */
    fun onConnectionEdited(): ModelFetchState = ModelFetchState()
}

/** Outcome of Detect & fetch models, shown to the owner. */
data class DetectFetchResult(
    val shape: CustomApiShape?,
    /** Classified usable-only list, when the fetch succeeded. */
    val models: ModelListResult?,
    /** Plain reason fetching failed (manual entry then allowed). */
    val failureReason: String?,
    val message: String,
) {
    companion object {
        /** Plain-words reason for a failed /models fetch. */
        fun failureReasonFor(httpStatus: Int?, parsed: Boolean): String =
            when {
                httpStatus == null ->
                    "Couldn't reach that address to fetch its " +
                        "models. Check the URL and your connection, " +
                        "or type a model ID yourself."
                httpStatus == 401 || httpStatus == 403 ->
                    "That address rejected the key when fetching " +
                        "models (HTTP $httpStatus). Check the key, " +
                        "or type a model ID yourself."
                httpStatus == 404 || httpStatus == 405 ->
                    "That address doesn't offer a model list " +
                        "(HTTP $httpStatus). Type a model ID yourself."
                httpStatus in 300..399 ->
                    "That address tried to redirect the model " +
                        "fetch; refused so your key never goes to " +
                        "another host. Type a model ID yourself."
                httpStatus !in 200..299 ->
                    "Fetching models failed (HTTP $httpStatus). " +
                        "Type a model ID yourself."
                !parsed ->
                    "That address answered, but not with a model " +
                        "list I can read. Type a model ID yourself."
                else -> "Couldn't fetch models. Type a model ID yourself."
            }
    }
}
