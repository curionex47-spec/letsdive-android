package app.letsdive.core.provider

/**
 * Role assignment over already-discovered usable models.
 *
 * [ModelDiscovery] answers "can this model chat at all, and how good
 * is it in general?". This file answers the next question: given the
 * usable list, which model should serve each job in the agent —
 * the main planner, screen vision, cheap/light sub-tasks, and voice
 * interaction — and in what order should the rest be tried when the
 * first choice fails?
 *
 * Pure Kotlin, deterministic, no I/O. Two honesty rules:
 *  - Zero-spend eligibility is an explicit input flag per candidate,
 *    never inferred from a model name. Unknown means ineligible:
 *    callers must positively mark a route free (the zero-spend
 *    firewall's verdict) before it can be picked while
 *    `requireZeroSpend` is on (the default).
 *  - A role with a hard requirement (vision needs image input,
 *    voice needs audio) returns no pick rather than a model that
 *    cannot do the job.
 */

/** The jobs a model can be assigned to in the agent. */
enum class ModelRole { MAIN, VISION, LIGHT, VOICE }

/**
 * One usable model plus the facts role selection needs that
 * discovery does not know: which provider route it sits behind and
 * whether that route is verified zero-spend.
 */
data class RoleCandidate(
    val usable: UsableModel,
    /** True only when the route is verified free; default is no. */
    val zeroSpendEligible: Boolean = false,
    val providerId: String = "",
) {
    val id: String get() = usable.id
    val model: FetchedModel get() = usable.model
}

/** Score of one candidate for one role, with the reasoning kept. */
data class RoleScore(
    val role: ModelRole,
    val candidate: RoleCandidate,
    /** Higher is better; only comparable within the same role. */
    val score: Int,
    /** False when a hard gate failed; [disqualifiers] says why. */
    val eligible: Boolean,
    val reasons: List<String> = emptyList(),
    val disqualifiers: List<String> = emptyList(),
)

/** The chosen model per role; a null role means no honest pick. */
data class RoleAssignment(
    val main: RoleCandidate?,
    val vision: RoleCandidate?,
    val light: RoleCandidate?,
    val voice: RoleCandidate?,
) {
    /** True when one model serves both planning and vision. */
    val sameModelVision: Boolean
        get() = main != null && vision != null &&
            main.id == vision.id && main.providerId == vision.providerId

    fun pick(role: ModelRole): RoleCandidate? = when (role) {
        ModelRole.MAIN -> main
        ModelRole.VISION -> vision
        ModelRole.LIGHT -> light
        ModelRole.VOICE -> voice
    }
}

/** Outcome of a live probe of a candidate model before switching. */
data class ModelTestResult(
    val passed: Boolean,
    val testedAtMillis: Long,
    val latencyMs: Long? = null,
    val detail: String = "",
)

enum class SwitchDecision {
    /** Keep the current model; nothing to do. */
    KEEP_CURRENT,

    /** Candidate may become active now (fresh passing test). */
    SWITCH,

    /** Do not activate yet: run (or re-run) the live test first. */
    TEST_FIRST,

    /** Candidate must not be activated; reason says why. */
    REJECT_CANDIDATE,
}

data class SwitchVerdict(
    val decision: SwitchDecision,
    val reason: String,
)

object ModelRoles {

    /** A passing test older than this no longer proves the route. */
    const val MAX_TEST_AGE_MILLIS: Long = 24L * 60L * 60L * 1000L

    /**
     * How close the main model's vision score may be to the best
     * vision score while still preferring one shared model over a
     * separate vision model (avoids a model switch mid-task).
     */
    const val SAME_MODEL_VISION_TOLERANCE: Int = 15

    /**
     * Wrap fetched models as candidates. Non-chat models are dropped
     * by [ModelDiscovery.classify]; [zeroSpendEligible] is asked per
     * fetched model and defaults to "not eligible" when omitted, so
     * a caller that has not verified pricing cannot accidentally
     * mark routes free.
     */
    fun candidatesFromFetched(
        models: List<FetchedModel>,
        providerId: String = "",
        zeroSpendEligible: (FetchedModel) -> Boolean = { false },
    ): List<RoleCandidate> =
        ModelDiscovery.classify(models).usable.map { usable ->
            RoleCandidate(
                usable = usable,
                zeroSpendEligible = zeroSpendEligible(usable.model),
                providerId = providerId,
            )
        }

