package app.letsdive.core.agent

import app.letsdive.core.automation.ScreenCapability
import app.letsdive.core.automation.ScreenSnapshot
import app.letsdive.core.provider.Redactor

/**
 * End-to-end agent loop (owner directive): observe -> model -> validate ->
 * visualise -> execute -> re-observe/verify -> next step. Pure
 * orchestration over injected ports; JVM-tested with fakes.
 *
 * Bounds that always hold: configurable step limit, loop detection
 * (same action signature repeated), stall handling (screen unchanged
 * after actions), pause/resume/stop honoured between and within steps,
 * invalid model output gets exactly one repair attempt then a safe stop,
 * external effects wait for the review card. Never guess-taps.
 */

enum class AgentState {
    IDLE, OBSERVING, THINKING, ACTING, WAITING_REVIEW, PAUSED,
    DONE, FAILED, STOPPED, STEP_LIMIT, LOOP_DETECTED, STALLED,
}

data class AgentStepRecord(
    val step: Int,
    val caption: String,
    val actionSignature: String,
    val outcome: String,
    val atMillis: Long,
)

data class AgentRunResult(
    val finalState: AgentState,
    val summary: String,
    val steps: List<AgentStepRecord>,
)

/** Model port: returns raw model text for system+user prompts. */
fun interface AgentModel {
    suspend fun complete(systemPrompt: String, userPrompt: String): ModelReply
}

sealed interface ModelReply {
    data class Text(val text: String) : ModelReply
    /** e.g. no API key, quota paused, network failure — honest stop. */
    data class Unavailable(val explanation: String) : ModelReply
}

/** Device port: observation + execution + visualisation hooks. */
interface AgentDevice {
    fun observe(): ScreenSnapshot?
    /** Cursor travel + highlight + caption before the action lands. */
    suspend fun visualise(action: AgentAction, snapshot: ScreenSnapshot)
    /** Execute one validated action; returns outcome text for history. */
    suspend fun execute(action: AgentAction, snapshot: ScreenSnapshot): ExecuteOutcome
    fun caption(text: String?)
}

data class ExecuteOutcome(val success: Boolean, val detail: String)

/** Review-card port: Approve / Edit (returns edited text) / Stop. */
fun interface ReviewGate {
    suspend fun review(action: AgentAction, summary: String): ReviewDecision
}

sealed interface ReviewDecision {
    data object Approved : ReviewDecision
    data class Edited(val newText: String) : ReviewDecision
    data object Stopped : ReviewDecision
}

/** Owner controls shared with pill/notification. */
class AgentControls {
    @Volatile var pauseRequested: Boolean = false
    @Volatile var stopRequested: Boolean = false
    fun reset() {
        pauseRequested = false
        stopRequested = false
    }
}

