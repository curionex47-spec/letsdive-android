package app.letsdive.core.agent

import app.letsdive.core.automation.ExecutionLease
import app.letsdive.core.automation.LiveCheck
import app.letsdive.core.automation.LiveReidentifier
import app.letsdive.core.automation.ResolveResult
import app.letsdive.core.automation.ScreenSnapshot
import app.letsdive.core.automation.SeenTarget
import app.letsdive.core.automation.TakeoverGate
import app.letsdive.core.automation.TargetResolver

/**
 * v2 batch actions with label targets (clean-room mechanism).
 *
 * A predictable sequence (open search -> type -> submit) can run in
 * one model turn, but no step trusts the previous screen: every
 * step re-grounds its label on a fresh snapshot, re-identifies the
 * element live, and checks the execution lease/epoch. The first
 * stale/ambiguous/covered step stops the batch — later steps are
 * reported NOT RUN, never fired blind. Refusal codes are stable
 * strings the model can explain and the owner can read.
 */
enum class BatchVerb { TAP, LONG_PRESS, TYPE, SUBMIT, BACK, WAIT_FOR }

data class BatchStep(
    val verb: BatchVerb,
    /** Label to re-ground live; null for BACK. */
    val label: String? = null,
    /** Text for TYPE. Never logged by this layer. */
    val text: String? = null,
    /** How long WAIT_FOR / label appearance may take. */
    val waitMillis: Long = DEFAULT_WAIT_MILLIS,
) {
    companion object { const val DEFAULT_WAIT_MILLIS = 3_000L }
}

enum class BatchRefusal {
    STALE_SCREEN, TARGET_GONE, AMBIGUOUS, COVERED,
    USER_TAKEOVER, LEASE_LOST, UNSUPPORTED, STEP_FAILED,
}

sealed interface BatchStepResult {
    val step: BatchStep
    data class Done(
        override val step: BatchStep,
        val detail: String,
    ) : BatchStepResult
    data class Refused(
        override val step: BatchStep,
        val code: BatchRefusal,
        val detail: String,
    ) : BatchStepResult
    data class NotRun(
        override val step: BatchStep,
        val because: String,
    ) : BatchStepResult
}

data class BatchOutcome(
    val results: List<BatchStepResult>,
    val stoppedEarly: Boolean,
) {
    val allDone: Boolean get() = results.all { it is BatchStepResult.Done }
    fun summary(): String = results.joinToString("\n") { r ->
        when (r) {
            is BatchStepResult.Done -> "ok: ${r.step.verb} ${r.detail}"
            is BatchStepResult.Refused ->
                "refused(${r.code.name.lowercase()}): ${r.step.verb} ${r.detail}"
            is BatchStepResult.NotRun -> "not run: ${r.step.verb} (${r.because})"
        }
    }
}

/** Ports the Android layer implements; tests use fakes. */
interface BatchPorts {
    /** Fresh snapshot, or null when the screen cannot be read. */
    fun observe(): ScreenSnapshot?
    /** Perform one already-grounded step. Return null on success,
     *  or a plain failure detail. Must not re-decide the target. */
    fun perform(step: BatchStep, seen: SeenTarget?, tapPoint: Pair<Int, Int>?): String?
    fun sleep(millis: Long)
    fun nowMillis(): Long
}

