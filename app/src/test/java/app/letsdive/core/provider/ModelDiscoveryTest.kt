package app.letsdive.core.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 13.1: fetched model lists show/use ONLY models usable in
 * the LETSDIVE workflow. Fixture lists mix chat/vision with
 * embedding/TTS/image/moderation models in both wire shapes.
 */
class ModelDiscoveryTest {

    private val openAiList = """
        {"object":"list","data":[
          {"id":"gpt-4o","object":"model","owned_by":"openai"},
          {"id":"gpt-4o-mini","object":"model"},
          {"id":"text-embedding-3-large","object":"model"},
          {"id":"whisper-1","object":"model"},
          {"id":"tts-1-hd","object":"model"},
          {"id":"dall-e-3","object":"model"},
          {"id":"omni-moderation-latest","object":"model"},
          {"id":"gpt-4o-realtime-preview","object":"model"},
          {"id":"text-davinci-003","object":"model"},
          {"id":"some-unknown-model-x","object":"model"}
        ]}
    """.trimIndent()

    @Test
    fun openAiListKeepsOnlyUsableChatModels() {
        val result = ModelDiscovery.discover(openAiList)!!
        assertEquals(10, result.totalFound)
        val ids = result.usable.map { it.id }
        assertEquals(
            listOf("gpt-4o", "gpt-4o-mini", "some-unknown-model-x"),
            ids,
        )
        assertEquals(7, result.excludedCount)
        assertEquals(
            "10 models found, 3 usable here — the rest can't chat, " +
                "so I hid them.",
            result.summaryLine(),
        )
    }

    @Test
    fun autoPickPrefersVisionToolsFullSize() {
        val result = ModelDiscovery.discover(openAiList)!!
        val pick = result.autoPick!!
        assertEquals("gpt-4o", pick.id)
        assertTrue(pick.vision)
        assertTrue(pick.tools)
        assertFalse(pick.unverified)
        // Unknown chat-like is included but honestly marked.
        val unknown = result.usable.last()
        assertTrue(unknown.unverified)
        assertTrue("unverified" in unknown.badges())
    }

    private val anthropicList = """
        {"data":[
          {"type":"model","id":"claude-sonnet-4-5",
           "display_name":"Claude Sonnet 4.5",
           "max_input_tokens":200000},
          {"type":"model","id":"claude-haiku-4-5",
           "display_name":"Claude Haiku 4.5"},
          {"type":"model","id":"claude-2.1","deprecated":true}
        ],"has_more":false}
    """.trimIndent()

    @Test
    fun anthropicListParsesAndExcludesDeprecated() {
        val result = ModelDiscovery.discover(anthropicList)!!
        assertEquals(3, result.totalFound)
        assertEquals(
            listOf("claude-sonnet-4-5", "claude-haiku-4-5"),
            result.usable.map { it.id },
        )
        assertEquals(200_000, result.autoPick!!.model.contextTokens)
        assertTrue(result.autoPick!!.vision)
        assertTrue("200k context" in result.autoPick!!.badges())
    }

    private val gatewayList = """
        {"data":[
          {"id":"meta-llama/llama-3.3-70b-instruct",
           "context_length":131072,
           "architecture":{"modality":"text->text",
             "input_modalities":["text"],
             "output_modalities":["text"]},
           "supported_parameters":["tools","response_format"]},
          {"id":"qwen/qwen2.5-vl-72b-instruct",
           "context_length":32768,
           "architecture":{"modality":"text+image->text",
             "input_modalities":["text","image"],
             "output_modalities":["text"]},
           "supported_parameters":["tools"]},
          {"id":"openai/text-embedding-ada-002",
           "architecture":{"modality":"text->embedding",
             "output_modalities":["embedding"]}},
          {"id":"black-forest-labs/flux-1.1-pro",
           "architecture":{"output_modalities":["image"]}},
          {"id":"cohere/rerank-english-v3.0"},
          {"id":"acme/chat-pro","status":"retired"}
        ]}
    """.trimIndent()