class AgentLoop(
    private val model: AgentModel,
    private val device: AgentDevice,
    private val reviewGate: ReviewGate,
    private val controls: AgentControls = AgentControls(),
    private val stepLimit: Int = DEFAULT_STEP_LIMIT,
    private val clock: () -> Long = System::currentTimeMillis,
    private val sleeper: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
    private val onState: (AgentState, String) -> Unit = { _, _ -> },
    private val journal: suspend (AgentStepRecord) -> Unit = {},
    /** Phase 6: bounded, redacted memory context injected into prompts. */
    private val memoryContext: String = "",
    /** Phase 8: matched workflow guide (usable skills only). */
    private val skillContext: String = "",
) {
    suspend fun run(
        task: String,
        initialHistory: List<String> = emptyList(),
    ): AgentRunResult {
        val steps = mutableListOf<AgentStepRecord>()
        val history = initialHistory.takeLast(16).toMutableList()
        var lastSignature: String? = null
        var repeatCount = 0
        var lastScreenFingerprint: String? = null
        var unchangedCount = 0
        var repairsUsed = 0

        suspend fun record(step: Int, action: AgentAction?, outcome: String) {
            val rec = AgentStepRecord(
                step = step,
                caption = Redactor.scrub(action?.caption ?: outcome).take(160),
                actionSignature = action?.signature ?: "-",
                outcome = Redactor.scrub(outcome).take(240),
                atMillis = clock(),
            )
            steps += rec
            history += "Step $step: ${rec.caption} -> ${rec.outcome}"
            journal(rec)
        }
        fun finish(state: AgentState, summary: String): AgentRunResult {
            onState(state, summary)
            device.caption(summary)
            return AgentRunResult(state, summary, steps.toList())
        }

        if (task.isBlank()) return finish(AgentState.FAILED, "Empty task — nothing to do.")
        onState(AgentState.OBSERVING, "Connecting…")
        device.caption("Connecting…")

        for (step in 1..stepLimit) {
            // Pause/stop honoured at every step boundary.
            while (controls.pauseRequested && !controls.stopRequested) {
                onState(AgentState.PAUSED, "Paused")
                device.caption("Paused — tap resume when ready")
                sleeper(400)
            }
            if (controls.stopRequested) {
                return finish(AgentState.STOPPED, "Stopped by you at step $step.")
            }

            onState(AgentState.OBSERVING, "Looking at the screen…")
            val snapshot = device.observe()
                ?: return finish(
                    AgentState.FAILED,
                    "Accessibility is not connected. Enable LETSDIVE in Android " +
                        "Accessibility settings, then try again.",
                )
            if (snapshot.capability == ScreenCapability.UNSUPPORTED) {
                return finish(
                    AgentState.FAILED,
                    "This screen can't be read semantically (protected or " +
                        "inaccessible), so I stopped instead of guessing.",
                )
            }

            onState(AgentState.THINKING, "Thinking…")
            var action: AgentAction? = null
            var repairNote: String? = null
            while (action == null) {
                val userPrompt = AgentProtocol.buildUserPrompt(
                    task, snapshot, history, step, stepLimit,
                ) + if (skillContext.isBlank()) "" else "\n\n" + skillContext +
                    if (memoryContext.isBlank()) "" else "\n\n" + memoryContext + (repairNote?.let {
                    "\n\nYour previous reply was invalid: $it. " +
                        "Reply with exactly one valid JSON action object."
                } ?: "")
                when (val reply = model.complete(AgentProtocol.SYSTEM_PROMPT, userPrompt)) {
                    is ModelReply.Unavailable -> return finish(
                        AgentState.FAILED, reply.explanation,
                    )
                    is ModelReply.Text -> when (val parsed = AgentProtocol.parseAction(reply.text)) {
                        is ActionParseResult.Parsed -> action = parsed.action
                        is ActionParseResult.Invalid -> {
                            if (repairsUsed >= 1) {
                                record(step, null, "invalid model action: ${parsed.problem}")
                                return finish(
                                    AgentState.FAILED,
                                    "The model returned an invalid action twice " +
                                        "(${parsed.problem}). Stopped safely — nothing was tapped.",
                                )
                            }
                            repairsUsed++
                            repairNote = parsed.problem
                            device.caption("Re-checking the plan…")
                        }
                    }
                }
                if (controls.stopRequested) {
                    return finish(AgentState.STOPPED, "Stopped by you at step $step.")
                }
            }
            val act = action

            // Loop detection: same action repeatedly = stuck, stop honestly.
            if (act.signature == lastSignature &&
                act.type != AgentActionType.WAIT && act.type != AgentActionType.SCROLL
            ) {
                repeatCount++
                if (repeatCount >= MAX_REPEATS) {
                    record(step, act, "loop detected")
                    return finish(
                        AgentState.LOOP_DETECTED,
                        "I kept trying the same action (${act.caption}) without " +
                            "progress, so I stopped. The screen may need a different approach.",
                    )
                }
            } else {
                repeatCount = 0
            }
            lastSignature = act.signature

            when (act.type) {
                AgentActionType.DONE -> {
                    record(step, act, "done")
                    return finish(AgentState.DONE, act.caption)
                }
                AgentActionType.FAIL -> {
                    record(step, act, "model reported blocked")
                    return finish(AgentState.FAILED, act.caption)
                }
                AgentActionType.WAIT -> {
                    device.caption(act.caption)
                    record(step, act, "waited")
                    sleeper(((act.waitSeconds ?: 2).coerceIn(1, 15)) * 1_000L)
                    continue
                }
                else -> Unit
            }

            // Target validation against the observed screen.
            val targetNode = act.elementIndex?.let { idx ->
                snapshot.nodes.firstOrNull { it.index == idx }
            }
            if (act.elementIndex != null && targetNode == null) {
                record(step, act, "element ${act.elementIndex} not on screen")
                history += "Element ${act.elementIndex} does not exist; choose a listed index."
                continue
            }
            if (targetNode?.password == true) {
                record(step, act, "refused password field")
                return finish(
                    AgentState.FAILED,
                    "That is a password field. LETSDIVE never reads or types " +
                        "credentials — please enter it yourself, then resume the task.",
                )
            }
            if (act.type == AgentActionType.SET_TEXT && targetNode?.editable != true) {
                record(step, act, "set_text target not editable")
                history += "Element ${act.elementIndex} is not editable; pick an editable field."
                continue
            }

            // Confirmation gate: external effects only.
            var effectiveAction = act
            if (ConfirmationPolicy.requiresReview(act, targetNode?.label)) {
                onState(AgentState.WAITING_REVIEW, "Review before sending")
                device.caption("Review before this goes out")
                when (val decision = reviewGate.review(
                    act, ConfirmationPolicy.reviewSummary(act, targetNode?.label),
                )) {
                    ReviewDecision.Approved -> Unit
                    is ReviewDecision.Edited ->
                        effectiveAction = act.copy(text = decision.newText)
                    ReviewDecision.Stopped -> {
                        record(step, act, "review declined by owner")
                        return finish(
                            AgentState.STOPPED,
                            "Stopped at your review — nothing was sent.",
                        )
                    }
                }
            }

            if (controls.stopRequested) {
                return finish(AgentState.STOPPED, "Stopped by you at step $step.")
            }

            onState(AgentState.ACTING, effectiveAction.caption)
            device.caption(effectiveAction.caption)
            device.visualise(effectiveAction, snapshot)
            val outcome = device.execute(effectiveAction, snapshot)
            record(step, effectiveAction, outcome.detail)
            if (!outcome.success) {
                history += "That action failed: ${outcome.detail}. Try another approach."
            }
            // Settle, then re-observe next iteration verifies the effect.
            sleeper(SETTLE_MILLIS)

            // Stall detection: screen fingerprint unchanged across actions.
            val after = device.observe()
            val fingerprint = after?.let { fingerprint(it) }
            if (fingerprint != null && fingerprint == lastScreenFingerprint &&
                effectiveAction.type != AgentActionType.SCROLL
            ) {
                unchangedCount++
                if (unchangedCount >= MAX_UNCHANGED) {
                    return finish(
                        AgentState.STALLED,
                        "The screen stopped changing despite my actions, so I " +
                            "paused instead of tapping blindly. Check the app and retry.",
                    )
                }
            } else {
                unchangedCount = 0
            }
            lastScreenFingerprint = fingerprint
        }
        return finish(
            AgentState.STEP_LIMIT,
            "Reached the $stepLimit-step limit. Work so far is journalled; " +
                "give me a follow-up to continue.",
        )
    }

    private fun fingerprint(snapshot: ScreenSnapshot): String =
        (snapshot.packageName ?: "") + "|" + snapshot.nodes
            .filter { it.visible }
            .joinToString(",") { "${it.index}:${it.label.take(24)}" }
            .hashCode().toString()

    companion object {
        const val DEFAULT_STEP_LIMIT = 30
        const val MAX_REPEATS = 3
        const val MAX_UNCHANGED = 4
        const val SETTLE_MILLIS = 700L
    }
}