class BatchRunner(
    private val ports: BatchPorts,
    private val gate: TakeoverGate,
    private val lease: ExecutionLease,
    private val pollMillis: Long = 150,
) {
    fun run(steps: List<BatchStep>): BatchOutcome {
        val results = mutableListOf<BatchStepResult>()
        var stopReason: String? = null
        for (step in steps) {
            if (stopReason != null) {
                results += BatchStepResult.NotRun(step, stopReason)
                continue
            }
            val result = runStep(step)
            results += result
            if (result is BatchStepResult.Refused) {
                stopReason = "batch stopped: ${result.code.name.lowercase()}"
            }
        }
        return BatchOutcome(results, stoppedEarly = stopReason != null)
    }

    private fun runStep(step: BatchStep): BatchStepResult {
        if (!gate.mayDispatch(lease)) {
            return BatchStepResult.Refused(
                step, BatchRefusal.USER_TAKEOVER,
                "Stop/takeover invalidated this batch; nothing more was tapped.",
            )
        }
        if (step.verb == BatchVerb.BACK) {
            val failure = ports.perform(step, null, null)
            return if (failure == null) {
                BatchStepResult.Done(step, "back")
            } else {
                BatchStepResult.Refused(step, BatchRefusal.STEP_FAILED, failure)
            }
        }
        val label = step.label?.takeIf { it.isNotBlank() }
            ?: return BatchStepResult.Refused(
                step, BatchRefusal.UNSUPPORTED,
                "${step.verb} needs a label target.",
            )
        // Poll for the label to appear (cold-start tolerance), but
        // re-ground from scratch on every poll — never replay a tap.
        val deadline = ports.nowMillis() + step.waitMillis.coerceAtLeast(0)
        var lastRefusal: BatchStepResult.Refused? = null
        while (true) {
            if (!gate.mayDispatch(lease)) {
                return BatchStepResult.Refused(
                    step, BatchRefusal.USER_TAKEOVER,
                    "Stop/takeover during batch; step not tapped.",
                )
            }
            val snapshot = ports.observe()
                ?: return BatchStepResult.Refused(
                    step, BatchRefusal.STALE_SCREEN,
                    "Screen could not be read; refusing to act blind.",
                )
            when (val resolved = TargetResolver.resolve(snapshot, label)) {
                is ResolveResult.Found -> {
                    val seen = SeenTarget.of(snapshot, resolved.target.tapNode)
                    // Live re-identification on a second fresh read:
                    // the element must still be itself before touch.
                    val live = ports.observe()
                        ?: return BatchStepResult.Refused(
                            step, BatchRefusal.STALE_SCREEN,
                            "Screen went unreadable before the tap.",
                        )
                    when (val check = LiveReidentifier.check(seen, live)) {
                        is LiveCheck.Live -> {
                            if (!gate.mayDispatch(lease)) {
                                return BatchStepResult.Refused(
                                    step, BatchRefusal.USER_TAKEOVER,
                                    "Stop landed before dispatch; tap withheld.",
                                )
                            }
                            val failure = ports.perform(
                                step, seen, resolved.target.tapPoint,
                            )
                            return if (failure == null) {
                                BatchStepResult.Done(
                                    step,
                                    "\"${label.take(40)}\"" +
                                        if (check.moved) " (moved, re-found)" else "",
                                )
                            } else {
                                BatchStepResult.Refused(
                                    step, BatchRefusal.STEP_FAILED, failure,
                                )
                            }
                        }
                        is LiveCheck.Stale -> return BatchStepResult.Refused(
                            step, BatchRefusal.STALE_SCREEN, check.reason,
                        )
                        is LiveCheck.Ambiguous -> return BatchStepResult.Refused(
                            step, BatchRefusal.AMBIGUOUS,
                            "\"${label.take(40)}\" matches ${check.matches.size} " +
                                "controls live; refusing to guess.",
                        )
                    }
                }
                is ResolveResult.Ambiguous -> return BatchStepResult.Refused(
                    step, BatchRefusal.AMBIGUOUS,
                    "\"${label.take(40)}\" is ambiguous " +
                        "(${resolved.candidates.size} close matches).",
                )
                is ResolveResult.Covered -> return BatchStepResult.Refused(
                    step, BatchRefusal.COVERED,
                    "\"${label.take(40)}\" is covered by ${resolved.byWhat}.",
                )
                is ResolveResult.NotFound -> {
                    lastRefusal = BatchStepResult.Refused(
                        step, BatchRefusal.TARGET_GONE,
                        "\"${label.take(40)}\" did not appear.",
                    )
                    if (step.verb != BatchVerb.WAIT_FOR &&
                        ports.nowMillis() >= deadline
                    ) {
                        return lastRefusal
                    }
                    if (ports.nowMillis() >= deadline) return lastRefusal
                    ports.sleep(pollMillis)
                }
            }
        }
    }
}
