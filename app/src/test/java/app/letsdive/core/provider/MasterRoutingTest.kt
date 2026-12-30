package app.letsdive.core.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MasterRoutingTest {
    private val now = 1_700_000_000_000L

    private fun cand(
        id: String,
        key: Boolean = true,
        testPassed: Boolean = true,
        trial: Boolean = false,
        account: Boolean = true,
        health: ProviderHealth? = null,
        usage: RouteUsage = RouteUsage(0),
    ): ChainCandidate {
        val p = ProviderRegistry.provider(id)!!
        return ChainCandidate(
            p, p.defaultModel, key, usage, health,
            testPassed = testPassed, trialEnabled = trial,
            accountIdPresent = account,
        )
    }

    private fun chain(vararg c: ChainCandidate) =
        FallbackChain.orderWithReasons(
            c.toList(), preferredProviderId = null, nowMillis = now,
        )

    private fun ids(r: ChainResult) = r.chain.map { it.provider.providerId }

    @Test fun masterSequenceExactOrder() {
        assertEquals(18, MasterSequence.AUTO_ORDER.size)
        assertEquals(
            listOf(
                "gemini", "groq", "requesty", "openrouter",
                "cloudflare-workers-ai", "zai-glm", "sambanova",
                "cerebras",
            ),
            MasterSequence.AUTO_ORDER.take(8),
        )
        val r = chain(
            cand("opentyphoon"), cand("cohere", trial = true),
            cand("sambanova"), cand("cloudflare-workers-ai"),
            cand("openrouter"), cand("requesty"), cand("groq"),
            cand("gemini"),
        )
        assertEquals(MasterSequence.AUTO_ORDER.take(5), ids(r))
    }

    @Test fun geminiToGroq() {
        // Gemini quarantined (permanent) -> Groq is next.
        val r = chain(
            cand("gemini", health = ProviderHealth("gemini", lastErrorKind = "AUTH")),
            cand("groq"),
        )
        assertEquals(listOf("groq"), ids(r))
        assertTrue(r.skipped.single().reason.contains("quarantined"))
    }

    @Test fun heavyUseDoesNotSkipGroq() {
        // No app daily cap: heavy local counting never skips a route.
        val r = chain(
            cand("groq", usage = RouteUsage(10_000)),
            cand("requesty"),
        )
        assertEquals(listOf("groq", "requesty"), ids(r))
        assertTrue(r.skipped.isEmpty())
    }

    @Test fun groqCoolingToRequesty() {
        val r = chain(
            cand("groq", health = ProviderHealth("groq", cooldownUntilMillis = now + 60_000)),
            cand("requesty"),
        )
        assertEquals(listOf("requesty"), ids(r))
        assertTrue(r.skipped.single().reason.contains("cooling down"))
    }

    @Test fun requestyToOpenRouter() {
        val cooling = ProviderHealth(
            "requesty", cooldownUntilMillis = now + 60_000,
        )
        val r = chain(cand("requesty", health = cooling), cand("openrouter"))
        assertEquals(listOf("openrouter"), ids(r))
    }

    @Test fun openRouterHeavyUseStillLeadsCloudflareCheckOrSkip() {
        val heavy = RouteUsage(10_000)
        val withAccount = chain(
            cand("openrouter", usage = heavy),
            cand("cloudflare-workers-ai", account = true),
        )
        assertEquals(
            listOf("openrouter", "cloudflare-workers-ai"), ids(withAccount),
        )

        val noAccount = chain(
            cand("openrouter", usage = heavy),
            cand("cloudflare-workers-ai", account = false),
            cand("sambanova"),
        )
        assertEquals(listOf("openrouter", "sambanova"), ids(noAccount))
        assertTrue(
            noAccount.skipped.any {
                it.providerId == "cloudflare-workers-ai" &&
                    it.reason == "needs account ID setup"
            },
        )
    }

    @Test fun noneAvailable() {
        val r = chain(cand("gemini", key = false), cand("groq", key = false))
        assertTrue(r.chain.isEmpty())
        assertTrue(r.explanation().contains("No AI is ready"))
    }

    @Test fun invalidKeyQuarantine() {
        assertTrue(
            Quarantine.isQuarantined(
                ProviderHealth("groq", lastErrorKind = "AUTH"),
            ),
        )
        assertTrue(
            Quarantine.isQuarantined(
                ProviderHealth("groq", lastErrorKind = "BAD_REQUEST"),
            ),
        )
        assertFalse(
            Quarantine.isQuarantined(
                ProviderHealth("groq", lastErrorKind = "RATE_LIMITED"),
            ),
        )
    }

    @Test fun recoverableFailuresSwitch() {
        // timeout/network, 429, 500/503 all move to next provider.
        assertTrue(FallbackChain.shouldSwitch(ErrorClassifier.fromIo("timeout")))
        assertTrue(FallbackChain.shouldSwitch(ErrorClassifier.fromHttpStatus(429, null)))
        assertTrue(FallbackChain.shouldSwitch(ErrorClassifier.fromHttpStatus(500, null)))
        assertTrue(FallbackChain.shouldSwitch(ErrorClassifier.fromHttpStatus(503, null)))
    }

    @Test fun circuitBreakerOpensAndHalfOpens() {
        val failing = ProviderHealth(
            "groq", lastCheckMillis = now, consecutiveFailures = 3,
            lastErrorKind = "TRANSIENT",
        )
        assertEquals(
            CircuitBreaker.State.OPEN,
            CircuitBreaker.state(failing, now + 60_000),
        )
        assertEquals(
            CircuitBreaker.State.HALF_OPEN,
            CircuitBreaker.state(failing, now + CircuitBreaker.OPEN_MILLIS),
        )
        val r = chain(cand("groq", health = failing), cand("requesty"))
        assertEquals(listOf("requesty"), ids(r))
    }

    @Test fun upstreamDedupAcrossGateways() {
        val attempted = setOf(UpstreamDedup.familyOf("google/gemma-4-31b-it"))
        assertTrue(
            UpstreamDedup.shouldSkip("openrouter", "gemma-4-31b", attempted),
        )
        assertFalse(
            UpstreamDedup.shouldSkip("groq", "gemma-4-31b", attempted),
        )
        assertFalse(
            UpstreamDedup.shouldSkip("openrouter", "gpt-oss-120b", attempted),
        )
    }

    @Test fun paidAndUnknownBlocked() {
        // LLM7 is research-only + unknown cost: no auto-route even keyed
        // without a test pass; paid never auto-routes.
        val r = chain(cand("llm7", testPassed = false), cand("requesty"))
        assertEquals(listOf("requesty"), ids(r))
        val paid = ProviderRegistry.OPENROUTER.copy(
            providerId = "paid-x", freeStatus = FreeStatus.PAID,
        )
        assertFalse(Verification.autoEligible(paid, true, true))
    }

    @Test fun trialDisabledByDefault() {
        val r = chain(cand("cerebras", trial = false), cand("requesty"))
        assertEquals(listOf("requesty"), ids(r))
        assertTrue(
            r.skipped.any { it.reason.contains("trial is off") },
        )
        // Enabled + test-passed trial may join (manual primary slot).
        val r2 = FallbackChain.orderWithReasons(
            listOf(cand("cerebras", trial = true), cand("requesty")),
            preferredProviderId = "cerebras", nowMillis = now,
        )
        assertEquals("cerebras", ids(r2).first())
    }

    @Test fun researchOnlyNeedsTestPass() {
        val r = chain(cand("merkium", testPassed = false), cand("requesty"))
        assertEquals(listOf("requesty"), ids(r))
    }

    @Test fun geminiGroqNeedTestPassHonestGate() {
        val r = chain(
            cand("gemini", testPassed = false),
            cand("groq", testPassed = false),
            cand("requesty"),
        )
        assertEquals(listOf("requesty"), ids(r))
        assertEquals(
            VerificationState.UNVERIFIED_QUOTA,
            Verification.of(ProviderRegistry.GEMINI),
        )
    }

    @Test fun cancellationAndRefusalNeverBypassed() {
        assertFalse(
            FallbackChain.shouldSwitch(
                ProviderFailure(
                    ProviderErrorKind.SAFETY_REFUSAL, "refused",
                ),
            ),
        )
        assertTrue(RefusalDetector.isRefusal("I can't help with that."))
        assertFalse(RefusalDetector.isRefusal("Here is the summary."))
        // CancellationException propagates in ProviderService (not a
        // ProviderFailure), so it can never trigger a switch.
    }

    @Test fun handoffPreservesCheckpointRedactsSecretsNoDuplicate() {
        val messages = listOf(
            ChatMessage("system", "Checkpoint: step 3 done, criteria met"),
            ChatMessage(
                "user",
                "continue with key sk-abc123456789 and next step: verify",
            ),
        )
        val pkg = Handoff.build(
            messages, "Gemini", "Groq",
            completedActions = listOf("sent email to owner"),
        )
        assertTrue(pkg.text.contains("step 3 done"))
        assertTrue(pkg.text.contains("do not repeat", ignoreCase = true))
        assertTrue(pkg.text.contains("sent email to owner"))
        assertTrue(pkg.text.contains(pkg.idempotencyMarker))
        assertFalse(pkg.text.contains("sk-abc"))
        val next = Handoff.messagesFor(messages, "Gemini", "Groq")
        assertEquals(messages.size + 1, next.size)
        assertEquals(messages, next.drop(1))
    }

    @Test fun midTaskLimitSwitchContinuesSameStepWithFullState() {
        // Gemini hits its limit mid-task (cooldown recorded): chain
        // moves to Groq, and Groq receives the identical task state
        // (checkpoint/journal/observation/criteria) plus a handoff
        // note - same step continues, nothing restarts or is lost.
        val messages = listOf(
            ChatMessage(
                "system",
                "Task: book train. Checkpoint: step 4/7, search done. " +
                    "Journal: opened app, typed route. Observation: " +
                    "results list visible. Criteria: cheapest under 500.",
            ),
            ChatMessage(
                "user", "Continue from step 4: tap the cheapest result.",
                imageBase64 = "aGVsbG8=", imageMimeType = "image/jpeg",
            ),
        )
        val r = chain(
            cand(
                "gemini",
                health = ProviderHealth(
                    "gemini", cooldownUntilMillis = now + 60_000,
                ),
                usage = RouteUsage(10_000),
            ),
            cand("groq"),
        )
        assertEquals(listOf("groq"), ids(r))
        assertTrue(r.skipped.single().reason.contains("cooling down"))
        val next = Handoff.messagesFor(messages, "Gemini", "Groq")
        // Originals byte-identical, vision frame included.
        assertEquals(messages, next.drop(1))
        assertEquals("aGVsbG8=", next.last().imageBase64)
        val note = next.first().content
        assertTrue(note.contains("Continuing the same task"))
        assertTrue(note.contains("step 4/7"))
        assertTrue(note.contains("do NOT repeat", ignoreCase = true))
        assertEquals(
            "Gemini limit reached, continuing with Groq",
            FallbackChain.switchMessage(
                ProviderRegistry.GROQ, fromName = "Gemini",
                failure = ErrorClassifier.fromHttpStatus(429, null),
            ),
        )
    }

    @Test fun healthMetricsPercentiles() {
        val records = (1..10).map {
            AttemptRecord("groq", "SUCCESS", it * 100L, jsonValid = it > 1)
        } + AttemptRecord("groq", "RATE_LIMITED", null, null)
        val m = HealthMetrics.from(records)
        assertEquals(11, m.attempts)
        assertEquals(1, m.rateLimited)
        assertEquals(500L, m.p50LatencyMs)
        assertEquals(900L, m.p95LatencyMs)
        assertTrue(m.jsonValidityRate!! > 0.8)
    }

    @Test fun modelRankingPrefersCapabilityAndFree() {
        val vision = ProviderRegistry.GEMINI.defaultModel!!
        val text = ProviderRegistry.GROQ.defaultModel!!
        assertTrue(
            ModelRanking.score(vision, TaskType.VISION, null) >
                ModelRanking.score(text, TaskType.VISION, null),
        )
    }
}