    @Test
    fun metadataModalitiesAndCapabilitiesDriveClassification() {
        val result = ModelDiscovery.discover(gatewayList)!!
        assertEquals(6, result.totalFound)
        // Vision model auto-picked over text-only despite smaller
        // context; embedding/image/rerank/retired all excluded.
        assertEquals(
            listOf(
                "qwen/qwen2.5-vl-72b-instruct",
                "meta-llama/llama-3.3-70b-instruct",
            ),
            result.usable.map { it.id },
        )
        val llama = result.usable[1]
        assertFalse(llama.vision)
        assertTrue(llama.tools)
        assertTrue(llama.json)
        assertFalse(llama.unverified)
    }

    @Test
    fun nonModelBodiesReturnNull() {
        assertNull(ModelDiscovery.discover("not json"))
        assertNull(ModelDiscovery.discover("""{"error":{"message":"x"}}"""))
        assertNull(ModelDiscovery.discover("""{"data":"nope"}"""))
    }

    @Test
    fun emptyListIsHonest() {
        val result = ModelDiscovery.discover("""{"data":[]}""")!!
        assertEquals(0, result.totalFound)
        assertNull(result.autoPick)
        assertEquals(
            "That address returned no models.",
            result.summaryLine(),
        )
    }

    @Test
    fun fetchStateAutoPicksSelectsAndInvalidates() {
        val result = ModelDiscovery.discover(openAiList)!!
        var state = ModelFetchState().onFetchStarted()
        assertTrue(state.fetching)
        state = state.onFetchSucceeded(result)
        assertFalse(state.fetching)
        assertEquals("gpt-4o", state.selectedModelId)
        assertFalse(state.manualFallback)
        // Owner can change the selection to another usable model…
        state = state.onSelect("gpt-4o-mini")
        assertEquals("gpt-4o-mini", state.selectedModelId)
        // …but never to a non-usable/hidden one.
        state = state.onSelect("whisper-1")
        assertEquals("gpt-4o-mini", state.selectedModelId)
        // URL/key edit invalidates list + selection (re-fetch).
        state = state.onConnectionEdited()
        assertNull(state.result)
        assertNull(state.selectedModelId)
    }

    @Test
    fun fetchFailureFallsBackToManualWithPlainReason() {
        val reason = DetectFetchResult.failureReasonFor(404, false)
        assertTrue("doesn't offer a model list" in reason)
        val state = ModelFetchState().onFetchFailed(reason)
        assertTrue(state.manualFallback)
        assertNull(state.selectedModelId)
        assertTrue(
            "rejected the key" in
                DetectFetchResult.failureReasonFor(401, false),
        )
        assertTrue(
            "Couldn't reach" in
                DetectFetchResult.failureReasonFor(null, false),
        )
        assertTrue(
            "not with a model" in
                DetectFetchResult.failureReasonFor(200, false),
        )
    }

    @Test
    fun noUsableModelsStillAllowsManualEntry() {
        val result = ModelDiscovery.discover(
            """{"data":[{"id":"text-embedding-3-small"},
                        {"id":"tts-1"}]}""",
        )!!
        assertTrue(result.usable.isEmpty())
        val state = ModelFetchState().onFetchSucceeded(result)
        assertTrue(state.manualFallback)
        assertNull(state.selectedModelId)
        assertTrue("none usable here" in state.failureReason!!)
    }

    @Test
    fun fetchValidationNeedsOnlyUrlAndKey() {
        assertNull(
            CustomProviderRules.fetchValidationProblem(
                "https://api.example.com/v1", "sk-test",
            ),
        )
        assertTrue(
            CustomProviderRules.fetchValidationProblem(
                "http://api.example.com", "sk-test",
            )!!.contains("https://"),
        )
        assertTrue(
            CustomProviderRules.fetchValidationProblem(
                "https://api.example.com/v1", "",
            )!!.contains("API key"),
        )
    }
}
