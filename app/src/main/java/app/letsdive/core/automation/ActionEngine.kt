package app.letsdive.core.automation

import app.letsdive.core.idempotency.AttemptOutcome
import app.letsdive.core.idempotency.GuardDecision
import app.letsdive.core.idempotency.IdempotencyGuard
import app.letsdive.core.risk.ActionKind
import app.letsdive.core.risk.RiskClassifier
import app.letsdive.core.risk.RiskLevel
import java.util.UUID

/**
 * Safe basic-automation engine (Prompt Phase 3, spec §4.5-§4.8).
 *
 * Pure orchestration over two injected ports:
 *  - [ActionExecutor] — the Android Accessibility implementation (or a fake
 *    in tests). Dispatching an input event is NOT success.
 *  - [JournalStore] — Room-backed in the app; intent is persisted before
 *    execution and every state transition is journalled (redacted).
 *
 * Invariants enforced here, not by callers:
 *  - Risk policy cannot be bypassed: MEDIUM needs confirmation by default,
 *    HIGH is manual-only unless the request explicitly opts into
 *    point-of-action confirmation, and even then confirmation is mandatory.
 *  - Password fields are never acted on and their contents never read.
 *  - Ambiguous selectors and unsupported screens refuse to act.
 *  - Uncertain outcomes are inspected, never blindly retried (§4.8).
 *  - COMPLETED requires a verified postcondition on a re-observed screen.
 */

enum class ActionVerb { TAP, LONG_PRESS, SWIPE, SCROLL, SET_TEXT }

enum class SwipeDirection { UP, DOWN, LEFT, RIGHT }

/** What must be true on a re-observed screen for the action to count. */
sealed interface Postcondition {
    val description: String
    fun verify(snapshot: ScreenSnapshot): Boolean

    data class TextPresent(val text: String) : Postcondition {
        override val description get() = "text present: \"$text\""
        override fun verify(snapshot: ScreenSnapshot) = snapshot.containsText(text)
    }

    data class TextAbsent(val text: String) : Postcondition {
        override val description get() = "text absent: \"$text\""
        override fun verify(snapshot: ScreenSnapshot) = !snapshot.containsText(text)
    }

    data class PackageIs(val packageName: String) : Postcondition {
        override val description get() = "foreground package: $packageName"
        override fun verify(snapshot: ScreenSnapshot) = snapshot.packageName == packageName
    }

    /** For read-only/inspection actions: a fresh supported snapshot exists. */
    data object ScreenReadable : Postcondition {
        override val description get() = "screen readable"
        override fun verify(snapshot: ScreenSnapshot) =
            snapshot.capability != ScreenCapability.UNSUPPORTED
    }

    /**
     * Phase 13 vision-grounded tap: the screen after must differ from
     * the screen before (new app, readable tree appearing, or a
     * different node set). Dispatch alone never counts.
     */
    data class ScreenChanged(
        val baselinePackage: String?,
        val baselineNodeSignature: Int,
        val baselineCapability: ScreenCapability = ScreenCapability.SUPPORTED,
    ) : Postcondition {
        override val description get() = "screen changed after tap"
        override fun verify(snapshot: ScreenSnapshot): Boolean =
            snapshot.packageName != baselinePackage ||
                // Only a TRANSITION from unreadable to readable counts.
                // A screen that was already readable and did not change
                // means the tap did nothing — never verified.
                (baselineCapability == ScreenCapability.UNSUPPORTED &&
                    snapshot.capability != ScreenCapability.UNSUPPORTED) ||
                nodeSignature(snapshot) != baselineNodeSignature

        companion object {
            fun nodeSignature(snapshot: ScreenSnapshot): Int =
                snapshot.nodes.filter { it.visible }
                    .joinToString(",") { "${it.index}:${it.label.take(24)}" }
                    .hashCode()

            fun from(snapshot: ScreenSnapshot): ScreenChanged =
                ScreenChanged(snapshot.packageName, nodeSignature(snapshot), snapshot.capability)
        }
    }
}

