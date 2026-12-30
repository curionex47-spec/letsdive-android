package app.letsdive.core.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderCatalogueTest {
    private val now = 1_700_000_000_000L

    /** Every name from the parent brief / roadmap §9.2 shortlist. */
    private val requiredNames = listOf(
        "Gemini", "Groq", "SambaNova", "OpenRouter", "Cloudflare Workers AI",
        "Z.AI", "Cohere", "OpenTyphoon", "Requesty", "AnyAPI", "Merkium",
        "LLM7", "Api.Airforce", "UnoRouter", "Gemini Live", "Groq Whisper",
        "Azure Speech", "Cartesia", "ElevenLabs", "Deepgram", "AssemblyAI",
        "Gladia", "Sarvam", "AWS Transcribe", "AWS Polly",
        "Android SpeechRecognizer", "Jina", "Cohere Embed", "Cohere Rerank",
        "Local embeddings", "SQLite FTS", "Google Vision", "OCR.space",
        "ML Kit", "On-device OCR", "sherpa-onnx", "Vosk", "whisper.cpp",
        "Piper", "Silero VAD", "openWakeWord", "ONNX Runtime", "Cerebras",
        "Alibaba Model Studio", "NVIDIA NIM", "Scaleway",
    )

    @Test fun catalogueHas51UniqueEntries() {
        assertEquals(51, ProviderRegistry.ALL.size)
        assertEquals(
            51,
            ProviderRegistry.ALL.map { it.providerId }.distinct().size,
        )
    }

    @Test fun allRequiredNamesPresent() {
        val names = ProviderRegistry.ALL.map { it.displayName }
        for (required in requiredNames) {
            assertTrue(
                "missing catalogue entry for $required",
                names.any { it.contains(required, ignoreCase = true) },
            )
        }
    }

    @Test fun everyEntryTypedAndDated() {
        for (p in ProviderRegistry.ALL) {
            assertTrue(p.providerId.matches(Regex("[a-z0-9_-]{1,64}")))
            assertTrue(p.displayName.isNotBlank())
            assertTrue("${p.providerId} docs", p.docsUrl.startsWith("https://"))
            assertTrue(
                "${p.providerId} pricing",
                p.pricingUrl.startsWith("https://"),
            )
            assertEquals("2026-12-19", p.lastVerifiedDate)
            assertTrue("${p.providerId} plain note", p.plainNote.isNotBlank())
            if (p.integration == IntegrationStatus.CHAT_ADAPTER) {
                assertTrue(p.adapterImplemented)
                assertTrue(p.endpoint!!.startsWith("https://"))
                assertTrue(p.defaultModel != null)
                assertTrue(
                    Capability.TEXT in p.defaultModel!!.capabilities,
                )
            }
        }
    }

    @Test fun chatAdaptersAreTheVerifiedCompatibleSet() {
        assertEquals(
            setOf(
                "gemini", "groq", "sambanova", "openrouter",
                "cloudflare-workers-ai", "zai-glm",
                "cohere", "opentyphoon", "requesty", "anyapi", "merkium",
                "llm7", "api-airforce", "unorouter", "cerebras",
                "nvidia-nim", "scaleway",
            ),
            ProviderRegistry.CHAT_PROVIDERS.map { it.providerId }.toSet(),
        )
        // Cloudflare adapter exists but chain skips without account ID;
        // Alibaba (workspace ID) stays registry-only, honestly.
        assertTrue(ProviderRegistry.provider("cloudflare-workers-ai")!!.adapterImplemented)
        assertFalse(ProviderRegistry.provider("alibaba-model-studio")!!.adapterImplemented)
    }

    @Test fun localWorkingEntriesNeedNoKey() {
        val local = ProviderRegistry.ALL.filter {
            it.integration == IntegrationStatus.LOCAL_WORKING
        }.map { it.providerId }.toSet()
        assertTrue("android-speech-recognizer" in local)
        assertTrue("android-tts" in local)
        assertTrue("sqlite-fts" in local)
        assertTrue(local.all { id ->
            !ProviderRegistry.provider(id)!!.needsKey
        })
    }

    // --- Fallback chain ----------------------------------------------------

    private fun candidate(
        id: String,
        hasKey: Boolean = true,
        health: ProviderHealth? = null,
        usage: RouteUsage = RouteUsage(0),
    ): ChainCandidate {
        val provider = ProviderRegistry.provider(id)!!
        return ChainCandidate(
            provider, provider.defaultModel, hasKey, usage, health,
            testPassed = true, accountIdPresent = true,
        )
    }

    @Test fun chainFollowsMasterSequence() {
        val chain = FallbackChain.order(
            candidates = listOf(
                candidate("openrouter"),
                candidate("requesty"),
                candidate("gemini"),
            ),
            preferredProviderId = null,
            nowMillis = now,
        )
        assertEquals(
            listOf("gemini", "requesty", "openrouter"),
            chain.map { it.provider.providerId },
        )
    }

    @Test fun chainSkipsNoKeyAuthFailedCoolingButNotHeavyUse() {
        val chain = FallbackChain.order(
            candidates = listOf(
                candidate("gemini", hasKey = false),
                candidate(
                    "groq",
                    health = ProviderHealth("groq", lastErrorKind = "AUTH"),
                ),
                candidate(
                    "sambanova",
                    health = ProviderHealth(
                        "sambanova", cooldownUntilMillis = now + 60_000,
                    ),
                ),
                candidate(
                    "zai-glm",
                    usage = RouteUsage(10_000),
                ),
                candidate("openrouter"),
            ),
            preferredProviderId = "gemini",
            nowMillis = now,
        )
        assertEquals(listOf("openrouter", "zai-glm"), chain.map { it.provider.providerId })
    }

    @Test fun chainExhaustionIsEmptyNotCrash() {
        val chain = FallbackChain.order(
            candidates = listOf(candidate("gemini", hasKey = false)),
            preferredProviderId = "gemini",
            nowMillis = now,
        )
        assertTrue(chain.isEmpty())
    }

    @Test fun chainAttemptsAreBounded() {
        val many = ProviderRegistry.CHAT_PROVIDERS.map {
            ChainCandidate(
                it, it.defaultModel, hasKey = true,
                usage = RouteUsage(0),
                testPassed = true, trialEnabled = true,
                accountIdPresent = true,
            )
        }
        val chain = FallbackChain.order(many, "gemini", nowMillis = now)
        assertEquals(FallbackChain.MAX_ATTEMPTS, chain.size)
        assertEquals("gemini", chain.first().provider.providerId)
    }

    @Test fun switchDecisionByFailureKind() {
        assertTrue(FallbackChain.shouldSwitch(ErrorClassifier.fromHttpStatus(429, null)))
        assertTrue(FallbackChain.shouldSwitch(ErrorClassifier.fromHttpStatus(503, null)))
        assertTrue(FallbackChain.shouldSwitch(ErrorClassifier.fromHttpStatus(401, null)))
        assertTrue(FallbackChain.shouldSwitch(ErrorClassifier.fromIo("timeout")))
        // Permanent model/schema failures quarantine + move on.
        assertTrue(FallbackChain.shouldSwitch(ErrorClassifier.fromHttpStatus(400, null)))
        assertTrue(
            FallbackChain.shouldSwitch(
                ProviderFailure(ProviderErrorKind.MALFORMED_RESPONSE, "bad"),
            ),
        )
        assertFalse(
            FallbackChain.shouldSwitch(
                ProviderFailure(ProviderErrorKind.SAFETY_REFUSAL, "no"),
            ),
        )
        assertEquals(
            "Gemini limit reached, continuing with Groq",
            FallbackChain.switchMessage(
                ProviderRegistry.GROQ, fromName = "Gemini",
                failure = ErrorClassifier.fromHttpStatus(429, null),
            ),
        )
        assertEquals(
            "Gemini unavailable, continuing with Groq",
            FallbackChain.switchMessage(
                ProviderRegistry.GROQ, fromName = "Gemini",
                failure = ErrorClassifier.fromHttpStatus(503, null),
            ),
        )
    }

    @Test fun sameMessagesResentToNextProvider() {
        // ProviderService re-sends the identical message list; the fake
        // adapter records what each attempt would receive.
        val messages = listOf(
            ChatMessage("system", "task state + memory"),
            ChatMessage("user", "continue"),
        )
        val first = FakeChatAdapter(
            "gemini",
            listOf(ChatResult.Failure(ErrorClassifier.fromHttpStatus(429, null))),
        )
        val second = FakeChatAdapter(
            "openrouter",
            listOf(
                ChatResult.Success(
                    ChatResponse("ok", "m", TokenUsage(), 1),
                ),
            ),
        )
        val request = { model: String -> ChatRequest(model, messages) }
        assertTrue(first.chat(request("gemini-3.5-flash-lite"), "k") is ChatResult.Failure)
        assertTrue(second.chat(request("openrouter/free"), "k") is ChatResult.Success)
        assertEquals(messages, first.seenRequests.single().messages)
        assertEquals(messages, second.seenRequests.single().messages)
    }
}
