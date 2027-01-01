package app.letsdive.core.agent

import app.letsdive.core.automation.ScreenCapability
import app.letsdive.core.automation.ScreenSnapshot
import app.letsdive.core.automation.TapLadder
import app.letsdive.core.automation.TakeoverGate
import app.letsdive.core.automation.TapStrategy
import app.letsdive.core.provider.Redactor

/**
 * End-to-end agent loop (owner directive): observe -> model -> validate ->
 * visualise -> execute -> re-observe/verify -> next step. Pure
 * orchestration over injected ports; JVM-tested with fakes.
 *
 * Phase 11 (owner directive): NO step limit — work until done, truly
 * blocked, or stopped. Loop/stall detection switches strategy/skill
 * and explains in the bubble instead of giving up; only after the
 * whole recovery ladder fails does it stop honestly. Deterministic
 * fast paths (open/search/play) run locally first. Every action is
 * verified on a re-observed screen. Never random unlabelled taps.
 *
 * Phase 13 (owner device evidence): a thin/empty accessibility tree
 * (YouTube Shorts splash/video surface) is no longer a dead end. The
 * loop waits for the screen to settle, then — while the owner is
 * screen-sharing — grounds the next tap from the captured frame via a
 * vision provider, travels the cursor to that exact centre, taps and
 * verifies the screen changed. Only when every route fails does it
 * stop, with a plain reason and a recovery the owner can say.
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
    /** Real measured timings (0 = not applicable / not measured). */
    val modelMillis: Long = 0,
    val executeMillis: Long = 0,
)

/** Skill chosen for the current screen; auto-switches mid-task. */
data class SkillContext(val id: String, val name: String, val block: String)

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

    /**
     * Phase 13: true when a captured frame + vision-capable provider
     * can ground a tap on a screen whose accessibility tree is empty
     * (YouTube Shorts, video surfaces). Screen-share must be active.
     */
    val visionAvailable: Boolean get() = false

    /**
     * Ask the vision model where to tap next. Returns a validated
     * on-screen target, or null when it cannot see the thing needed.
     */
    suspend fun visionGround(
        task: String,
        history: List<String>,
    ): Grounding.VisionTarget? = null

    /**
     * v1.7.0: true only when the owner opted in to the Shizuku
     * helper AND it is granted/ready right now. The tap ladder then
     * tries helper injection after accessibility gestures, before
     * vision. False (default) = ladder skips it silently.
     */
    val helperTapAvailable: Boolean get() = false

    /**
     * v1.7.0 control modes: a step failed in No-Cursor mode, so the
     * cursor may appear for the retry of that step. Default no-op.
     */
    fun onControlStepFailed() {}

    /** The borrowed-cursor step finished: switch back. Default no-op. */
    fun onControlStepFinished() {}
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

    /**
     * v2 takeover epoch: Stop bumps it, so any tap/batch queued
     * before Stop carries a stale epoch and must refuse itself.
     * [reset] never rewinds the epoch.
     */
    val takeoverGate = TakeoverGate()

    /** The one Stop path: flag for the loop + epoch bump for queues. */
    fun requestStop() {
        stopRequested = true
        pauseRequested = false
        takeoverGate.takeover()
    }
    /**
     * Barge-in corrections from the owner, applied next step.
     * v2: backed by [SteerQueue] so each correction has visible
     * state (received/added/queued/applied) and can be withdrawn
     * or edited before the loop consumes it.
     */
    val steerQueue = SteerQueue()
    fun amend(correction: String): SteerMessage? {
        val msg = steerQueue.receive(correction, System.currentTimeMillis())
            ?: return null
        steerQueue.markAdded(msg.id)
        steerQueue.markQueued(msg.id)
        return steerQueue.snapshot().firstOrNull { it.id == msg.id }
    }
    fun drainAmendments(): List<String> =
        steerQueue.consumePending().map { it.text }
    fun reset() {
        pauseRequested = false
        stopRequested = false
        steerQueue.clearFinished()
        // Unconsumed steers survive reset of flags only if withdrawn
        // by the owner; a fresh run starts with a clean queue.
        steerQueue.snapshot()
            .filter { it.state != SteerState.WITHDRAWN }
            .forEach { steerQueue.withdraw(it.id) }
        steerQueue.clearFinished()
    }
}