data class ActionRequest(
    val verb: ActionVerb,
    val kind: ActionKind,
    val selector: Selector,
    /** SET_TEXT payload. Never journalled verbatim; never sent to a password field. */
    val textPayload: String? = null,
    val direction: SwipeDirection = SwipeDirection.UP,
    val intendedResult: String,
    val postcondition: Postcondition,
    /** Unique per logical action; duplicates are guarded (§4.8). */
    val idempotencyKey: String = UUID.randomUUID().toString(),
    val taskRef: String? = null,
    /**
     * HIGH-risk actions are manual-only by default. Setting this still
     * requires explicit point-of-action confirmation; it never makes a
     * high-risk action autonomous.
     */
    val allowHighRiskWithConfirmation: Boolean = false,
    /**
     * Phase 13: target was grounded from the shared screen frame by a
     * vision provider (validated on-screen point + label). Only then
     * may a coordinate tap proceed on a semantically unreadable
     * screen; every other invariant (risk, journal, verify) stands.
     */
    val visionGrounded: Boolean = false,
    /**
     * Tap-ladder rung for this attempt. A retry after a failed tap
     * must use a different rung (and, for gestures, different
     * coordinates) — never the identical attempt again.
     */
    val tapStrategy: TapStrategy = TapStrategy.AUTO,
    /**
     * Coordinate selector whose point came from a labelled node's
     * bounds on a fresh snapshot (gesture rung of the tap ladder).
     * Like [visionGrounded], it may proceed on a thin tree; the
     * point is validated on-screen either way.
     */
    val labelGroundedCoordinate: Boolean = false,
)

/** Result of one dispatch attempt. [dispatched] alone proves nothing. */
data class PerformResult(
    val dispatched: Boolean,
    /** True when the platform refused before any effect could occur. */
    val refusedBeforeEffect: Boolean = false,
    val method: String,
    val detail: String = "",
)

/** Port implemented by the Accessibility bridge. */
interface ActionExecutor {
    /** Fresh semantic observation, or null when the service is unavailable. */
    fun observe(): ScreenSnapshot?

    /**
     * Perform [request] on the previously resolved [target]. Implementations
     * must re-resolve the live node and validate bounds/freshness; they must
     * refuse password fields.
     */
    suspend fun perform(request: ActionRequest, target: NodeSnapshot): PerformResult
}

