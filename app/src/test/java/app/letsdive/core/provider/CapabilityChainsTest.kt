package app.letsdive.core.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapabilityChainsTest {
    private val now = 1_700_000_000_000L

    @Test fun llmOrderExact18() {
        assertEquals(
            listOf(
                "gemini", "groq", "requesty", "openrouter",
                "cloudflare-workers-ai", "zai-glm", "sambanova",
                "cerebras", "nvidia-nim", "alibaba-model-studio",
                "cohere", "opentyphoon", "scaleway", "anyapi", "llm7",
                "merkium", "api-airforce", "unorouter",
            ),
            MasterSequence.AUTO_ORDER,
        )
    }

    @Test fun orderIsNotPermissionResearchAndTrialSkip() {
        fun cand(id: String) = ChainCandidate(
            ProviderRegistry.provider(id)!!,
            ProviderRegistry.provider(id)!!.defaultModel,
            hasKey = true,
            usage = RouteUsage(0, 20, 2),
            testPassed = false, trialEnabled = false,
            accountIdPresent = true,
        )
        val r = FallbackChain.orderWithReasons(
            listOf(cand("zai-glm"), cand("cerebras"), cand("requesty")),
            preferredProviderId = null, nowMillis = now,
        )
        assertEquals(
            listOf("requesty"),
            r.chain.map { it.provider.providerId },
        )
    }

    @Test fun sttChainOrderAndCloudMicOffBlocksCloud() {
        assertEquals(
            "android-speech-recognizer",
            CapabilityChain.STT.ids.first(),
        )
        val off = CapabilityRouter.order(
            CapabilityChain.STT,
            CapabilityState(
                keyedIds = setOf("groq", "deepgram"),
                cloudMicEnabled = false, nowMillis = now,
            ),
        )
        assertEquals(
            listOf("android-speech-recognizer"),
            off.eligible.map { it.providerId },
        )
        assertTrue(off.skipped.any { it.reason == "cloud microphone is off" })

        val on = CapabilityRouter.order(
            CapabilityChain.STT,
            CapabilityState(
                keyedIds = setOf("groq"),
                cloudMicEnabled = true, nowMillis = now,
            ),
        )
        assertTrue(
            on.eligible.map { it.providerId }.contains("groq-whisper"),
        )
    }

    @Test fun ttsSilentDefault() {
        val silent = CapabilityRouter.order(
            CapabilityChain.TTS,
            CapabilityState(voiceOutputEnabled = false, nowMillis = now),
        )
        assertTrue(silent.eligible.isEmpty())
        assertTrue(silent.skipped.all { it.reason == "silent mode is on" ||
            it.reason.contains("not included") ||
            it.reason.contains("not connected") })
        val speaking = CapabilityRouter.order(
            CapabilityChain.TTS,
            CapabilityState(voiceOutputEnabled = true, nowMillis = now),
        )
        assertEquals(
            listOf("android-tts"),
            speaking.eligible.map { it.providerId },
        )
    }

    @Test fun privateDocLocalOcrOnly() {
        val r = CapabilityRouter.order(
            CapabilityChain.OCR,
            CapabilityState(
                keyedIds = setOf("ocr-space"),
                privateDocument = true, cloudOcrEnabled = false,
                nowMillis = now,
            ),
        )
        assertEquals(
            listOf("local-document-parsers"),
            r.eligible.map { it.providerId },
        )
        assertTrue(
            r.skipped.any {
                it.providerId == "ocr-space" &&
                    it.reason.contains("private document")
            },
        )
    }

    @Test fun memoryChainLexicalFallbackLast() {
        assertEquals("sqlite-fts", CapabilityChain.MEMORY.ids.last())
        val r = CapabilityRouter.order(
            CapabilityChain.MEMORY,
            CapabilityState(nowMillis = now),
        )
        // No keys: only local lexical search is eligible; local
        // embeddings are honestly not bundled.
        assertEquals(
            listOf("sqlite-fts"),
            r.eligible.map { it.providerId },
        )
    }

    @Test fun realtimeNeverDuplexLabel() {
        assertEquals(listOf("gemini-live"), CapabilityChain.REALTIME.ids)
        val r = CapabilityRouter.order(
            CapabilityChain.REALTIME,
            CapabilityState(keyedIds = setOf("gemini"), nowMillis = now),
        )
        assertTrue(r.eligible.isEmpty()) // registry-only, honest
    }

    @Test fun healthSkipAndRecover() {
        val failing = ProviderHealth(
            "groq-whisper", lastCheckMillis = now,
            consecutiveFailures = 3, lastErrorKind = "TRANSIENT",
        )
        val state = CapabilityState(
            keyedIds = setOf("groq"), cloudMicEnabled = true,
            healthById = mapOf("groq-whisper" to failing),
            nowMillis = now + 60_000,
        )
        val resting = CapabilityRouter.order(CapabilityChain.STT, state)
        assertFalse(
            resting.eligible.map { it.providerId }.contains("groq-whisper"),
        )
        val recovered = CapabilityRouter.order(
            CapabilityChain.STT,
            state.copy(nowMillis = now + CircuitBreaker.OPEN_MILLIS),
        )
        assertTrue(
            recovered.eligible.map { it.providerId }
                .contains("groq-whisper"),
        )
    }

    @Test fun registryStatusTruthfulCounts() {
        val counts = ProviderRegistry.ALL
            .groupingBy { registryStatus(it) }.eachCount()
        assertEquals(51, counts.values.sum())
        assertTrue((counts[RegistryStatus.NOT_BUNDLED] ?: 0) > 0)
        assertTrue((counts[RegistryStatus.REGISTRY_ONLY] ?: 0) > 0)
        assertTrue((counts[RegistryStatus.INTEGRATED] ?: 0) > 0)
    }

    @Test fun routingStepsTwelve() {
        assertEquals(12, RoutingSteps.STEPS.size)
    }
}