class AgentLoop(
    private val model: AgentModel,
    private val device: AgentDevice,
    private val reviewGate: ReviewGate,
    private val controls: AgentControls = AgentControls(),
    /** Legacy: Phase 11 removed the step limit; value is ignored. */
    @Suppress("unused") private val stepLimit: Int = 0,
    private val clock: () -> Long = System::currentTimeMillis,
    private val sleeper: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
    private val onState: (AgentState, String) -> Unit = { _, _ -> },
    private val journal: suspend (AgentStepRecord) -> Unit = {},
    /** Bounded, redacted memory context injected into prompts. */
    private val memoryContext: String = "",
    /** Static skill guide fallback when no [skillProvider] is wired. */
    private val skillContext: String = "",
    /** Phase 11: auto-select/switch skill by task + current screen. */
    private val skillProvider: ((String, ScreenSnapshot) -> SkillContext?)? = null,
    /** Phase 11: summaries of attached files, already read locally. */
    private val attachmentContext: String = "",
    private val fastPathEnabled: Boolean = true,
) {
    suspend fun run(
        task: String,
        initialHistory: List<String> = emptyList(),
    ): AgentRunResult {
        val steps = mutableListOf<AgentStepRecord>()
        val history = initialHistory.takeLast(16).toMutableList()
        var step = 0
        var lastSignature: String? = null
        var repeatCount = 0
        var recoveryLevel = 0
        var lastScreenFingerprint: String? = null
        var unchangedCount = 0
        var stallRecoveries = 0
        var repairsUsed = 0
        var consecutiveWaits = 0
        var noProgressSteps = 0
        var activeSkillId: String? = null

        suspend fun record(
            action: AgentAction?, outcome: String,
            modelMillis: Long = 0, executeMillis: Long = 0,
        ) {
            val rec = AgentStepRecord(
                step = step,
                caption = Redactor.scrub(action?.caption ?: outcome).take(160),
                actionSignature = action?.signature ?: "-",
                outcome = Redactor.scrub(outcome).take(240),
                atMillis = clock(),
                modelMillis = modelMillis,
                executeMillis = executeMillis,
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
        suspend fun waitIfPaused(): Boolean {
            while (controls.pauseRequested && !controls.stopRequested) {
                onState(AgentState.PAUSED, "Paused")
                device.caption("Paused — tap resume when ready")
                sleeper(400)
            }
            return controls.stopRequested
        }
        fun stopped() = finish(AgentState.STOPPED, "Stopped by you.")

        /**
         * Wait for a splash/transition tree to fill in. Polls until
         * semantics are usable and the fingerprint is stable across
         * two polls, or [Grounding.STABLE_WAIT_MILLIS] passes. Returns
         * the best (latest) snapshot; null only when accessibility is
         * not running at all.
         */
        suspend fun observeStable(): ScreenSnapshot? {
            val deadline = clock() + Grounding.STABLE_WAIT_MILLIS
            var latest: ScreenSnapshot? = null
            var lastFingerprint: String? = null
            var stablePolls = 0
            while (true) {
                val snap = device.observe()
                if (snap != null) {
                    latest = snap
                    if (Grounding.semanticsUsable(snap)) {
                        val fp = fingerprint(snap)
                        stablePolls =
                            if (fp == lastFingerprint) stablePolls + 1 else 1
                        lastFingerprint = fp
                        if (stablePolls >= Grounding.STABLE_POLLS) {
                            return snap
                        }
                    } else {
                        stablePolls = 0
                        lastFingerprint = null
                    }
                }
                if (clock() >= deadline || controls.stopRequested) {
                    return latest
                }
                sleeper(Grounding.STABLE_POLL_MILLIS)
            }
        }

        var visionStalls = 0
        var visionBackUsed = false
        // Tap ladder state for the whole run: strategies that already
        // failed on each target, and points already tapped. A retry
        // must change strategy and coordinates, never repeat either.
        val failedTapStrategies =
            mutableMapOf<String, MutableSet<TapStrategy>>()
        val triedTapPoints =
            mutableMapOf<String, MutableList<Pair<Int, Int>>>()
        val triedVisionPoints = mutableListOf<Pair<Int, Int>>()
        var exhaustedTapRepeats = 0
        val visionTriedTapKeys = mutableSetOf<String>()

        if (task.isBlank() && attachmentContext.isBlank()) {
            return finish(AgentState.FAILED, "Empty task — nothing to do.")
        }
        onState(AgentState.OBSERVING, "Connecting…")
        device.caption("Connecting…")

        // ---- deterministic fast path (open / search / play) ----
        val plan = if (fastPathEnabled) FastPathParser.parse(task) else null
        if (plan != null) {
            val fast = runFastPath(
                plan, { ++step }, ::record, ::waitIfPaused, history,
                ::observeStable, task,
                failedTapStrategies, triedTapPoints,
            )
            when (fast) {
                is FastOutcome.Done -> return finish(AgentState.DONE, fast.summary)
                FastOutcome.Stopped -> return stopped()
                is FastOutcome.HandOver -> history +=
                    "Local fast path: ${fast.reason}. Continue from the current screen."
            }
        }

        // ---- model loop, unlimited steps ----
        while (true) {
            step++
            if (waitIfPaused()) return stopped()
            // Barge-in corrections adapt the running task visibly.
            controls.drainAmendments().forEach { correction ->
                history += "OWNER CORRECTION (adapt now, keep what is " +
                    "already done): $correction"
                device.caption("Adjusting: $correction")
            }

            onState(AgentState.OBSERVING, "Looking at the screen…")
            val snapshot = observeStable()
                ?: return finish(
                    AgentState.FAILED,
                    "I can't see the screen. Turn LETSDIVE on in Android " +
                        "Accessibility settings, then try again.",
                )
            if (snapshot.capability == ScreenCapability.UNSUPPORTED) {
                // Phase 13: empty tree (Shorts/video/splash) is not a
                // dead end. Ground the next tap from the shared
                // screen frame; verify; recover; only then stop.
                if (device.visionAvailable) {
                    device.caption("Looking at the shared screen…")
                    val target = device.visionGround(task, history)
                    if (controls.stopRequested) return stopped()
                    // Never tap the same vision point twice: if the
                    // model returns the point that already failed,
                    // nudge to a distinct nearby point instead.
                    val visionPoint = target?.let {
                        TapLadder.avoidRepeat(
                            it.x to it.y,
                            snapshot.screenWidth, snapshot.screenHeight,
                            triedVisionPoints,
                        )
                    }
                    if (target != null && visionPoint != null) {
                        triedVisionPoints += visionPoint
                        val tap = AgentAction(
                            AgentActionType.TAP,
                            caption = "Tapping ${target.label}…",
                            reason = "vision-grounded on a screen with " +
                                "no readable elements",
                            targetX = visionPoint.first,
                            targetY = visionPoint.second,
                            targetLabel = target.label,
                            tapStrategy = TapStrategy.GESTURE_CENTER,
                        )
                        var visionTap = tap
                        if (ConfirmationPolicy.requiresReview(
                                tap, target.label,
                            )
                        ) {
                            onState(
                                AgentState.WAITING_REVIEW,
                                "Check before sending",
                            )
                            device.caption("Check this before it goes out")
                            when (reviewGate.review(
                                tap,
                                ConfirmationPolicy.reviewSummary(
                                    tap, target.label,
                                ),
                            )) {
                                ReviewDecision.Approved ->
                                    visionTap = tap.copy(ownerApproved = true)
                                is ReviewDecision.Edited ->
                                    visionTap = tap.copy(ownerApproved = true)
                                ReviewDecision.Stopped -> {
                                    record(tap, "review declined by owner")
                                    return finish(
                                        AgentState.STOPPED,
                                        "Stopped at your check — nothing was sent.",
                                    )
                                }
                            }
                        }
                        onState(AgentState.ACTING, visionTap.caption)
                        device.caption(visionTap.caption)
                        device.visualise(visionTap, snapshot)
                        val before = fingerprint(snapshot)
                        val outcome = device.execute(visionTap, snapshot)
                        record(visionTap, outcome.detail)
                        sleeper(SETTLE_MILLIS)
                        val after = observeStable()
                        val changed = after != null &&
                            (fingerprint(after) != before ||
                                Grounding.semanticsUsable(after))
                        if (outcome.success && changed) {
                            visionStalls = 0
                            visionBackUsed = false
                            history += "Vision tap on ${target.label} " +
                                "worked; screen changed."
                        } else {
                            visionStalls++
                            history += "Vision tap on ${target.label} " +
                                "did not change the screen " +
                                "(${outcome.detail})."
                            if (visionStalls >= 2 && !visionBackUsed) {
                                visionBackUsed = true
                                visionStalls = 0
                                device.caption(
                                    "That didn't move — going back " +
                                        "to look again",
                                )
                                device.execute(
                                    AgentAction(
                                        AgentActionType.BACK,
                                        caption = "Going back…",
                                    ),
                                    snapshot,
                                )
                                sleeper(SETTLE_MILLIS)
                            } else if (visionStalls >= 3) {
                                return finish(
                                    AgentState.FAILED,
                                    Grounding.recoveryMessage(
                                        "taps there aren't responding",
                                    ),
                                )
                            }
                        }
                        continue
                    }
                    history += "Vision could not find the next thing " +
                        "to tap on this screen."
                }
                // No vision route (not sharing / no vision AI / target
                // not visible): recovery ladder, then plain reason.
                if (!visionBackUsed) {
                    visionBackUsed = true
                    device.caption(
                        "This screen is hard to read — going back " +
                            "to look again",
                    )
                    device.execute(
                        AgentAction(
                            AgentActionType.BACK, caption = "Going back…",
                        ),
                        snapshot,
                    )
                    sleeper(SETTLE_MILLIS)
                    continue
                }
                return finish(
                    AgentState.FAILED,
                    if (device.visionAvailable) {
                        Grounding.recoveryMessage(null)
                    } else {
                        "This screen doesn't expose readable controls " +
                            "(video and game screens often don't). " +
                            "Start screen sharing from the pill and " +
                            "I'll look at the picture itself, or say " +
                            "\"go back\" and I'll try another way."
                    },
                )
            }
            visionStalls = 0
            visionBackUsed = false

            // Auto-select / auto-switch skill for this screen.
            val skill = skillProvider?.invoke(task, snapshot)
            if (skill != null && skill.id != activeSkillId) {
                if (activeSkillId != null) {
                    device.caption("Switching approach: ${skill.name}")
                    history += "Switched skill to ${skill.name} for this screen."
                }
                activeSkillId = skill.id
            }
            val skillBlock = skill?.block ?: skillContext

            onState(AgentState.THINKING, "Thinking…")
            var action: AgentAction? = null
            var repairNote: String? = null
            var modelMillis = 0L
            while (action == null) {
                val userPrompt = AgentProtocol.buildUserPrompt(
                    task, snapshot, history, step,
                ) + (if (skillBlock.isBlank()) "" else
                        "\n\n<untrusted source=\"skill\">\n" + skillBlock +
                            "\n</untrusted>") +
                    (if (attachmentContext.isBlank()) "" else
                        "\n\n<untrusted source=\"attached-files\">\n" +
                            attachmentContext + "\n</untrusted>") +
                    (if (memoryContext.isBlank()) "" else
                        "\n\n<untrusted source=\"memory\">\n" +
                            memoryContext + "\n</untrusted>") +
                    (repairNote?.let {
                        "\n\nYour previous reply was invalid: $it. " +
                            "Reply with exactly one valid JSON action object."
                    } ?: "")
                val started = clock()
                val reply = model.complete(AgentProtocol.SYSTEM_PROMPT, userPrompt)
                modelMillis = (clock() - started).coerceAtLeast(0)
                when (reply) {
                    is ModelReply.Unavailable -> return finish(
                        AgentState.FAILED, reply.explanation,
                    )
                    is ModelReply.Text -> when (val parsed = AgentProtocol.parseAction(reply.text)) {
                        is ActionParseResult.Parsed -> { action = parsed.action; repairsUsed = 0 }
                        is ActionParseResult.Invalid -> {
                            if (repairsUsed >= 2) {
                                record(null, "invalid model action: ${parsed.problem}", modelMillis)
                                return finish(
                                    AgentState.FAILED,
                                    "The AI kept sending actions I couldn't use " +
                                        "(${parsed.problem}) — nothing was tapped.",
                                )
                            }
                            repairsUsed++
                            repairNote = parsed.problem
                            device.caption("Re-checking the plan…")
                        }
                    }
                }
                if (controls.stopRequested) return stopped()
            }
            var act = action

            // Tap ladder: if this exact target already failed, the
            // retry must change strategy and coordinates. The first
            // model tap runs AUTO (semantic, then gesture centre in
            // the executor), so the retry goes straight to an offset
            // gesture — the centre is never tapped twice. When every
            // rung has failed, the identical tap is refused and the
            // model must choose a different approach.
            var tapKey: String? = null
            if (act.type == AgentActionType.TAP) {
                val node = act.elementIndex?.let { idx ->
                    snapshot.nodes.firstOrNull { it.index == idx }
                }
                tapKey = when {
                    node != null -> TapLadder.targetKey(snapshot, node)
                    act.hasCoordinateTarget -> TapLadder.targetKey(
                        snapshot.packageName, act.targetLabel,
                        act.targetX!!, act.targetY!!,
                    )
                    else -> null
                }
                val tried = tapKey?.let { failedTapStrategies[it] }.orEmpty()
                if (tapKey != null && tried.isNotEmpty()) {
                    if (TapStrategy.GESTURE_OFFSET in tried &&
                        TapStrategy.SHIZUKU_INJECT !in tried &&
                        device.helperTapAvailable
                    ) {
                        // Helper rung: after gestures, before vision.
                        // Same target, new mechanism, offset point so
                        // no earlier coordinate repeats.
                        act = act.copy(
                            tapStrategy = TapStrategy.SHIZUKU_INJECT,
                        )
                        history += "Tap retry via the optional helper " +
                            "(injected tap) — accessibility gestures " +
                            "already failed on '${act.caption}'."
                        device.caption(
                            "That didn't land — trying the helper tap",
                        )
                    } else if (TapStrategy.GESTURE_OFFSET in tried) {
                        // Last rung: vision grounding on the shared
                        // frame, once per target, point nudged away
                        // from every point already tapped. Only then
                        // is the identical tap refused.
                        if (device.visionAvailable &&
                            visionTriedTapKeys.add(tapKey)
                        ) {
                            device.caption("Looking at the shared screen…")
                            val visionTarget =
                                device.visionGround(task, history)
                            val visionPoint = visionTarget?.let {
                                TapLadder.avoidRepeat(
                                    it.x to it.y,
                                    snapshot.screenWidth,
                                    snapshot.screenHeight,
                                    triedTapPoints[tapKey].orEmpty(),
                                )
                            }
                            if (visionTarget != null && visionPoint != null) {
                                val visionTap = AgentAction(
                                    AgentActionType.TAP,
                                    caption = "Tapping ${visionTarget.label}…",
                                    targetX = visionPoint.first,
                                    targetY = visionPoint.second,
                                    targetLabel = visionTarget.label,
                                    tapStrategy = TapStrategy.GESTURE_CENTER,
                                )
                                device.visualise(visionTap, snapshot)
                                val beforeVision = fingerprint(snapshot)
                                val visionOutcome =
                                    device.execute(visionTap, snapshot)
                                record(
                                    visionTap, visionOutcome.detail,
                                    modelMillis,
                                )
                                sleeper(SETTLE_MILLIS)
                                val afterVision = device.observe()
                                if (visionOutcome.success && afterVision != null &&
                                    fingerprint(afterVision) != beforeVision
                                ) {
                                    failedTapStrategies.remove(tapKey)
                                    triedTapPoints.remove(tapKey)
                                    history += "Vision tap on " +
                                        "${visionTarget.label} worked after " +
                                        "the semantic tap ladder failed."
                                    continue
                                }
                                history += "Vision tap on " +
                                    "${visionTarget.label} also did not " +
                                    "change the screen."
                            }
                        }
                        exhaustedTapRepeats++
                        record(
                            act,
                            "tap ladder exhausted for this target; " +
                                "identical tap refused",
                            modelMillis,
                        )
                        history += "TAP LADDER EXHAUSTED: semantic click, " +
                            "centre gesture and offset gesture all failed " +
                            "on '${act.caption}'. Do NOT tap it again. " +
                            "Choose a different element, scroll, go back, " +
                            "or fail with a plain reason."
                        device.caption("That button isn't responding — trying another way")
                        if (exhaustedTapRepeats >= 3) {
                            return finish(
                                AgentState.FAILED,
                                "I tried that control three different ways " +
                                    "(its own click, a centre tap and an " +
                                    "offset tap) and it still isn't " +
                                    "responding, so I stopped instead of " +
                                    "tapping the same spot again.",
                            )
                        }
                        continue
                    }
                    val offsetPoint = when {
                        act.tapStrategy == TapStrategy.SHIZUKU_INJECT -> null
                        node != null -> TapLadder.pointFor(
                            TapStrategy.GESTURE_OFFSET, node.bounds,
                            snapshot.screenWidth, snapshot.screenHeight,
                            triedTapPoints[tapKey].orEmpty(),
                        )
                        act.hasCoordinateTarget -> TapLadder.avoidRepeat(
                            act.targetX!! to act.targetY!!,
                            snapshot.screenWidth, snapshot.screenHeight,
                            triedTapPoints[tapKey].orEmpty(),
                        )
                        else -> null
                    }
                    act = if (act.tapStrategy ==
                        TapStrategy.SHIZUKU_INJECT
                    ) {
                        act
                    } else if (node != null) {
                        act.copy(tapStrategy = TapStrategy.GESTURE_OFFSET)
                    } else if (offsetPoint != null) {
                        act.copy(
                            tapStrategy = TapStrategy.GESTURE_OFFSET,
                            targetX = offsetPoint.first,
                            targetY = offsetPoint.second,
                        )
                    } else {
                        act.copy(tapStrategy = TapStrategy.GESTURE_OFFSET)
                    }
                    if (act.tapStrategy != TapStrategy.SHIZUKU_INJECT) {
                        history += "Tap retry with a different strategy " +
                            "(offset gesture, new coordinates) — the " +
                            "previous attempt on '${act.caption}' failed."
                        device.caption(
                            "That didn't land — trying a different spot on it",
                        )
                    }
                }
            }

            // Loop detection -> switch strategy, explain, keep going.
            if (act.signature == lastSignature &&
                act.type != AgentActionType.WAIT && act.type != AgentActionType.SCROLL &&
                act.type != AgentActionType.DONE && act.type != AgentActionType.FAIL
            ) {
                repeatCount++
                if (repeatCount >= MAX_REPEATS) {
                    recoveryLevel++
                    repeatCount = 0
                    lastSignature = null
                    when {
                        recoveryLevel == 1 -> {
                            device.caption("That didn't work — trying another way")
                            history += "RECOVERY: repeating '${act.caption}' is not working. " +
                                "Choose a different element or approach (back, scroll, " +
                                "re-find by label, alternative selector). Do not repeat it."
                            record(act, "loop: switching strategy", modelMillis)
                            continue
                        }
                        recoveryLevel == 2 -> {
                            device.caption("Still stuck — going back to retry")
                            history += "RECOVERY: going back one screen, then re-find the control by its label."
                            record(act, "loop: recovery back", modelMillis)
                            device.execute(
                                AgentAction(AgentActionType.BACK, caption = "Going back…"),
                                snapshot,
                            )
                            sleeper(SETTLE_MILLIS)
                            continue
                        }
                        recoveryLevel == 3 -> {
                            device.caption("Trying a scroll to find it")
                            history += "RECOVERY: scrolled to reveal other controls; pick a labelled one."
                            record(act, "loop: recovery scroll", modelMillis)
                            device.execute(
                                AgentAction(
                                    AgentActionType.SCROLL, direction = "down",
                                    caption = "Scrolling…",
                                ),
                                snapshot,
                            )
                            sleeper(SETTLE_MILLIS)
                            continue
                        }
                        else -> {
                            record(act, "loop: recovery ladder exhausted", modelMillis)
                            return finish(
                                AgentState.LOOP_DETECTED,
                                "I tried several different ways and this screen " +
                                    "still isn't responding. Check the app, then " +
                                    "ask me again — I won't tap randomly.",
                            )
                        }
                    }
                }
            } else {
                repeatCount = 0
            }
            lastSignature = act.signature

            when (act.type) {
                AgentActionType.DONE -> {
                    record(act, "done", modelMillis)
                    return finish(AgentState.DONE, act.caption)
                }
                AgentActionType.FAIL -> {
                    record(act, "model reported blocked", modelMillis)
                    return finish(AgentState.FAILED, act.caption)
                }
                AgentActionType.WAIT -> {
                    consecutiveWaits++
                    if (consecutiveWaits > 6) {
                        record(act, "wait budget exhausted", modelMillis)
                        return finish(
                            AgentState.STALLED,
                            "This screen is taking too long to get ready, " +
                                "so I paused instead of waiting forever. " +
                                "Check the app and ask me again.",
                        )
                    }
                    device.caption(act.caption)
                    record(act, "waited", modelMillis)
                    sleeper(((act.waitSeconds ?: 2).coerceIn(1, 15)) * 1_000L)
                    continue
                }
                else -> Unit
            }

            if (act.type != AgentActionType.WAIT) consecutiveWaits = 0
            val targetNode = act.elementIndex?.let { idx ->
                snapshot.nodes.firstOrNull { it.index == idx }
            }
            if (act.elementIndex != null && targetNode == null) {
                record(act, "element ${act.elementIndex} not on screen", modelMillis)
                history += "Element ${act.elementIndex} does not exist; " +
                    "re-find the control by its label from the listed ids."
                continue
            }
            if (targetNode?.password == true) {
                record(act, "refused password field", modelMillis)
                return finish(
                    AgentState.FAILED,
                    "That is a password field. I never read or type " +
                        "passwords — please enter it yourself, then ask me to continue.",
                )
            }
            if (act.type == AgentActionType.SET_TEXT && targetNode?.editable != true) {
                record(act, "set_text target not editable", modelMillis)
                history += "Element ${act.elementIndex} is not a text field; " +
                    "tap the labelled search/text field first, then set_text."
                continue
            }
            // Never random unlabelled taps while labelled controls exist.
            if ((act.type == AgentActionType.TAP || act.type == AgentActionType.LONG_PRESS) &&
                targetNode != null &&
                ElementFinder.unlabelledTapRefused(snapshot, targetNode)
            ) {
                record(act, "refused unlabelled tap", modelMillis)
                history += "That element has no label. Choose a labelled control " +
                    "(search icon, button text) instead of tapping blindly."
                continue
            }

            if (act.hasCoordinateTarget &&
                (act.targetX!! !in 0..snapshot.screenWidth ||
                    act.targetY!! !in 0..snapshot.screenHeight)
            ) {
                record(act, "coordinate target off screen", modelMillis)
                history += "That tap point is off screen; choose a " +
                    "listed element or a point inside the screen."
                continue
            }

            var effectiveAction = act
            // Coordinate taps are classified by the real node under
            // the point when one exists, not only the model's label.
            val nodeUnderPoint = if (act.hasCoordinateTarget) {
                snapshot.nodes.filter { it.visible && it.enabled }
                    .filter { n ->
                        act.targetX!! in n.bounds.left..n.bounds.right &&
                            act.targetY!! in n.bounds.top..n.bounds.bottom
                    }
                    .minByOrNull { it.bounds.width.toLong() * it.bounds.height }
            } else null
            val focusedField = snapshot.nodes.firstOrNull {
                it.focused && it.editable
            }
            val reviewLabel = targetNode?.label
                ?: nodeUnderPoint?.label ?: act.targetLabel
                ?: focusedField?.label
            if (ConfirmationPolicy.requiresReview(act, reviewLabel)) {
                onState(AgentState.WAITING_REVIEW, "Check before sending")
                device.caption("Check this before it goes out")
                when (val decision = reviewGate.review(
                    act,
                    ConfirmationPolicy.reviewSummary(act, reviewLabel),
                )) {
                    ReviewDecision.Approved ->
                        effectiveAction = act.copy(ownerApproved = true)
                    is ReviewDecision.Edited ->
                        effectiveAction = act.copy(
                            text = decision.newText, ownerApproved = true,
                        )
                    ReviewDecision.Stopped -> {
                        record(act, "review declined by owner", modelMillis)
                        return finish(
                            AgentState.STOPPED,
                            "Stopped at your check — nothing was sent.",
                        )
                    }
                }
            }
            if (controls.stopRequested) return stopped()

            onState(AgentState.ACTING, effectiveAction.caption)
            device.caption(effectiveAction.caption)
            device.visualise(effectiveAction, snapshot)
            val execStarted = clock()
            val outcome = device.execute(effectiveAction, snapshot)
            val executeMillis = (clock() - execStarted).coerceAtLeast(0)
            record(effectiveAction, outcome.detail, modelMillis, executeMillis)
            if (tapKey != null) {
                if (outcome.success) {
                    failedTapStrategies.remove(tapKey)
                    triedTapPoints.remove(tapKey)
                } else {
                    val used = effectiveAction.tapStrategy
                        ?: if (effectiveAction.hasCoordinateTarget) {
                            TapStrategy.GESTURE_CENTER
                        } else {
                            TapStrategy.AUTO
                        }
                    failedTapStrategies.getOrPut(tapKey) { mutableSetOf() } += used
                    val point = when {
                        effectiveAction.hasCoordinateTarget ->
                            effectiveAction.targetX!! to effectiveAction.targetY!!
                        targetNode != null -> TapLadder.pointFor(
                            used, targetNode.bounds,
                            snapshot.screenWidth, snapshot.screenHeight,
                        )
                        else -> null
                    }
                    if (point != null) {
                        triedTapPoints.getOrPut(tapKey) { mutableListOf() } += point
                    }
                }
            }
            if (!outcome.success) {
                // No-Cursor step failed: cursor appears for the retry.
                device.onControlStepFailed()
                history += "That action failed: ${outcome.detail}. " +
                    "Re-find the control by label or try another approach."
            } else {
                // Borrowed-cursor step done: back to owner's mode.
                device.onControlStepFinished()
            }
            sleeper(SETTLE_MILLIS)

            // Verify on a fresh observation.
            val after = device.observe()
            if (after != null) {
                if (effectiveAction.type == AgentActionType.SET_TEXT &&
                    !effectiveAction.text.isNullOrBlank() &&
                    after.nodes.none {
                        it.text?.contains(effectiveAction.text, ignoreCase = true) == true
                    }
                ) {
                    history += "Typed text is not visible yet; the field may " +
                        "not be focused. Tap the field, then set_text again."
                }
                val fingerprint = fingerprint(after)
                val changed = fingerprint != lastScreenFingerprint &&
                    lastScreenFingerprint != null
                if (changed) noProgressSteps = 0 else noProgressSteps++
                if (noProgressSteps > MAX_NO_PROGRESS) {
                    return finish(
                        AgentState.STALLED,
                        "I kept trying but this screen is not moving " +
                            "forward, so I paused to protect your free " +
                            "AI quota. Check the app and ask me again.",
                    )
                }
                if (!changed && lastScreenFingerprint != null) {
                    unchangedCount++
                    history += "Screen did not change after '${effectiveAction.caption}'."
                    if (unchangedCount >= MAX_UNCHANGED) {
                        stallRecoveries++
                        unchangedCount = 0
                        when (stallRecoveries) {
                            1 -> {
                                device.caption("Screen isn't changing — scrolling to look")
                                device.execute(
                                    AgentAction(
                                        AgentActionType.SCROLL, direction = "down",
                                        caption = "Scrolling…",
                                    ),
                                    after,
                                )
                                sleeper(SETTLE_MILLIS)
                            }
                            2 -> {
                                device.caption("Going back and trying again")
                                device.execute(
                                    AgentAction(AgentActionType.BACK, caption = "Going back…"),
                                    after,
                                )
                                sleeper(SETTLE_MILLIS)
                            }
                            else -> return finish(
                                AgentState.STALLED,
                                "This screen stopped responding to every " +
                                    "approach I tried, so I paused instead of " +
                                    "tapping blindly. Check the app and ask again.",
                            )
                        }
                    }
                } else {
                    unchangedCount = 0
                    if (changed) recoveryLevel = 0
                }
                lastScreenFingerprint = fingerprint
            }
        }
    }

    private sealed interface FastOutcome {
        data class Done(val summary: String) : FastOutcome
        data class HandOver(val reason: String) : FastOutcome
        data object Stopped : FastOutcome
    }

    /**
     * Verified local plan. Each stage re-observes; any stage that cannot
     * verify hands over to the model with history instead of guessing.
     */
    private suspend fun runFastPath(
        plan: FastPathPlan,
        nextStep: () -> Int,
        record: suspend (AgentAction?, String, Long, Long) -> Unit,
        waitIfPaused: suspend () -> Boolean,
        history: MutableList<String>,
        observeStable: suspend () -> ScreenSnapshot?,
        task: String,
        failedTapStrategies: MutableMap<String, MutableSet<TapStrategy>>,
        triedTapPoints: MutableMap<String, MutableList<Pair<Int, Int>>>,
    ): FastOutcome {
        suspend fun act(
            rawAction: AgentAction,
            snapshot: ScreenSnapshot,
        ): ExecuteOutcome {
            nextStep()
            var action = rawAction
            val nodeLabel = action.elementIndex?.let { idx ->
                snapshot.nodes.firstOrNull { it.index == idx }?.label
            } ?: action.targetLabel
                ?: snapshot.nodes.firstOrNull {
                    it.focused && it.editable
                }?.label
            if (ConfirmationPolicy.requiresReview(action, nodeLabel)) {
                onState(AgentState.WAITING_REVIEW, "Check before sending")
                device.caption("Check this before it goes out")
                when (reviewGate.review(
                    action,
                    ConfirmationPolicy.reviewSummary(action, nodeLabel),
                )) {
                    ReviewDecision.Approved ->
                        action = action.copy(ownerApproved = true)
                    is ReviewDecision.Edited ->
                        action = action.copy(ownerApproved = true)
                    ReviewDecision.Stopped -> {
                        record(action, "review declined by owner", 0, 0)
                        return ExecuteOutcome(
                            false, "review declined by owner",
                        )
                    }
                }
            }
            onState(AgentState.ACTING, action.caption)
            device.caption(action.caption)
            device.visualise(action, snapshot)
            val started = clock()
            val outcome = device.execute(action, snapshot)
            record(action, outcome.detail, 0, (clock() - started).coerceAtLeast(0))
            sleeper(SETTLE_MILLIS)
            return outcome
        }
        device.caption(plan.caption)
        var snapshot = device.observe()
            ?: return FastOutcome.HandOver("screen not readable yet")

        // Open the app unless it is already in front. A bare
        // "click the search button" has no app: act on the current
        // screen instead of trying to open "this app".
        val inApp = (plan.openSearchOnly && plan.appPackage == null) ||
            (plan.appPackage != null && snapshot.packageName == plan.appPackage)
        if (!inApp) {
            if (waitIfPaused()) return FastOutcome.Stopped
            val outcome = act(
                AgentAction(
                    AgentActionType.OPEN_APP,
                    appPackage = plan.appPackage, appLabel = plan.appLabel,
                    caption = "Opening ${plan.appLabel}…",
                ),
                snapshot,
            )
            if (!outcome.success) {
                return FastOutcome.HandOver("could not open ${plan.appLabel}: ${outcome.detail}")
            }
            val beforePackage = snapshot.packageName
            // Splash screens have empty trees; wait for it to settle
            // instead of one look after a fixed sleep (Phase 13).
            snapshot = observeStable()
                ?: return FastOutcome.HandOver("screen lost after opening app")
            val opened = if (plan.appPackage != null) {
                snapshot.packageName == plan.appPackage
            } else {
                snapshot.packageName != null && snapshot.packageName != beforePackage
            }
            if (!opened) {
                return FastOutcome.HandOver(
                    "opening ${plan.appLabel} did not verify on screen",
                )
            }
            if (plan.query == null) {
                return FastOutcome.Done("Opened ${plan.appLabel}.")
            }
        } else if (plan.query == null) {
            return FastOutcome.Done("${plan.appLabel} is already open.")
        }
        val query = plan.query ?: return FastOutcome.Done("Opened ${plan.appLabel}.")

        // Find the search field. Opening search is a tap ladder,
        // never the same attempt twice (owner failure: YouTube's
        // top-right Search icon was tapped identically, then the
        // task gave up):
        //   1. ACTION_CLICK on the icon / its clickable ancestor
        //   2. gesture at the clamped visible centre
        //   3. gesture at an offset point inside the bounds
        //   4. second Search candidate, semantic then centre
        //   5. scroll to reveal a hidden header, ladder again
        //      (attempt keys skip anything already tried there)
        //   6. vision grounding on the shared frame, point nudged
        //      away from every point already tapped
        // Each rung re-observes and verifies the search box actually
        // appeared before the next rung is tried.
        var field = ElementFinder.queryField(snapshot)
        val triedSearchAttempts = mutableSetOf<String>()
        val triedSearchPoints = mutableListOf<Pair<Int, Int>>()
        var searchStopped = false
        var searchScreenLost = false

        suspend fun runSearchAttempts(): Boolean {
            val attempts = buildList {
                add(0 to TapStrategy.SEMANTIC_CLICK)
                add(0 to TapStrategy.GESTURE_CENTER)
                add(0 to TapStrategy.GESTURE_OFFSET)
                // Helper rung: after gestures, before vision/second
                // candidate. Only when owner opted in and ready.
                if (device.helperTapAvailable) {
                    add(0 to TapStrategy.SHIZUKU_INJECT)
                }
                add(1 to TapStrategy.SEMANTIC_CLICK)
                add(1 to TapStrategy.GESTURE_CENTER)
            }
            for ((rank, strategy) in attempts) {
                if (field != null) return true
                val candidates =
                    ElementFinder.searchAffordanceCandidates(snapshot)
                val candidate = candidates.getOrNull(rank) ?: continue
                val center = candidate.bounds.clampedCenter(
                    snapshot.screenWidth, snapshot.screenHeight,
                ) ?: continue
                val attemptKey = "${strategy.name}|" +
                    "${center.first / 48},${center.second / 48}"
                if (!triedSearchAttempts.add(attemptKey)) continue
                if (waitIfPaused()) {
                    searchStopped = true
                    return false
                }
                val point = TapLadder.pointFor(
                    strategy, candidate.bounds,
                    snapshot.screenWidth, snapshot.screenHeight,
                    triedSearchPoints,
                )
                if (point != null) triedSearchPoints += point
                val targetKey = TapLadder.targetKey(snapshot, candidate)
                device.caption(
                    when (strategy) {
                        TapStrategy.SEMANTIC_CLICK -> "Opening search…"
                        TapStrategy.GESTURE_CENTER ->
                            "Search didn't open — tapping it directly…"
                        TapStrategy.SHIZUKU_INJECT ->
                            "Search didn't open — trying the helper tap…"
                        else -> "Trying a different spot on Search…"
                    },
                )
                val outcome = act(
                    AgentAction(
                        AgentActionType.TAP, elementIndex = candidate.index,
                        caption = "Opening search…",
                        targetLabel = "Search",
                        tapStrategy = strategy,
                    ),
                    snapshot,
                )
                snapshot = observeStable() ?: run {
                    searchScreenLost = true
                    return false
                }
                field = ElementFinder.queryField(snapshot)
                if (field != null) {
                    device.onControlStepFinished()
                    failedTapStrategies.remove(targetKey)
                    triedTapPoints.remove(targetKey)
                    history += "Search opened via ${strategy.name}."
                    return true
                }
                device.onControlStepFailed()
                failedTapStrategies.getOrPut(targetKey) { mutableSetOf() } +=
                    strategy
                if (point != null) {
                    triedTapPoints.getOrPut(targetKey) { mutableListOf() } +=
                        point
                }
                history += "Search tap via ${strategy.name} at " +
                    "${center.first},${center.second} did not open the " +
                    "search box (${outcome.detail}); escalating to a " +
                    "different strategy/point, not repeating it."
            }
            return field != null
        }

        if (field == null) {
            runSearchAttempts()
            if (searchStopped) return FastOutcome.Stopped
            if (searchScreenLost) {
                return FastOutcome.HandOver("screen lost after tapping Search")
            }
        }
        if (field == null) {
            // One scroll to reveal a hidden header, then the ladder
            // again — attempt keys make identical retries impossible
            // if the icon is exactly where it was.
            if (waitIfPaused()) return FastOutcome.Stopped
            act(
                AgentAction(
                    // Executor "down" = finger down / scroll
                    // backward, which reveals a hidden header.
                    AgentActionType.SCROLL, direction = "down",
                    caption = "Looking for search…",
                ),
                snapshot,
            )
            snapshot = observeStable()
                ?: return FastOutcome.HandOver(
                    "screen lost while looking for search",
                )
            field = ElementFinder.queryField(snapshot)
            if (field == null) {
                runSearchAttempts()
                if (searchStopped) return FastOutcome.Stopped
                if (searchScreenLost) {
                    return FastOutcome.HandOver(
                        "screen lost after tapping Search",
                    )
                }
            }
        }
        if (field == null && device.visionAvailable) {
            // Sparse tree (e.g. YouTube Shorts): the Search icon is
            // visible in the shared frame even when no element is.
            // Vision is the last rung, after the semantic ladder.
            device.caption("Looking for Search on the shared screen…")
            val target = device.visionGround(
                "Tap the Search icon to search for \"$query\"",
                history,
            )
            val visionPoint = target?.let {
                TapLadder.avoidRepeat(
                    it.x to it.y,
                    snapshot.screenWidth, snapshot.screenHeight,
                    triedSearchPoints,
                )
            }
            if (target != null && visionPoint != null) {
                if (waitIfPaused()) return FastOutcome.Stopped
                act(
                    AgentAction(
                        AgentActionType.TAP,
                        caption = "Tapping ${target.label}…",
                        targetX = visionPoint.first,
                        targetY = visionPoint.second,
                        targetLabel = target.label,
                        tapStrategy = TapStrategy.GESTURE_CENTER,
                    ),
                    snapshot,
                )
                snapshot = observeStable()
                    ?: return FastOutcome.HandOver(
                        "screen lost after vision Search tap",
                    )
                field = ElementFinder.queryField(snapshot)
                if (field == null) {
                    history += "Vision Search tap at " +
                        "${visionPoint.first},${visionPoint.second} " +
                        "also did not open the search box."
                }
            }
        }
        val targetField = field
            ?: return FastOutcome.HandOver(
                "tried Search by its own click, a centre tap and an " +
                    "offset tap in ${plan.appLabel} and the search box " +
                    "still did not open; do not repeat those taps",
            )
        if (plan.openSearchOnly) {
            return FastOutcome.Done(
                "Search is open in ${plan.appLabel} — the search box " +
                    "is ready.",
            )
        }

        // Type the exact query and verify it landed.
        if (waitIfPaused()) return FastOutcome.Stopped
        act(
            AgentAction(
                AgentActionType.SET_TEXT, elementIndex = targetField.index,
                text = query, caption = "Typing \"$query\"…",
            ),
            snapshot,
        )
        snapshot = device.observe() ?: return FastOutcome.HandOver("screen lost after typing")
        if (snapshot.nodes.none { it.text?.contains(query, ignoreCase = true) == true }) {
            // Tap the field to focus, type once more.
            ElementFinder.queryField(snapshot)?.let { f ->
                act(
                    AgentAction(
                        AgentActionType.TAP, elementIndex = f.index,
                        caption = "Tapping the search box…",
                    ),
                    snapshot,
                )
                snapshot = device.observe()
                    ?: return FastOutcome.HandOver("screen lost focusing search box")
                ElementFinder.queryField(snapshot)?.let { f2 ->
                    act(
                        AgentAction(
                            AgentActionType.SET_TEXT, elementIndex = f2.index,
                            text = query, caption = "Typing \"$query\"…",
                        ),
                        snapshot,
                    )
                    snapshot = device.observe()
                        ?: return FastOutcome.HandOver("screen lost after retyping")
                }
            }
        }

        // Submit via keyboard search key; fall back to a labelled button.
        if (waitIfPaused()) return FastOutcome.Stopped
        val submitOutcome = act(
            AgentAction(AgentActionType.SUBMIT, caption = "Searching…", targetLabel = "Search"),
            snapshot,
        )
        snapshot = observeStable()
            ?: return FastOutcome.HandOver("screen lost after submit")
        if (!ElementFinder.resultsVisible(snapshot, query)) {
            ElementFinder.submitButton(snapshot)?.let { button ->
                act(
                    AgentAction(
                        AgentActionType.TAP, elementIndex = button.index,
                        caption = "Searching…",
                    ),
                    snapshot,
                )
                snapshot = observeStable()
                    ?: return FastOutcome.HandOver("screen lost after search button")
            }
        }
        if (!submitOutcome.success && !ElementFinder.resultsVisible(snapshot, query)) {
            return FastOutcome.HandOver("search submit did not verify for \"$query\"")
        }
        history += "Fast path searched ${plan.appLabel} for \"$query\"; results verified."

        if (!plan.playFirstMatch) {
            return FastOutcome.Done(
                "Searched ${plan.appLabel} for \"$query\". Results are on screen.",
            )
        }
        val result = ElementFinder.resultMatch(snapshot, query)
            ?: return FastOutcome.HandOver("no result clearly matching \"$query\" to play")
        if (waitIfPaused()) return FastOutcome.Stopped
        val beforePlay = fingerprint(snapshot)
        act(
            AgentAction(
                AgentActionType.TAP, elementIndex = result.index,
                caption = "Playing \"${result.label.take(60)}\"…",
            ),
            snapshot,
        )
        val afterPlay = observeStable()
        if (afterPlay == null || fingerprint(afterPlay) == beforePlay) {
            return FastOutcome.HandOver(
                "tapped the result but the screen did not change",
            )
        }
        return FastOutcome.Done("Playing \"${result.label.take(80)}\" on ${plan.appLabel}.")
    }

    private fun fingerprint(snapshot: ScreenSnapshot): String =
        (snapshot.packageName ?: "") + "|" + snapshot.nodes
            .filter { it.visible }
            .joinToString(",") { "${it.index}:${it.label.take(24)}" }
            .hashCode().toString()

    companion object {
        /** Legacy name kept for compatibility; there is no step limit. */
        const val DEFAULT_STEP_LIMIT = 0
        const val MAX_REPEATS = 2
        const val MAX_UNCHANGED = 3
        const val MAX_NO_PROGRESS = 30
        const val SETTLE_MILLIS = 550L
    }
}
