package app.letsdive.core.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 13 custom providers: validation, endpoint shapes, Anthropic
 * Messages JSON, test-before-save state, chain eligibility.
 */
class CustomProviderPhase13Test {

    private fun def(
        shape: CustomApiShape = CustomApiShape.OPENAI_COMPATIBLE,
        baseUrl: String = "https://api.example.com/v1",
        vision: Boolean = false,
    ) = CustomProviderDef(
        providerId = "custom-my-gateway",
        displayName = "My gateway",
        baseUrl = baseUrl,
        shape = shape,
        modelId = "model-x",
        chainPosition = 0,
        visionCapable = vision,
    )

    @Test fun validationPlainWords() {
        assertNotNull(
            CustomProviderRules.validationProblem("", "https://a.b", "m", "k"),
        )
        assertTrue(
            CustomProviderRules.validationProblem(
                "X", "http://api.example.com", "m", "k",
            )!!.contains("https"),
        )
        assertNotNull(
            CustomProviderRules.validationProblem(
                "X", "https://api.example.com", "", "k",
            ),
        )
        assertTrue(
            CustomProviderRules.validationProblem(
                "X", "https://api.example.com", "m", "key with spaces",
            )!!.contains("spaces"),
        )
        assertNull(
            CustomProviderRules.validationProblem(
                "X", "https://api.example.com/v1", "m", "sk-123",
            ),
        )
    }

    @Test fun endpointShapes() {
        assertEquals(
            "https://api.example.com/v1/chat/completions",
            def().endpointUrl,
        )
        assertEquals(
            "https://api.example.com/v1/chat/completions",
            def(baseUrl = "https://api.example.com").endpointUrl,
        )
        assertEquals(
            "https://api.example.com/v1/messages",
            def(shape = CustomApiShape.ANTHROPIC_COMPATIBLE).endpointUrl,
        )
        assertEquals(
            "https://api.example.com/v1/messages",
            def(
                shape = CustomApiShape.ANTHROPIC_COMPATIBLE,
                baseUrl = "https://api.example.com/v1",
            ).endpointUrl,
        )
        // Full endpoint pasted by owner is respected.
        assertEquals(
            "https://gw.example.com/custom/chat/completions",
            def(baseUrl = "https://gw.example.com/custom/chat/completions")
                .endpointUrl,
        )
        assertEquals("api.example.com", def().apiHost)
        assertEquals("/v1/chat/completions", def().endpointPath)
    }

    @Test fun profileJoinsChainAsOwnerCustom() {
        val profile = def(vision = true).toProfile()
        assertTrue(profile.isChatUsable)
        assertEquals(
            VerificationState.OWNER_CUSTOM,
            Verification.of(profile),
        )
        // Eligible only after the recorded test pass (test-before-save).
        assertFalse(Verification.autoEligible(profile, false, false))
        assertTrue(Verification.autoEligible(profile, true, false))
        assertTrue(
            profile.defaultModel!!.capabilities
                .contains(Capability.VISION),
        )
        // Cost honestly unconfirmed, never claimed free.
        assertEquals(FreeStatus.UNKNOWN, profile.freeStatus)
    }

    @Test fun providerIdSlugAndCollision() {
        assertEquals(
            "custom-my-gateway",
            CustomProviderRules.providerIdFor("My Gateway!", emptySet()),
        )
        assertEquals(
            "custom-my-gateway-2",
            CustomProviderRules.providerIdFor(
                "My Gateway", setOf("custom-my-gateway"),
            ),
        )
    }

    @Test fun testBeforeSaveStateMachine() {
        var state = TestBeforeSaveState()
        val fp = state.fingerprint(
            "gemini", "https://x", "", "model", "key-1",
        )
        assertFalse(state.canSave(fp)) // never save-then-test
        state = state.onTestStarted()
        assertFalse(state.canSave(fp))
        state = state.onTestPassed(fp)
        assertTrue(state.canSave(fp))
        // Editing the key after green test locks Save again.
        val editedFp = state.fingerprint(
            "gemini", "https://x", "", "model", "key-2",
        )
        assertFalse(state.canSave(editedFp))
        state = state.onEdited()
        assertFalse(state.canSave(fp))
        // Failed test never unlocks.
        state = state.onTestFailed("bad key")
        assertFalse(state.canSave(fp))
        assertEquals("bad key", state.lastProblem)
    }

    @Test fun anthropicBodyShape() {
        val body = AnthropicJson.buildRequestBody(
            ChatRequest(
                modelId = "claude-x",
                messages = listOf(
                    ChatMessage("system", "Be brief."),
                    ChatMessage("user", "Reply ok"),
                ),
                maxOutputTokens = 64,
            ),
        )
        val parsed = JsonParser(body).parseValue() as Map<*, *>
        assertEquals("claude-x", parsed["model"])
        assertEquals(64.0, (parsed["max_tokens"] as Number).toDouble(), 0.0)
        assertEquals("Be brief.", parsed["system"])
        val messages = parsed["messages"] as List<*>
        assertEquals(1, messages.size)
        val first = messages[0] as Map<*, *>
        assertEquals("user", first["role"])
        assertEquals("Reply ok", first["content"])
    }

    @Test fun anthropicVisionBodyAndParse() {
        val body = AnthropicJson.buildRequestBody(
            ChatRequest(
                modelId = "claude-x",
                messages = listOf(
                    ChatMessage(
                        "user", "Where is Search?",
                        imageBase64 = "QUJD",
                    ),
                ),
            ),
        )
        val parsed = JsonParser(body).parseValue() as Map<*, *>
        val content = ((parsed["messages"] as List<*>)[0] as Map<*, *>)["content"]
            as List<*>
        val image = content[0] as Map<*, *>
        assertEquals("image", image["type"])
        val source = image["source"] as Map<*, *>
        assertEquals("base64", source["type"])
        assertEquals("image/jpeg", source["media_type"])
        assertEquals("QUJD", source["data"])

        val result = AnthropicJson.parseResponse(
            """{"model":"claude-x","content":[{"type":"text","text":"ok"}],""" +
                """"usage":{"input_tokens":10,"output_tokens":2}}""",
            latencyMs = 42,
        )
        assertTrue(result is ChatResult.Success)
        result as ChatResult.Success
        assertEquals("ok", result.response.text)
        assertEquals(10, result.response.usage.inputTokens)
        assertEquals(2, result.response.usage.outputTokens)
    }

    @Test fun openAiVisionBodyShape() {
        val body = ChatJson.buildRequestBody(
            ChatRequest(
                modelId = "gemini-x",
                messages = listOf(
                    ChatMessage(
                        "user", "Where is Search?",
                        imageBase64 = "QUJD",
                    ),
                ),
            ),
        )
        val parsed = JsonParser(body).parseValue() as Map<*, *>
        val content = ((parsed["messages"] as List<*>)[0] as Map<*, *>)["content"]
            as List<*>
        assertEquals("text", (content[0] as Map<*, *>)["type"])
        val image = content[1] as Map<*, *>
        assertEquals("image_url", image["type"])
        val url = (image["image_url"] as Map<*, *>)["url"] as String
        assertEquals("data:image/jpeg;base64,QUJD", url)
        // Text-only messages stay plain strings (no shape change).
        val plain = ChatJson.buildRequestBody(
            ChatRequest("m", listOf(ChatMessage("user", "hi"))),
        )
        val plainParsed = JsonParser(plain).parseValue() as Map<*, *>
        assertEquals(
            "hi",
            ((plainParsed["messages"] as List<*>)[0] as Map<*, *>)["content"],
        )
    }
}
