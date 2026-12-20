package app.letsdive.core.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 13 auto-detection decision logic with fixture responses:
 * URL hints, /models probe shapes, auth/error shapes, uncertainty.
 */
class ProviderDetectionTest {

    private fun probe(status: Int?, body: String = "") =
        ProviderDetection.ProbeOutcome(status, body)

    @Test fun urlHints() {
        assertEquals(
            CustomApiShape.ANTHROPIC_COMPATIBLE,
            ProviderDetection.hintFromUrl(
                "https://api.anthropic.com",
            ),
        )
        assertEquals(
            CustomApiShape.ANTHROPIC_COMPATIBLE,
            ProviderDetection.hintFromUrl(
                "https://gw.example.com/v1/messages",
            ),
        )
        assertEquals(
            CustomApiShape.OPENAI_COMPATIBLE,
            ProviderDetection.hintFromUrl(
                "https://api.openai.com/v1",
            ),
        )
        assertEquals(
            CustomApiShape.OPENAI_COMPATIBLE,
            ProviderDetection.hintFromUrl(
                "https://gw.example.com/v1/chat/completions",
            ),
        )
        assertNull(
            ProviderDetection.hintFromUrl(
                "https://gw.example.com/v1",
            ),
        )
    }

    @Test fun modelsUrlDerivation() {
        assertEquals(
            "https://gw.example.com/v1/models",
            ProviderDetection.modelsUrl("https://gw.example.com/v1"),
        )
        assertEquals(
            "https://gw.example.com/v1/models",
            ProviderDetection.modelsUrl("https://gw.example.com"),
        )
        assertEquals(
            "https://gw.example.com/v1/models",
            ProviderDetection.modelsUrl(
                "https://gw.example.com/v1/chat/completions",
            ),
        )
        assertEquals(
            "https://gw.example.com/v1/models",
            ProviderDetection.modelsUrl(
                "https://gw.example.com/v1/messages",
            ),
        )
    }

    @Test fun openAiModelsProbeIsCertain() {
        val decision = ProviderDetection.decide(
            hint = null,
            modelsProbe = probe(
                200,
                """{"object":"list","data":[{"id":"model-x","object":"model"}]}""",
            ),
        )
        assertEquals(CustomApiShape.OPENAI_COMPATIBLE, decision.shape)
        assertEquals(
            ProviderDetection.Confidence.CERTAIN,
            decision.confidence,
        )
    }

    @Test fun anthropicModelsProbeIsCertain() {
        val decision = ProviderDetection.decide(
            hint = null,
            modelsProbe = probe(
                200,
                """{"data":[{"type":"model","id":"claude-x","display_name":"Claude X"}],"has_more":false}""",
            ),
        )
        assertEquals(
            CustomApiShape.ANTHROPIC_COMPATIBLE,
            decision.shape,
        )
        assertEquals(
            ProviderDetection.Confidence.CERTAIN,
            decision.confidence,
        )
    }

    @Test fun successfulTestIsCertainEitherShape() {
        val anthropic = ProviderDetection.decide(
            hint = null,
            anthropicTest = ProviderDetection.ProbeOutcome(
                200, testSucceeded = true,
            ),
        )
        assertEquals(
            CustomApiShape.ANTHROPIC_COMPATIBLE,
            anthropic.shape,
        )
        val openAi = ProviderDetection.decide(
            hint = CustomApiShape.ANTHROPIC_COMPATIBLE,
            openAiTest = ProviderDetection.ProbeOutcome(
                200,
                """{"choices":[{"message":{"content":"ok"}}]}""",
            ),
        )
        // Evidence beats the URL hint.
        assertEquals(CustomApiShape.OPENAI_COMPATIBLE, openAi.shape)
    }

    @Test fun anthropicAuthErrorShapeRecognised() {
        val decision = ProviderDetection.decide(
            hint = null,
            modelsProbe = probe(404, """{"error":"not found"}"""),
            anthropicTest = probe(
                401,
                """{"type":"error","error":{"type":"authentication_error","message":"invalid x-api-key"}}""",
            ),
        )
        assertEquals(
            CustomApiShape.ANTHROPIC_COMPATIBLE,
            decision.shape,
        )
        assertEquals(
            ProviderDetection.Confidence.LIKELY,
            decision.confidence,
        )
        assertTrue(decision.reason.contains("check the key"))
    }

    @Test fun openAiAuthErrorShapeRecognised() {
        val decision = ProviderDetection.decide(
            hint = null,
            openAiTest = probe(
                401,
                """{"error":{"message":"Incorrect API key","type":"invalid_request_error","code":"invalid_api_key"}}""",
            ),
            anthropicTest = probe(404, "not found"),
        )
        assertEquals(CustomApiShape.OPENAI_COMPATIBLE, decision.shape)
        assertEquals(
            ProviderDetection.Confidence.LIKELY,
            decision.confidence,
        )
    }

    @Test fun ruledOutEndpointDecides() {
        val decision = ProviderDetection.decide(
            hint = null,
            anthropicTest = probe(405, "method not allowed"),
        )
        assertEquals(CustomApiShape.OPENAI_COMPATIBLE, decision.shape)
    }

    @Test fun uncertainAsksForManualPick() {
        val decision = ProviderDetection.decide(
            hint = null,
            modelsProbe = probe(500, "boom"),
            openAiTest = probe(500, "boom"),
            anthropicTest = probe(500, "boom"),
        )
        assertNull(decision.shape)
        assertEquals(
            ProviderDetection.Confidence.UNCERTAIN,
            decision.confidence,
        )
        assertTrue(decision.reason.contains("pick the kind"))
    }

    @Test fun hintUsedWhenProbesInconclusive() {
        val decision = ProviderDetection.decide(
            hint = CustomApiShape.ANTHROPIC_COMPATIBLE,
            modelsProbe = probe(500, "boom"),
        )
        assertEquals(
            CustomApiShape.ANTHROPIC_COMPATIBLE,
            decision.shape,
        )
        assertEquals(
            ProviderDetection.Confidence.LIKELY,
            decision.confidence,
        )
    }

    @Test fun tryOrderHintFirst() {
        assertEquals(
            listOf(
                CustomApiShape.ANTHROPIC_COMPATIBLE,
                CustomApiShape.OPENAI_COMPATIBLE,
            ),
            ProviderDetection.tryOrder(
                CustomApiShape.ANTHROPIC_COMPATIBLE,
            ),
        )
        assertEquals(
            CustomApiShape.OPENAI_COMPATIBLE,
            ProviderDetection.tryOrder(null).first(),
        )
    }

    @Test fun detectedLinePlainWords() {
        val decision = ProviderDetection.Decision(
            CustomApiShape.ANTHROPIC_COMPATIBLE,
            ProviderDetection.Confidence.CERTAIN,
            "Anthropic-style reply received",
        )
        assertEquals(
            "Detected: Anthropic-compatible ✓ Connected — now Save.",
            ProviderDetection.detectedLine(decision, connected = true),
        )
    }
}
