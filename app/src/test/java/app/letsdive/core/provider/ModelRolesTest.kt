package app.letsdive.core.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelRolesTest {

    private fun candidate(
        id: String,
        vision: Boolean = false,
        tools: Boolean = true,
        json: Boolean = true,
        unverified: Boolean = false,
        score: Int = 50,
        contextTokens: Int? = 128_000,
        inputModalities: List<String> = listOf("text"),
        outputModalities: List<String> = listOf("text"),
        capabilityWords: List<String> = emptyList(),
        zeroSpend: Boolean = true,
        providerId: String = "p1",
    ) = RoleCandidate(
        usable = UsableModel(
            model = FetchedModel(
                id = id,
                contextTokens = contextTokens,
                inputModalities = inputModalities,
                outputModalities = outputModalities,
                capabilityWords = capabilityWords,
            ),
            vision = vision,
            tools = tools,
            json = json,
            unverified = unverified,
            score = score,
        ),
        zeroSpendEligible = zeroSpend,
        providerId = providerId,
    )

    @Test
    fun `main prefers tools json context over tiny unverified`() {
        val strong = candidate("big-model", vision = true)
        val weak = candidate(
            "tiny-mini", tools = false, json = true,
            unverified = true, contextTokens = 16_000, score = 0,
        )
        val order = ModelRoles.fallbackOrder(
            ModelRole.MAIN, listOf(weak, strong),
        )
        assertEquals(listOf("big-model", "tiny-mini"), order.map { it.id })
    }

    @Test
    fun `main rejects model with neither tools nor json`() {
        val bare = candidate("bare", tools = false, json = false)
        val scored = ModelRoles.score(ModelRole.MAIN, bare)
        assertFalse(scored.eligible)
        assertTrue(scored.disqualifiers.any { "tools" in it })
        assertNull(ModelRoles.pick(ModelRole.MAIN, listOf(bare)))
    }

    @Test
    fun `main rejects known tiny context`() {
        val small = candidate("small-ctx", contextTokens = 4_096)
        assertFalse(ModelRoles.score(ModelRole.MAIN, small).eligible)
        // Unknown context is not a disqualifier, just no points.
        val unknown = candidate("unknown-ctx", contextTokens = null)
        assertTrue(ModelRoles.score(ModelRole.MAIN, unknown).eligible)
    }

    @Test
    fun `vision requires image input`() {
        val blind = candidate("blind", vision = false)
        val seeing = candidate("seeing", vision = true, score = 0)
        assertFalse(ModelRoles.score(ModelRole.VISION, blind).eligible)
        assertEquals(
            "seeing",
            ModelRoles.pick(ModelRole.VISION, listOf(blind, seeing))?.id,
        )
        assertNull(ModelRoles.pick(ModelRole.VISION, listOf(blind)))
    }

    @Test
    fun `light prefers mini flash variants`() {
        val big = candidate("big-model", contextTokens = 1_000_000)
        val flash = candidate("fast-flash", contextTokens = 64_000)
        assertEquals(
            "fast-flash",
            ModelRoles.pick(ModelRole.LIGHT, listOf(big, flash))?.id,
        )
        // Any chat model can still serve light as a fallback.
        assertEquals(
            "big-model",
            ModelRoles.pick(ModelRole.LIGHT, listOf(big))?.id,
        )
    }

    @Test
    fun `voice requires audio and credits both directions`() {
        val textOnly = candidate("text-only")
        val omni = candidate(
            "omni-model",
            inputModalities = listOf("text", "audio"),
            outputModalities = listOf("text", "audio"),
        )
        assertFalse(ModelRoles.score(ModelRole.VOICE, textOnly).eligible)
        assertEquals(
            "omni-model",
            ModelRoles.pick(ModelRole.VOICE, listOf(textOnly, omni))?.id,
        )
        val reasons = ModelRoles.score(ModelRole.VOICE, omni).reasons
        assertTrue("hears audio" in reasons)
        assertTrue("speaks audio" in reasons)
    }

    @Test
    fun `voice capability word credits hearing only not speech`() {
        val hearer = candidate(
            "hearer", capabilityWords = listOf("audio-input"),
        )
        val scored = ModelRoles.score(ModelRole.VOICE, hearer)
        assertTrue(scored.eligible)
        assertTrue("hears audio" in scored.reasons)
        assertFalse("speaks audio" in scored.reasons)
    }

    @Test
    fun `zero spend flag gates every role by default`() {
        val paid = candidate(
            "paid-vision", vision = true, zeroSpend = false,
            inputModalities = listOf("text", "audio", "image"),
            outputModalities = listOf("text", "audio"),
        )
        for (role in ModelRole.entries) {
            assertFalse(ModelRoles.score(role, paid).eligible)
            assertNull(ModelRoles.pick(role, listOf(paid)))
            assertEquals(
                "paid-vision",
                ModelRoles.pick(
                    role, listOf(paid), requireZeroSpend = false,
                )?.id,
            )
        }
    }

    @Test
    fun `assign prefers same model for vision when close`() {
        val main = candidate(
            "main-vision", vision = true, contextTokens = 1_000_000,
        )
        val slightlyBetterVision = candidate(
            "vision-plus", vision = true, score = 90,
            contextTokens = 160_000,
        )
        val assignment = ModelRoles.assign(
            listOf(main, slightlyBetterVision),
        )
        assertEquals("main-vision", assignment.main?.id)
        assertTrue(assignment.sameModelVision)
        assertEquals("main-vision", assignment.vision?.id)
    }

    @Test
    fun `assign uses separate vision when clearly stronger or main blind`() {
        val blindMain = candidate("blind-main", vision = false)
        val seeing = candidate("seeing", vision = true)
        val a = ModelRoles.assign(listOf(blindMain, seeing))
        assertFalse(a.sameModelVision)
        assertEquals("seeing", a.vision?.id)

        val weakVisionMain = candidate(
            "main-weak-vision", vision = true, tools = true,
            json = false, unverified = true, score = 0,
            contextTokens = 16_000,
        )
        val strongVision = candidate(
            "vision-strong", vision = true, tools = false,
            json = false, score = 90, contextTokens = 256_000,
        )
        val b = ModelRoles.assign(listOf(weakVisionMain, strongVision))
        assertEquals("vision-strong", b.vision?.id)
        assertFalse(b.sameModelVision)
    }

    @Test
    fun `assign with no candidates gives honest nulls`() {
        val assignment = ModelRoles.assign(emptyList())
        for (role in ModelRole.entries) {
            assertNull(assignment.pick(role))
        }
        assertFalse(assignment.sameModelVision)
    }

    @Test
    fun `fallback order is deterministic and supports exclusion`() {
        val a = candidate("a-model")
        val b = candidate("b-model")
        val order = ModelRoles.fallbackOrder(
            ModelRole.MAIN, listOf(b, a),
        )
        assertEquals(listOf("a-model", "b-model"), order.map { it.id })
        val afterFailure = ModelRoles.fallbackOrder(
            ModelRole.MAIN, listOf(b, a), excludeIds = setOf("a-model"),
        )
        assertEquals(listOf("b-model"), afterFailure.map { it.id })
        val all = ModelRoles.fallbackOrders(listOf(a, b))
        assertEquals(ModelRole.entries.toSet(), all.keys)
    }

    @Test
    fun `candidatesFromFetched drops non-chat and defaults unpaid`() {
        val fetched = listOf(
            FetchedModel(id = "gpt-4o", contextTokens = 128_000),
            FetchedModel(id = "text-embedding-3-small"),
            FetchedModel(id = "whisper-1"),
        )
        val candidates = ModelRoles.candidatesFromFetched(fetched)
        assertEquals(listOf("gpt-4o"), candidates.map { it.id })
        // No pricing verdict supplied: not zero-spend eligible.
        assertFalse(candidates.single().zeroSpendEligible)
        assertNull(ModelRoles.pick(ModelRole.MAIN, candidates))

        val verified = ModelRoles.candidatesFromFetched(
            fetched, providerId = "free-route",
        ) { it.id == "gpt-4o" }
        assertEquals(
            "gpt-4o",
            ModelRoles.pick(ModelRole.MAIN, verified)?.id,
        )
        assertEquals("free-route", verified.single().providerId)
    }

    @Test
    fun `switch requires a fresh passing test`() {
        val current = candidate("current")
        val next = candidate("next")
        val now = 1_000_000_000L
        assertEquals(
            SwitchDecision.TEST_FIRST,
            ModelRoles.decideSwitch(
                current, next, ModelRole.MAIN, test = null, nowMillis = now,
            ).decision,
        )
        assertEquals(
            SwitchDecision.SWITCH,
            ModelRoles.decideSwitch(
                current, next, ModelRole.MAIN,
                ModelTestResult(passed = true, testedAtMillis = now - 1_000),
                nowMillis = now,
            ).decision,
        )
        // First-ever activation is gated the same way.
        assertEquals(
            SwitchDecision.TEST_FIRST,
            ModelRoles.decideSwitch(
                null, next, ModelRole.MAIN, test = null, nowMillis = now,
            ).decision,
        )
    }

    @Test
    fun `switch rejects failed stale and ineligible candidates`() {
        val current = candidate("current")
        val next = candidate("next")
        val now = 1_000_000_000L
        assertEquals(
            SwitchDecision.REJECT_CANDIDATE,
            ModelRoles.decideSwitch(
                current, next, ModelRole.MAIN,
                ModelTestResult(
                    passed = false, testedAtMillis = now,
                    detail = "HTTP 401",
                ),
                nowMillis = now,
            ).decision,
        )
        assertEquals(
            SwitchDecision.TEST_FIRST,
            ModelRoles.decideSwitch(
                current, next, ModelRole.MAIN,
                ModelTestResult(
                    passed = true,
                    testedAtMillis = now - ModelRoles.MAX_TEST_AGE_MILLIS - 1,
                ),
                nowMillis = now,
            ).decision,
        )
        val paid = candidate("paid", zeroSpend = false)
        assertEquals(
            SwitchDecision.REJECT_CANDIDATE,
            ModelRoles.decideSwitch(
                current, paid, ModelRole.MAIN,
                ModelTestResult(passed = true, testedAtMillis = now),
                nowMillis = now,
            ).decision,
        )
        assertEquals(
            SwitchDecision.REJECT_CANDIDATE,
            ModelRoles.decideSwitch(
                current, null, ModelRole.MAIN, test = null, nowMillis = now,
            ).decision,
        )
    }

    @Test
    fun `switch to the current model keeps it without a test`() {
        val current = candidate("same")
        val verdict = ModelRoles.decideSwitch(
            current, candidate("same"), ModelRole.VISION,
            test = null, nowMillis = 0,
        )
        assertEquals(SwitchDecision.KEEP_CURRENT, verdict.decision)
    }
}