/** One redacted journal row (§4.5). Payloads and password text never appear. */
data class JournalRecord(
    val actionId: String,
    val taskRef: String?,
    val verb: String,
    val kind: String,
    val risk: String,
    val state: String,
    val targetPackage: String?,
    val selectorStrategy: String,
    val selectorSummary: String,
    val intendedResult: String,
    val verification: String,
    val outcome: String,
    val retryCount: Int,
    val approvalRequired: Boolean,
    val approvalGranted: Boolean?,
    val detail: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

interface JournalStore {
    suspend fun insert(record: JournalRecord)
    suspend fun update(record: JournalRecord)
}

enum class ActionOutcome {
    COMPLETED, BLOCKED, AWAITING_APPROVAL_DECLINED, UNCERTAIN,
    FAILED_NO_EFFECT, FAILED, SERVICE_UNAVAILABLE, ALREADY_DONE, INSPECT_FIRST,
}

data class ActionReport(
    val actionId: String,
    val outcome: ActionOutcome,
    val finalState: AutomationState,
    val risk: RiskLevel,
    val detail: String,
    val verification: String,
)

class AutomationEngine(
    private val executor: ActionExecutor,
    private val journal: JournalStore,
    private val guard: IdempotencyGuard = IdempotencyGuard(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val sleeper: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
    private val verifyTimeoutMillis: Long = 3_000,
    private val verifyPollMillis: Long = 250,
) {

    /**
     * Run one action end-to-end. [confirm] is invoked only when the risk
     * policy requires point-of-action approval; returning false (or passing
     * null) means the action does not execute.
     */
    suspend fun run(
        request: ActionRequest,
        confirm: (suspend (ActionRequest, RiskLevel) -> Boolean)? = null,
    ): ActionReport {
        val actionId = UUID.randomUUID().toString()
        val risk = RiskClassifier.classify(request.kind)
        val approvalRequired = RiskClassifier.requiresConfirmation(risk)
        var state = AutomationState.IDLE
        var targetPackage: String? = null
        var strategy = request.selector.strategy.name
        var verification = "not verified"
        var approvalGranted: Boolean? = null
        val createdAt = clock()

        suspend fun record(detail: String, outcome: String) {
            journal.update(
                JournalRecord(
                    actionId = actionId, taskRef = request.taskRef,
                    verb = request.verb.name, kind = request.kind.name,
                    risk = risk.name, state = state.name,
                    targetPackage = targetPackage,
                    selectorStrategy = strategy,
                    selectorSummary = request.selector.summary,
                    intendedResult = request.intendedResult.take(200),
                    verification = verification, outcome = outcome,
                    retryCount = (guard.attemptsOf(request.idempotencyKey) - 1).coerceAtLeast(0),
                    approvalRequired = approvalRequired,
                    approvalGranted = approvalGranted,
                    detail = detail.take(300),
                    createdAtMillis = createdAt, updatedAtMillis = clock(),
                ),
            )
        }
        fun move(to: AutomationState) {
            state = AutomationStateMachine.transition(state, to)
        }
        suspend fun finish(outcome: ActionOutcome, detail: String): ActionReport {
            record(detail, outcome.name)
            return ActionReport(actionId, outcome, state, risk, detail, verification)
        }

        // Persist intent BEFORE anything can take effect (§4.8). The insert
        // is the journal's birth record; updates track transitions.
        journal.insert(
            JournalRecord(
                actionId = actionId, taskRef = request.taskRef,
                verb = request.verb.name, kind = request.kind.name,
                risk = risk.name, state = state.name, targetPackage = null,
                selectorStrategy = strategy, selectorSummary = request.selector.summary,
                intendedResult = request.intendedResult.take(200),
                verification = verification, outcome = "IN_PROGRESS",
                retryCount = 0, approvalRequired = approvalRequired,
                approvalGranted = null, detail = "intent recorded",
                createdAtMillis = createdAt, updatedAtMillis = createdAt,
            ),
        )

        // Idempotency: never repeat a succeeded/uncertain logical action.
        when (val decision = guard.check(request.idempotencyKey)) {
            is GuardDecision.AlreadyDone -> {
                move(AutomationState.CANCELLED)
                return finish(ActionOutcome.ALREADY_DONE, "already done; not repeated")
            }
            is GuardDecision.InspectFirst -> {
                move(AutomationState.OBSERVING); move(AutomationState.BLOCKED)
                return finish(
                    ActionOutcome.INSPECT_FIRST,
                    "previous attempt outcome ${decision.outcome}; inspect before retry",
                )
            }
            else -> Unit // Proceed / RetryAllowed
        }

        // OBSERVING
        move(AutomationState.OBSERVING)
        val snapshot = executor.observe()
        if (snapshot == null) {
            move(AutomationState.NEEDS_SYSTEM_PERMISSION)
            return finish(
                ActionOutcome.SERVICE_UNAVAILABLE,
                "Accessibility service is not enabled/connected",
            )
        }
        targetPackage = snapshot.packageName
        if (snapshot.capability == ScreenCapability.UNSUPPORTED &&
            !((request.visionGrounded || request.labelGroundedCoordinate) &&
                request.selector.strategy == Selector.Strategy.COORDINATES)
        ) {
            move(AutomationState.BLOCKED)
            return finish(
                ActionOutcome.BLOCKED,
                "foreground screen is not semantically readable (protected or inaccessible); marked UNSUPPORTED",
            )
        }

        // PLANNING + TARGET_VALIDATION
        move(AutomationState.PLANNING)
        move(AutomationState.TARGET_VALIDATION)
        val resolved = SelectorMatcher.resolve(snapshot, request.selector, clock())
        val target = when (resolved) {
            is SelectorResult.Unique -> {
                strategy = resolved.strategy.name
                resolved.node
            }
            is SelectorResult.Ambiguous -> {
                move(AutomationState.BLOCKED)
                return finish(
                    ActionOutcome.BLOCKED,
                    "selector matched ${resolved.matches.size} controls; refusing ambiguous target",
                )
            }
            is SelectorResult.NotFound -> {
                move(AutomationState.BLOCKED)
                return finish(ActionOutcome.BLOCKED, "target not found via ${resolved.strategy}")
            }
            SelectorResult.Invalid -> {
                move(AutomationState.BLOCKED)
                return finish(ActionOutcome.BLOCKED, "invalid selector")
            }
        }
        if (target.password) {
            move(AutomationState.BLOCKED)
            return finish(
                ActionOutcome.BLOCKED,
                "target is a password field; LETSDIVE never reads or acts on credential entry",
            )
        }
        if (request.verb == ActionVerb.SET_TEXT && !target.editable) {
            move(AutomationState.BLOCKED)
            return finish(ActionOutcome.BLOCKED, "target is not an editable text field")
        }
        if (!target.bounds.isUsable) {
            move(AutomationState.BLOCKED)
            return finish(ActionOutcome.BLOCKED, "target has no usable on-screen bounds")
        }

        // RISK_CHECK (+ approval gate that no caller can skip)
        move(AutomationState.RISK_CHECK)
        if (risk == RiskLevel.HIGH && !request.allowHighRiskWithConfirmation) {
            move(AutomationState.BLOCKED)
            return finish(
                ActionOutcome.BLOCKED,
                "high-risk action is manual-only under current policy; not executed",
            )
        }
        if (approvalRequired) {
            move(AutomationState.AWAITING_APPROVAL)
            approvalGranted = confirm?.invoke(request, risk) ?: false
            if (approvalGranted != true) {
                move(AutomationState.CANCELLED)
                return finish(
                    ActionOutcome.AWAITING_APPROVAL_DECLINED,
                    "${risk.name.lowercase()}-risk action not approved at point of action; not executed",
                )
            }
        }

        // EXECUTING — guard intent recorded immediately before the effect.
        guard.recordIntent(request.idempotencyKey)
        guard.markInFlight(request.idempotencyKey)
        move(AutomationState.EXECUTING)
        record("dispatching ${request.verb.name.lowercase()} via $strategy", "IN_PROGRESS")
        val result = runCatching { executor.perform(request, target) }
            .getOrElse { PerformResult(false, method = "exception", detail = it.message ?: "error") }

        if (!result.dispatched) {
            return if (result.refusedBeforeEffect) {
                guard.markFailedNoEffect(request.idempotencyKey)
                move(AutomationState.FAILED_RETRYABLE)
                verification = "dispatch refused before effect (${result.method})"
                finish(ActionOutcome.FAILED_NO_EFFECT, result.detail.ifBlank { "dispatch refused" })
            } else {
                guard.markUncertain(request.idempotencyKey)
                move(AutomationState.UNCERTAIN_OUTCOME)
                verification = "dispatch result unknown (${result.method}); inspect, do not retry blindly"
                finish(ActionOutcome.UNCERTAIN, result.detail.ifBlank { "dispatch outcome unknown" })
            }
        }

        // WAITING + VERIFYING: re-observe until the postcondition holds.
        move(AutomationState.WAITING_FOR_STATE_CHANGE)
        move(AutomationState.VERIFYING)
        val deadline = clock() + verifyTimeoutMillis
        var verified = false
        while (true) {
            val after = executor.observe()
            if (after != null) {
                targetPackage = after.packageName ?: targetPackage
                if (request.postcondition.verify(after)) {
                    verified = true
                    break
                }
            }
            if (clock() >= deadline) break
            sleeper(verifyPollMillis)
        }

        return if (verified) {
            guard.markSucceeded(request.idempotencyKey)
            verification = "verified: ${request.postcondition.description} (${result.method})"
            move(AutomationState.CHECKPOINTING)
            move(AutomationState.COMPLETED)
            finish(ActionOutcome.COMPLETED, "postcondition verified on re-observed screen")
        } else {
            // Dispatched but unproven: uncertain, never auto-retried (§4.8).
            guard.markUncertain(request.idempotencyKey)
            verification = "not verified within ${verifyTimeoutMillis}ms: " +
                "${request.postcondition.description} (${result.method})"
            move(AutomationState.UNCERTAIN_OUTCOME)
            finish(
                ActionOutcome.UNCERTAIN,
                "action dispatched but postcondition not observed; inspect before any retry",
            )
        }
    }

    /** Outcome of a logical action key, for inspect-before-retry flows. */
    fun outcomeOf(idempotencyKey: String): AttemptOutcome? = guard.outcomeOf(idempotencyKey)
}
