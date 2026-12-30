package app.letsdive.core.automation

import app.letsdive.core.idempotency.AttemptOutcome
import app.letsdive.core.risk.ActionKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomationEngineTest {

    private fun node(text: String, password: Boolean = false, editable: Boolean = false) =
        NodeSnapshot(
            index = 0, depth = 1, text = if (password) null else text,
            contentDescription = null, className = "android.widget.Button",
            viewId = null, bounds = NodeBounds(0, 0, 200, 80),
            clickable = true, longClickable = false, editable = editable,
            scrollable = false, enabled = true, focused = false,
            password = password, visible = true,
        )

    private fun snapshotOf(vararg nodes: NodeSnapshot, at: Long) = ScreenSnapshot(
        packageName = "app.letsdive", windowTitle = null, nodes = nodes.toList(),
        capturedAtMillis = at, screenWidth = 1080, screenHeight = 2400,
        keyboardVisible = false,
    )

    private class FakeExecutor(
        var before: ScreenSnapshot?,
        var after: ScreenSnapshot?,
        var performResult: PerformResult = PerformResult(true, method = "fake"),
    ) : ActionExecutor {
        var performCalls = 0
        var observed = 0
        override fun observe(): ScreenSnapshot? {
            observed++
            // First observation is pre-action; later ones are verification.
            return if (performCalls == 0) before else after
        }

        override suspend fun perform(
            request: ActionRequest,
            target: NodeSnapshot,
        ): PerformResult {
            performCalls++
            return performResult
        }
    }

    private class FakeJournal : JournalStore {
        val records = mutableListOf<JournalRecord>()
        override suspend fun insert(record: JournalRecord) {
            records += record
        }

        override suspend fun update(record: JournalRecord) {
            val i = records.indexOfFirst { it.actionId == record.actionId }
            if (i >= 0) records[i] = record else records += record
        }
    }

    private fun engine(
        executor: FakeExecutor,
        journal: FakeJournal,
        now: () -> Long = { 1_000L },
    ) = AutomationEngine(
        executor = executor, journal = journal,
        clock = now, sleeper = { },
        verifyTimeoutMillis = 500, verifyPollMillis = 100,
    )

    private fun tapRequest(
        kind: ActionKind = ActionKind.NAVIGATE,
        key: String = "k1",
        allowHigh: Boolean = false,
    ) = ActionRequest(
        verb = ActionVerb.TAP, kind = kind,
        selector = Selector(text = "Increment counter"),
        intendedResult = "Counter becomes 1",
        postcondition = Postcondition.TextPresent("Counter: 1"),
        idempotencyKey = key,
        allowHighRiskWithConfirmation = allowHigh,
    )

    @Test
    fun `verified postcondition completes and journals intent first`() = runBlocking {
        val executor = FakeExecutor(
            before = snapshotOf(node("Increment counter"), node("Counter: 0"), at = 1_000),
            after = snapshotOf(node("Increment counter"), node("Counter: 1"), at = 1_000),
        )
        val journal = FakeJournal()
        val report = engine(executor, journal).run(tapRequest())
        assertEquals(ActionOutcome.COMPLETED, report.outcome)
        assertEquals(AutomationState.COMPLETED, report.finalState)
        assertEquals(1, executor.performCalls)
        assertEquals("COMPLETED", journal.records.single().outcome)
        assertTrue(journal.records.single().verification.contains("verified"))
    }

    @Test
    fun `dispatched but unverified is uncertain and never auto-retried`() = runBlocking {
        var now = 1_000L
        val executor = FakeExecutor(
            before = snapshotOf(node("Increment counter"), node("Counter: 0"), at = 1_000),
            after = snapshotOf(node("Increment counter"), node("Counter: 0"), at = 1_000),
        )
        val journal = FakeJournal()
        val eng = AutomationEngine(
            executor = executor, journal = journal,
            clock = { now += 200; now }, sleeper = { },
            verifyTimeoutMillis = 500, verifyPollMillis = 100,
        )
        val first = eng.run(tapRequest(key = "dup"))
        assertEquals(ActionOutcome.UNCERTAIN, first.outcome)
        assertEquals(AutomationState.UNCERTAIN_OUTCOME, first.finalState)
        assertEquals(AttemptOutcome.UNCERTAIN, eng.outcomeOf("dup"))
        // Same logical action again: inspect-first, executor untouched.
        val second = eng.run(tapRequest(key = "dup"))
        assertEquals(ActionOutcome.INSPECT_FIRST, second.outcome)
        assertEquals(1, executor.performCalls)
    }

    @Test
    fun `medium risk without confirmation never executes`() = runBlocking {
        val executor = FakeExecutor(
            before = snapshotOf(node("Increment counter"), at = 1_000),
            after = snapshotOf(node("Counter: 1"), at = 1_000),
        )
        val journal = FakeJournal()
        val declined = engine(executor, journal).run(
            tapRequest(kind = ActionKind.SEND_MESSAGE),
        ) { _, _ -> false }
        assertEquals(ActionOutcome.AWAITING_APPROVAL_DECLINED, declined.outcome)
        assertEquals(0, executor.performCalls)
        assertEquals(false, journal.records.single().approvalGranted)

        val noCallback = engine(executor, FakeJournal()).run(
            tapRequest(kind = ActionKind.SEND_MESSAGE, key = "k2"),
        )
        assertEquals(ActionOutcome.AWAITING_APPROVAL_DECLINED, noCallback.outcome)
        assertEquals(0, executor.performCalls)
    }

    @Test
    fun `medium risk with confirmation executes and records approval`() = runBlocking {
        val executor = FakeExecutor(
            before = snapshotOf(node("Increment counter"), at = 1_000),
            after = snapshotOf(node("Counter: 1"), at = 1_000),
        )
        val journal = FakeJournal()
        val report = engine(executor, journal).run(
            tapRequest(kind = ActionKind.SEND_MESSAGE),
        ) { _, _ -> true }
        assertEquals(ActionOutcome.COMPLETED, report.outcome)
        assertEquals(true, journal.records.single().approvalGranted)
    }

    @Test
    fun `high risk is manual-only by default even if confirmation would approve`() = runBlocking {
        val executor = FakeExecutor(
            before = snapshotOf(node("Increment counter"), at = 1_000),
            after = snapshotOf(node("Counter: 1"), at = 1_000),
        )
        val report = engine(executor, FakeJournal()).run(
            tapRequest(kind = ActionKind.PAYMENT),
        ) { _, _ -> true }
        assertEquals(ActionOutcome.BLOCKED, report.outcome)
        assertEquals(0, executor.performCalls)
    }

    @Test
    fun `high risk opted-in still requires confirmation`() = runBlocking {
        val executor = FakeExecutor(
            before = snapshotOf(node("Increment counter"), at = 1_000),
            after = snapshotOf(node("Counter: 1"), at = 1_000),
        )
        val declined = engine(executor, FakeJournal()).run(
            tapRequest(kind = ActionKind.PAYMENT, allowHigh = true),
        ) { _, _ -> false }
        assertEquals(ActionOutcome.AWAITING_APPROVAL_DECLINED, declined.outcome)
        assertEquals(0, executor.performCalls)
    }

    @Test
    fun `ambiguous target and password target are refused before dispatch`() = runBlocking {
        val ambiguous = FakeExecutor(
            before = snapshotOf(node("Increment counter"), node("Increment counter"), at = 1_000),
            after = null,
        )
        val r1 = engine(ambiguous, FakeJournal()).run(tapRequest())
        assertEquals(ActionOutcome.BLOCKED, r1.outcome)
        assertEquals(0, ambiguous.performCalls)

        val password = FakeExecutor(
            before = snapshotOf(
                node("secret", password = true, editable = true)
                    .copy(contentDescription = "Increment counter"),
                at = 1_000,
            ),
            after = null,
        )
        val journal = FakeJournal()
        val r2 = engine(password, journal).run(
            tapRequest().copy(selector = Selector(contentDescription = "Increment counter")),
        )
        assertEquals(ActionOutcome.BLOCKED, r2.outcome)
        assertEquals(0, password.performCalls)
        assertTrue(journal.records.single().detail.contains("password"))
    }

    @Test
    fun `service unavailable and unsupported screen are honest blocks`() = runBlocking {
        val noService = FakeExecutor(before = null, after = null)
        val r1 = engine(noService, FakeJournal()).run(tapRequest())
        assertEquals(ActionOutcome.SERVICE_UNAVAILABLE, r1.outcome)
        assertEquals(AutomationState.NEEDS_SYSTEM_PERMISSION, r1.finalState)

        val unsupported = FakeExecutor(
            before = ScreenSnapshot(
                packageName = null, windowTitle = null, nodes = emptyList(),
                capturedAtMillis = 1_000, screenWidth = 1080, screenHeight = 2400,
                keyboardVisible = false,
            ),
            after = null,
        )
        val r2 = engine(unsupported, FakeJournal()).run(tapRequest(key = "k9"))
        assertEquals(ActionOutcome.BLOCKED, r2.outcome)
        assertEquals(0, unsupported.performCalls)
    }

    @Test
    fun `refused-before-effect dispatch is retryable, not uncertain`() = runBlocking {
        val executor = FakeExecutor(
            before = snapshotOf(node("Increment counter"), at = 1_000),
            after = snapshotOf(node("Counter: 1"), at = 1_000),
            performResult = PerformResult(
                false, refusedBeforeEffect = true, method = "fake",
                detail = "refused",
            ),
        )
        val eng = engine(executor, FakeJournal())
        val report = eng.run(tapRequest(key = "retry"))
        assertEquals(ActionOutcome.FAILED_NO_EFFECT, report.outcome)
        assertEquals(AttemptOutcome.FAILED_NO_EFFECT, eng.outcomeOf("retry"))
    }

    @Test
    fun `journal never contains the set-text payload`() = runBlocking {
        val executor = FakeExecutor(
            before = snapshotOf(node("field", editable = true), at = 1_000),
            after = snapshotOf(node("hello letsdive"), at = 1_000),
        )
        val journal = FakeJournal()
        val request = ActionRequest(
            verb = ActionVerb.SET_TEXT, kind = ActionKind.PREPARE_LOCAL_DRAFT,
            selector = Selector(text = "field"),
            textPayload = "hello letsdive",
            intendedResult = "field filled",
            postcondition = Postcondition.TextPresent("hello letsdive"),
            idempotencyKey = "type1",
        )
        // Selector text "field" must resolve uniquely in `before`.
        val report = engine(executor, journal).run(request)
        assertEquals(ActionOutcome.COMPLETED, report.outcome)
        val row = journal.records.single()
        assertTrue(!row.selectorSummary.contains("hello"))
        assertTrue(!row.detail.contains("hello"))
        assertTrue(!row.intendedResult.contains("hello"))
    }
}