    /** Score one candidate for one role. */
    fun score(
        role: ModelRole,
        candidate: RoleCandidate,
        requireZeroSpend: Boolean = true,
    ): RoleScore {
        val usable = candidate.usable
        val id = candidate.id.lowercase()
        val reasons = mutableListOf<String>()
        val disqualifiers = mutableListOf<String>()

        if (requireZeroSpend && !candidate.zeroSpendEligible) {
            disqualifiers += "not verified zero-spend"
        }
        if (usable.model.deprecated) {
            disqualifiers += "deprecated"
        }

        var score = 0
        when (role) {
            ModelRole.MAIN -> {
                // The planner lives on tool/JSON calls and long
                // context; vision is a bonus, tiny variants a risk.
                if (usable.tools) { score += 30; reasons += "tools" }
                if (usable.json) { score += 20; reasons += "JSON" }
                if (!usable.tools && !usable.json) {
                    disqualifiers += "no tools or JSON support"
                }
                if (usable.vision) { reasons += "sees images" }
                score += contextPoints(usable.model.contextTokens, cap = 20)
                if (usable.unverified) {
                    score -= 15; reasons += "unverified family"
                }
                if (isTiny(id)) { score -= 8; reasons += "tiny variant" }
                val ctx = usable.model.contextTokens
                if (ctx != null && ctx < MIN_MAIN_CONTEXT_TOKENS) {
                    disqualifiers += "context under ${MIN_MAIN_CONTEXT_TOKENS / 1000}k"
                }
            }
            ModelRole.VISION -> {
                if (!usable.vision) {
                    disqualifiers += "cannot see images"
                } else {
                    score += 50; reasons += "sees images"
                }
                if (usable.tools) { score += 15; reasons += "tools" }
                if (usable.json) { score += 10; reasons += "JSON" }
                score += contextPoints(usable.model.contextTokens, cap = 10)
                if (usable.unverified) {
                    score -= 15; reasons += "unverified family"
                }
                if (isTiny(id)) { score -= 4; reasons += "tiny variant" }
            }
            ModelRole.LIGHT -> {
                // Cheap/fast sub-tasks: small and flash-class models
                // first, but any chat model can serve as a fallback.
                if (isTiny(id)) { score += 40; reasons += "small/fast variant" }
                if (usable.json) { score += 15; reasons += "JSON" }
                if (usable.tools) { score += 10; reasons += "tools" }
                if (usable.unverified) {
                    score -= 10; reasons += "unverified family"
                }
                // Huge context usually means a heavy model; mild
                // penalty only, it must not outweigh capability.
                val ctx = usable.model.contextTokens ?: 0
                if (ctx >= 200_000) { score -= 6; reasons += "heavy context class" }
            }
            ModelRole.VOICE -> {
                val audioIn = hasAudio(candidate.model, input = true)
                val audioOut = hasAudio(candidate.model, input = false)
                if (!audioIn && !audioOut) {
                    disqualifiers += "no audio input or output"
                }
                if (audioIn) { score += 30; reasons += "hears audio" }
                if (audioOut) { score += 30; reasons += "speaks audio" }
                if (usable.tools) { score += 10; reasons += "tools" }
                if (usable.json) { score += 5; reasons += "JSON" }
                if (usable.unverified) {
                    score -= 10; reasons += "unverified family"
                }
            }
        }
        // Discovery's general quality signal breaks near-ties in
        // favour of the broadly better model, scaled down so role
        // fit stays dominant.
        score += usable.score / 10
        return RoleScore(
            role = role,
            candidate = candidate,
            score = score,
            eligible = disqualifiers.isEmpty(),
            reasons = reasons,
            disqualifiers = disqualifiers,
        )
    }

    /**
     * Eligible candidates for [role], best first. This is both the
     * pick order and the per-role fallback order: try the head,
     * then walk the tail on failure. Deterministic: score, then
     * model id, then provider id.
     */
    fun fallbackOrder(
        role: ModelRole,
        candidates: List<RoleCandidate>,
        requireZeroSpend: Boolean = true,
        excludeIds: Set<String> = emptySet(),
    ): List<RoleCandidate> = ranked(role, candidates, requireZeroSpend)
        .filter { it.candidate.id !in excludeIds }
        .map { it.candidate }

    /** Fallback order for every role at once. */
    fun fallbackOrders(
        candidates: List<RoleCandidate>,
        requireZeroSpend: Boolean = true,
    ): Map<ModelRole, List<RoleCandidate>> =
        ModelRole.entries.associateWith { role ->
            fallbackOrder(role, candidates, requireZeroSpend)
        }

    /** Best eligible candidate for [role], or null if none qualify. */
    fun pick(
        role: ModelRole,
        candidates: List<RoleCandidate>,
        requireZeroSpend: Boolean = true,
    ): RoleCandidate? =
        fallbackOrder(role, candidates, requireZeroSpend).firstOrNull()

