package app.letsdive.core.skills

/**
 * v2 skill trial lifecycle (clean-room mechanism, LETSDIVE safety
 * order kept).
 *
 * A learned/imported skill never becomes trusted by itself:
 *   draft/quarantined --owner approves trial--> TESTING
 *   TESTING --2 verified successes--> APPROVED (promoted)
 *   TESTING/APPROVED --3 failures--> DISABLED (demoted, owner told)
 *   DISABLED --owner restores--> TESTING (counters reset)
 * Trial skills are usable only for low-risk matching tasks; the
 * review gate and risk rules still apply to every step. Counters
 * live on [SkillDefinition] (successCount/failureCount), so no
 * schema change is needed for the lifecycle itself.
 */
object SkillTrial {
    const val PROMOTE_AFTER_SUCCESSES = 2
    const val DEMOTE_AFTER_FAILURES = 3

    /** Owner explicitly approves a trial. Nothing auto-approves. */
    fun approveTrial(skill: SkillDefinition): SkillDefinition? =
        when (skill.trust) {
            SkillTrust.DRAFT, SkillTrust.QUARANTINED, SkillTrust.STALE ->
                skill.copy(
                    trust = SkillTrust.TESTING,
                    enabled = true,
                    successCount = 0,
                    failureCount = 0,
                    lastError = "",
                )
            else -> null
        }

    /** Trial use is narrow: enabled, TESTING, low risk only. */
    fun usableInTrial(skill: SkillDefinition): Boolean =
        skill.enabled && skill.trust == SkillTrust.TESTING &&
            skill.risk == SkillRisk.LOW

    /** Usable at all: existing trust rule plus narrow trial use. */
    fun usable(skill: SkillDefinition): Boolean =
        skill.usable || usableInTrial(skill)

    data class Outcome(
        val skill: SkillDefinition,
        val transition: Transition,
        /** Plain words for the owner when trust changed. */
        val ownerMessage: String?,
    )

    enum class Transition { NONE, PROMOTED, DEMOTED }

    /**
     * Record one verified run outcome. Success must mean the
     * task's own verification passed — never "no error thrown".
     */
    fun recordOutcome(
        skill: SkillDefinition,
        verifiedSuccess: Boolean,
        nowMillis: Long,
        error: String = "",
    ): Outcome {
        if (skill.trust != SkillTrust.TESTING &&
            skill.trust != SkillTrust.APPROVED
        ) {
            return Outcome(skill, Transition.NONE, null)
        }
        return if (verifiedSuccess) {
            val successes = skill.successCount + 1
            val updated = skill.copy(
                successCount = successes,
                lastValidatedAtMillis = nowMillis,
                lastError = "",
            )
            if (skill.trust == SkillTrust.TESTING &&
                successes >= PROMOTE_AFTER_SUCCESSES
            ) {
                Outcome(
                    updated.copy(trust = SkillTrust.APPROVED),
                    Transition.PROMOTED,
                    "Skill \"${skill.name}\" passed its trial and is now regular.",
                )
            } else {
                Outcome(updated, Transition.NONE, null)
            }
        } else {
            val failures = skill.failureCount + 1
            val updated = skill.copy(
                failureCount = failures,
                lastError = error.take(200),
            )
            if (failures >= DEMOTE_AFTER_FAILURES) {
                Outcome(
                    updated.copy(trust = SkillTrust.DISABLED, enabled = false),
                    Transition.DEMOTED,
                    "Skill \"${skill.name}\" failed $failures times and was " +
                        "switched off. You can restore it in Skills.",
                )
            } else {
                Outcome(updated, Transition.NONE, null)
            }
        }
    }

    /** One-tap owner restore after demotion: back to trial. */
    fun restore(skill: SkillDefinition): SkillDefinition? =
        if (skill.trust == SkillTrust.DISABLED) {
            skill.copy(
                trust = SkillTrust.TESTING,
                enabled = true,
                successCount = 0,
                failureCount = 0,
                lastError = "",
            )
        } else {
            null
        }
}
