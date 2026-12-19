package app.letsdive.core.provider

import app.letsdive.core.zerospend.PricingState
import javax.crypto.KeyGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ProviderCoreTest {
    private val now = 1_700_000_000_000L

    private fun usage(today: Int = 0, cap: Int = 20, reserve: Int = 2) =
        RouteUsage(requestsToday = today, localDailyCap = cap, reserveRequests = reserve)

    // --- Registry truthfulness -------------------------------------------

    @Test fun onlyOpenRouterIsVerifiedFreeAndSelectable() {
        val verified = ProviderRegistry.ALL.flatMap { p ->
            p.models.filter { it.pricingState == PricingState.VERIFIED_FREE }
                .map { "${p.providerId}/${it.modelId}" }
        }
        assertEquals(listOf("openrouter/openrouter/free"), verified)
    }

    @Test fun unverifiedProvidersAreUnknownNotGuessedFree() {
        assertEquals(
            PricingState.UNKNOWN,
            ProviderRegistry.model("gemini", "gemini-3.5-flash-lite")!!.pricingState,
        )
        assertEquals(
            PricingState.UNKNOWN,
            ProviderRegistry.model("groq", "openai/gpt-oss-20b")!!.pricingState,
        )
        assertNull(ProviderRegistry.model("gemini", "gemini-3.5-flash-lite")!!.publishedFreeRpd)
    }

    // --- Routing ----------------------------------------------------------

    @Test fun routerSelectsVerifiedFreeRoute() {
        val d = ProviderRouter.route(
            RoutingRequest(), ProviderRegistry.ALL,
            mapOf("openrouter" to usage()), emptyMap(),
            zeroSpendEnabled = true, nowMillis = now,
        )
        assertTrue(d is RoutingDecision.Selected)
        assertEquals("openrouter", (d as RoutingDecision.Selected).provider.providerId)
    }

    @Test fun routerPausesWhenLocalCapExhaustedNoPaidFallback() {
        val d = ProviderRouter.route(
            RoutingRequest(), ProviderRegistry.ALL,
            mapOf("openrouter" to usage(today = 18, cap = 20, reserve = 2)),
            emptyMap(), zeroSpendEnabled = true, nowMillis = now,
        )
        assertTrue(d is RoutingDecision.Paused)
        assertTrue((d as RoutingDecision.Paused).reasons.first().contains("never falls back"))
    }

    @Test fun routerBlocksUnknownPriceEvenWithZeroSpendOff() {
        val onlyGroq = listOf(ProviderRegistry.GROQ)
        val d = ProviderRouter.route(
            RoutingRequest(), onlyGroq,
            mapOf("groq" to usage()), emptyMap(),
            zeroSpendEnabled = false, nowMillis = now,
        )
        assertTrue(d is RoutingDecision.Paused)
    }

    @Test fun routerRespectsCooldownAndCapabilityAndPrivacy() {
        val cooling = ProviderHealth("openrouter", cooldownUntilMillis = now + 60_000)
        val d1 = ProviderRouter.route(
            RoutingRequest(), ProviderRegistry.ALL,
            mapOf("openrouter" to usage()),
            mapOf("openrouter" to cooling),
            zeroSpendEnabled = true, nowMillis = now,
        )
        assertTrue(d1 is RoutingDecision.Paused)

        val d2 = ProviderRouter.route(
            RoutingRequest(requiredCapabilities = setOf(Capability.TRANSCRIPTION)),
            ProviderRegistry.ALL, mapOf("openrouter" to usage()), emptyMap(),
            zeroSpendEnabled = true, nowMillis = now,
        )
        assertTrue(d2 is RoutingDecision.Paused)

        val d3 = ProviderRouter.route(
            RoutingRequest(sensitivity = DataSensitivity.SENSITIVE),
            ProviderRegistry.ALL, mapOf("openrouter" to usage()), emptyMap(),
            zeroSpendEnabled = true, nowMillis = now,
        )
        assertTrue("sensitive content must not go to unknown/may-train routes",
            d3 is RoutingDecision.Paused)
    }

    @Test fun providerSwitchPreservesSelectionLogic() {
        // Preferred provider is groq (blocked); router must switch to the
        // verified-free route rather than using the blocked preference.
        val d = ProviderRouter.route(
            RoutingRequest(preferredProviderId = "groq"), ProviderRegistry.ALL,
            mapOf("openrouter" to usage(), "groq" to usage()), emptyMap(),
            zeroSpendEnabled = true, nowMillis = now,
        )
        assertTrue(d is RoutingDecision.Selected)
        assertEquals("openrouter", (d as RoutingDecision.Selected).provider.providerId)
    }

    // --- Quota math --------------------------------------------------------

    @Test fun effectiveLimitIsMinOfPublishedAndLocalMinusReserve() {
        assertEquals(18, usage(cap = 20, reserve = 2).effectiveLimit(50))
        assertEquals(8, usage(cap = 20, reserve = 2).effectiveLimit(10))
        assertEquals(0, usage(cap = 2, reserve = 5).effectiveLimit(50))
        assertNull(RouteUsage(0, localDailyCap = 0).effectiveLimit(null))
    }

    @Test fun quotaPauseReasonAtCapAndUnknownBound() {
        assertNull(QuotaMath.pauseReason(usage(today = 3), 50))
        assertTrue(QuotaMath.pauseReason(usage(today = 18), 50)!!.contains("pauses"))
        assertTrue(
            QuotaMath.pauseReason(RouteUsage(0, 0), null)!!.contains("No reliable"),
        )
    }

    @Test fun epochDayIsDeterministicUtc() {
        assertEquals(0L, QuotaMath.epochDay(0))
        assertEquals(1L, QuotaMath.epochDay(86_400_000L))
        assertEquals(-1L, QuotaMath.epochDay(-1L))
    }

    // --- Error classification / retry --------------------------------------

    @Test fun httpStatusClassification() {
        assertEquals(ProviderErrorKind.AUTH, ErrorClassifier.fromHttpStatus(401, null).kind)
        assertEquals(ProviderErrorKind.AUTH, ErrorClassifier.fromHttpStatus(403, null).kind)
        assertEquals(
            ProviderErrorKind.RATE_LIMITED,
            ErrorClassifier.fromHttpStatus(429, "30").kind,
        )
        assertEquals(30_000L, ErrorClassifier.fromHttpStatus(429, "30").retryAfterMillis)
        assertEquals(
            ProviderErrorKind.BAD_REQUEST,
            ErrorClassifier.fromHttpStatus(404, null).kind,
        )
        assertEquals(
            ProviderErrorKind.TRANSIENT,
            ErrorClassifier.fromHttpStatus(503, null).kind,
        )
    }

    @Test fun retryOnlyTransientBounded() {
        val transient = ErrorClassifier.fromHttpStatus(500, null)
        assertTrue(RetryPolicy.shouldRetry(transient, 0))
        assertTrue(RetryPolicy.shouldRetry(transient, 1))
        assertFalse(RetryPolicy.shouldRetry(transient, 2))
        assertFalse(RetryPolicy.shouldRetry(ErrorClassifier.fromHttpStatus(429, null), 0))
        assertFalse(RetryPolicy.shouldRetry(ErrorClassifier.fromHttpStatus(401, null), 0))
        assertTrue(RetryPolicy.backoffMillis(1) > RetryPolicy.backoffMillis(0))
    }

    @Test fun cooldownHonoursRetryAfterCapped() {
        assertEquals(30_000L, ErrorClassifier.cooldownMillis(
            ErrorClassifier.fromHttpStatus(429, "30")))
        assertEquals(60_000L, ErrorClassifier.cooldownMillis(
            ErrorClassifier.fromHttpStatus(429, null)))
        assertEquals(3_600_000L, ErrorClassifier.cooldownMillis(
            ErrorClassifier.fromHttpStatus(429, "99999")))
    }

    // --- JSON + redaction ----------------------------------------------------

    @Test fun requestBodyContainsModelAndEscapedPromptButNoKey() {
        val body = ChatJson.buildRequestBody(
            ChatRequest("openrouter/free", listOf(ChatMessage("user", "hi \"there\"\nline2"))),
        )
        assertTrue(body.contains("\"model\":\"openrouter/free\""))
        assertTrue(body.contains("hi \\\"there\\\"\\nline2"))
        assertFalse(body.contains("sk-"))
        assertFalse(body.lowercase().contains("authorization"))
    }

    @Test fun parseResponseExtractsTextModelAndUsage() {
        val body = """{"model":"some/free-model","choices":[{"message":
            {"role":"assistant","content":"ok"}}],
            "usage":{"prompt_tokens":11,"completion_tokens":1,"total_tokens":12}}"""
        val result = ChatJson.parseResponse(body, latencyMs = 42)
        assertTrue(result is ChatResult.Success)
        val r = (result as ChatResult.Success).response
        assertEquals("ok", r.text)
        assertEquals("some/free-model", r.actualModelId)
        assertEquals(12, r.usage.totalTokens)
        assertTrue(r.usage.fromProvider)
        assertEquals(42L, r.latencyMs)
    }

    @Test fun parseMalformedResponseFailsHonestly() {
        assertTrue(ChatJson.parseResponse("not json", 1) is ChatResult.Failure)
        assertTrue(ChatJson.parseResponse("""{"choices":[]}""", 1) is ChatResult.Failure)
        val f = ChatJson.parseResponse("{}", 1) as ChatResult.Failure
        assertEquals(ProviderErrorKind.MALFORMED_RESPONSE, f.failure.kind)
    }

    @Test fun redactorScrubsKeyShapes() {
        val dirty = "failed with sk-abc123456789 and Authorization: Bearer xyz987654321 " +
            "key AIzaSyD1234567890abcd gsk_1234567890abcd"
        val clean = Redactor.scrub(dirty)
        assertFalse(clean.contains("sk-abc"))
        assertFalse(clean.contains("xyz987"))
        assertFalse(clean.contains("AIza"))
        assertFalse(clean.contains("gsk_"))
        assertTrue(Redactor.containsSecret(dirty))
        assertFalse(Redactor.containsSecret("ordinary error text"))
    }

    // --- Crypto round-trip (pure JCE; Keystore supplies the key on device) ---

    @Test fun secretCryptoRoundTripAndTamperDetection() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val blob = SecretCrypto.encrypt(key, "sk-test-key-value")
        assertFalse(String(blob, Charsets.ISO_8859_1).contains("sk-test-key-value"))
        assertEquals("sk-test-key-value", SecretCrypto.decrypt(key, blob))
        val tampered = blob.copyOf().also { it[it.lastIndex] = (it[it.lastIndex] + 1).toByte() }
        try {
            SecretCrypto.decrypt(key, tampered)
            fail("tampered ciphertext must not decrypt")
        } catch (expected: Exception) {
            // GCM tag failure — correct.
        }
        // Fresh IV per encryption: same plaintext, different blob.
        val blob2 = SecretCrypto.encrypt(key, "sk-test-key-value")
        assertFalse(blob.contentEquals(blob2))
    }

    // --- Fake adapter --------------------------------------------------------

    @Test fun fakeAdapterScriptsResultsAndRecordsRequests() {
        val fake = FakeChatAdapter(
            scripted = listOf(
                ChatResult.Failure(ErrorClassifier.fromHttpStatus(503, null)),
                ChatResult.Success(ChatResponse("ok", "m", TokenUsage(), 1)),
            ),
        )
        val req = ChatRequest("openrouter/free", listOf(ChatMessage("user", "hi")))
        assertTrue(fake.chat(req, "key") is ChatResult.Failure)
        assertTrue(fake.chat(req, "key") is ChatResult.Success)
        assertEquals(2, fake.calls)
        assertEquals(2, fake.seenRequests.size)
    }
}