    /**
     * Assign all four roles. When [preferSameModelVision] is on and
     * the main pick can see images with a vision score within
     * [SAME_MODEL_VISION_TOLERANCE] of the best vision model, the
     * main model doubles as the vision model — one route to test,
     * no mid-task switch. A clearly stronger separate vision model
     * still wins.
     */
    fun assign(
        candidates: List<RoleCandidate>,
        requireZeroSpend: Boolean = true,
        preferSameModelVision: Boolean = true,
    ): RoleAssignment {
        val main = pick(ModelRole.MAIN, candidates, requireZeroSpend)
        val visionRanked = ranked(ModelRole.VISION, candidates, requireZeroSpend)
        val bestVision = visionRanked.firstOrNull()
        val vision: RoleCandidate? = when {
            bestVision == null -> null
            main == null || !preferSameModelVision -> bestVision.candidate
            else -> {
                val mainVision = visionRanked.firstOrNull {
                    it.candidate.id == main.id &&
                        it.candidate.providerId == main.providerId
                }
                if (mainVision != null &&
                    bestVision.score - mainVision.score <=
                    SAME_MODEL_VISION_TOLERANCE
                ) {
                    main
                } else {
                    bestVision.candidate
                }
            }
        }
        return RoleAssignment(
            main = main,
            vision = vision,
            light = pick(ModelRole.LIGHT, candidates, requireZeroSpend),
            voice = pick(ModelRole.VOICE, candidates, requireZeroSpend),
        )
    }

    /**
     * Test-before-switch gate. A different model never becomes
     * active on metadata alone: it needs a fresh passing live test.
     * The current model staying put needs no test; a failed test
     * rejects the candidate outright; a stale pass must be re-run.
     */
    fun decideSwitch(
        current: RoleCandidate?,
        candidate: RoleCandidate?,
        role: ModelRole,
        test: ModelTestResult?,
        nowMillis: Long,
        requireZeroSpend: Boolean = true,
        maxTestAgeMillis: Long = MAX_TEST_AGE_MILLIS,
    ): SwitchVerdict {
        if (candidate == null) {
            return SwitchVerdict(
                SwitchDecision.REJECT_CANDIDATE,
                "No candidate model was supplied.",
            )
        }
        if (current != null &&
            current.id == candidate.id &&
            current.providerId == candidate.providerId
        ) {
            return SwitchVerdict(
                SwitchDecision.KEEP_CURRENT,
                "${candidate.id} is already the active model.",
            )
        }
        val scored = score(role, candidate, requireZeroSpend)
        if (!scored.eligible) {
            return SwitchVerdict(
                SwitchDecision.REJECT_CANDIDATE,
                "${candidate.id} cannot serve $role: " +
                    scored.disqualifiers.joinToString(", ") + ".",
            )
        }
        if (test == null) {
            return SwitchVerdict(
                SwitchDecision.TEST_FIRST,
                "Test ${candidate.id} live before switching to it.",
            )
        }
        if (!test.passed) {
            return SwitchVerdict(
                SwitchDecision.REJECT_CANDIDATE,
                "${candidate.id} failed its live test" +
                    if (test.detail.isBlank()) "." else ": ${test.detail}",
            )
        }
        val age = nowMillis - test.testedAtMillis
        if (age < 0 || age > maxTestAgeMillis) {
            return SwitchVerdict(
                SwitchDecision.TEST_FIRST,
                "The passing test for ${candidate.id} is stale; " +
                    "run it again before switching.",
            )
        }
        return SwitchVerdict(
            SwitchDecision.SWITCH,
            "${candidate.id} passed a fresh live test and may " +
                "become the $role model.",
        )
    }

    // ---- internals -------------------------------------------------

    private const val MIN_MAIN_CONTEXT_TOKENS: Int = 8_192

    private fun ranked(
        role: ModelRole,
        candidates: List<RoleCandidate>,
        requireZeroSpend: Boolean,
    ): List<RoleScore> = candidates
        .map { score(role, it, requireZeroSpend) }
        .filter { it.eligible }
        .sortedWith(
            compareByDescending<RoleScore> { it.score }
                .thenBy { it.candidate.id }
                .thenBy { it.candidate.providerId },
        )

    private fun contextPoints(contextTokens: Int?, cap: Int): Int =
        ((contextTokens ?: 0) / 16_000).coerceAtMost(cap)

    private fun isTiny(idLowercase: String): Boolean =
        TINY_PARTS.any { it in idLowercase }

    private val TINY_PARTS = listOf(
        "mini", "nano", "tiny", "lite", "flash", "small",
        "-1b", "-3b", "-7b", "-8b",
    )

    /** Audio capability from published metadata, then name hints. */
    private fun hasAudio(model: FetchedModel, input: Boolean): Boolean {
        val modalities = if (input) {
            model.inputModalities
        } else {
            model.outputModalities
        }
        if ("audio" in modalities) return true
        val words = model.capabilityWords
        if (words.any { "audio" in it || "voice" in it || "speech" in it }) {
            // A bare capability word does not say which direction;
            // credit input (hearing) only, never invent speech-out.
            return input
        }
        val id = model.id.lowercase()
        return if (input) {
            AUDIO_IN_NAME_PARTS.any { it in id }
        } else {
            AUDIO_OUT_NAME_PARTS.any { it in id }
        }
    }

    private val AUDIO_IN_NAME_PARTS = listOf(
        "audio", "omni", "voice", "-asr", "listen",
    )
    private val AUDIO_OUT_NAME_PARTS = listOf(
        "audio-out", "omni", "voice-out", "-tts-out",
    )
}
