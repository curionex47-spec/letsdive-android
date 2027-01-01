package app.letsdive.core.agent

import app.letsdive.core.automation.LeaseOwner
import app.letsdive.core.automation.LeaseVerdict
import app.letsdive.core.automation.NodeBounds
import app.letsdive.core.automation.NodeSnapshot
import app.letsdive.core.automation.ScreenSnapshot
import app.letsdive.core.automation.SeenTarget
import app.letsdive.core.automation.TakeoverGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class V2BatchSteeringTest {

    private fun node(index: Int, desc: String, x: Int = 900) = NodeSnapshot(
        index = index, depth = 1, text = null, contentDescription = desc,
        className = "android.widget.ImageButton", viewId = null,
        bounds = NodeBounds(x, 40, x + 140, 160),
        clickable = true, longClickable = false, editable = false,
        scrollable = false, enabled = true, focused = false,
        password = false, visible = true,
    )

    private fun snapshot(vararg nodes: NodeSnapshot) = ScreenSnapshot(
        packageName = "com.example.app", windowTitle = "Home",
        nodes = nodes.toList(), capturedAtMillis = 0,
        screenWidth = 1080, screenHeight = 2400, keyboardVisible = false,
    )

    private class FakePorts(
        val screens: ArrayDeque<ScreenSnapshot?>,
    ) : BatchPorts {
        val performed = mutableListOf<BatchStep>()
        var now = 0L
        var onPerform: (() -> Unit)? = null
        override fun observe(): ScreenSnapshot? =
            if (screens.size > 1) screens.removeFirst() else screens.firstOrNull()
        override fun perform(
            step: BatchStep,
            seen: SeenTarget?,
            tapPoint: Pair<Int, Int>?,
        ): String? {
            performed += step
            onPerform?.invoke()
            return null
        }
        override fun sleep(millis: Long) { now += millis }
        override fun nowMillis(): Long = now
    }

    private fun runner(
        ports: FakePorts,
        gate: TakeoverGate = TakeoverGate(),
    ): BatchRunner {
        val lease = (gate.acquire(LeaseOwner.OWNER_TASK, "run", 0)
            as LeaseVerdict.Granted).lease
        return BatchRunner(ports, gate, lease)
    }

    @Test
    fun `batch re-grounds each label step on fresh screens`() {
        val ports = FakePorts(
            ArrayDeque(
                listOf(
                    snapshot(node(0, "Search")),
                    snapshot(node(0, "Search")),
                    snapshot(node(0, "Search YouTube", x = 100)),
                    snapshot(node(0, "Search YouTube", x = 100)),
                ),
            ),
        )
        val outcome = runner(ports).run(
            listOf(
                BatchStep(BatchVerb.TAP, label = "khojo"),
                BatchStep(BatchVerb.TAP, label = "Search YouTube"),
            ),
        )
        assertTrue(outcome.summary(), outcome.allDone)
        assertEquals(2, ports.performed.size)
    }

    @Test
    fun `batch stops on stale and later steps are not run`() {
        // Resolve sees Search; live re-read sees it gone.
        val ports = FakePorts(
            ArrayDeque(
                listOf(
                    snapshot(node(0, "Search")),
                    snapshot(node(0, "Home")),
                ),
            ),
        )
        val outcome = runner(ports).run(
            listOf(
                BatchStep(BatchVerb.TAP, label = "Search"),
                BatchStep(BatchVerb.TAP, label = "Home"),
            ),
        )
        assertTrue(outcome.stoppedEarly)
        val first = outcome.results[0] as BatchStepResult.Refused
        assertEquals(BatchRefusal.STALE_SCREEN, first.code)
        assertTrue(outcome.results[1] is BatchStepResult.NotRun)
        assertTrue(ports.performed.isEmpty())
    }

    @Test
    fun `stop during batch withholds remaining taps`() {
        val gate = TakeoverGate()
        val ports = FakePorts(
            ArrayDeque(
                listOf(
                    snapshot(node(0, "Search")),
                    snapshot(node(0, "Search")),
                    snapshot(node(0, "Home")),
                    snapshot(node(0, "Home")),
                ),
            ),
        )
        ports.onPerform = { gate.takeover() }
        val outcome = runner(ports, gate).run(
            listOf(
                BatchStep(BatchVerb.TAP, label = "Search"),
                BatchStep(BatchVerb.TAP, label = "Home"),
            ),
        )
        assertEquals(1, ports.performed.size)
        val second = outcome.results[1] as BatchStepResult.Refused
        assertEquals(BatchRefusal.USER_TAKEOVER, second.code)
    }

    @Test
    fun `batch waits for label appearance then gives up honestly`() {
        val ports = FakePorts(
            ArrayDeque(
                listOf(
                    snapshot(node(0, "Home")),
                    snapshot(node(0, "Home")),
                    snapshot(node(0, "Search")),
                    snapshot(node(0, "Search")),
                ),
            ),
        )
        val outcome = runner(ports).run(
            listOf(BatchStep(BatchVerb.TAP, label = "Search", waitMillis = 1_000)),
        )
        assertTrue(outcome.summary(), outcome.allDone)

        val neverPorts = FakePorts(ArrayDeque(listOf(snapshot(node(0, "Home")))))
        val never = runner(neverPorts).run(
            listOf(BatchStep(BatchVerb.TAP, label = "Search", waitMillis = 300)),
        )
        val refused = never.results[0] as BatchStepResult.Refused
        assertEquals(BatchRefusal.TARGET_GONE, refused.code)
        assertTrue(neverPorts.performed.isEmpty())
    }

    @Test
    fun `ambiguous batch label refuses without tapping`() {
        val ports = FakePorts(
            ArrayDeque(
                listOf(
                    snapshot(node(0, "Search", x = 0), node(1, "Search", x = 900)),
                ),
            ),
        )
        val outcome = runner(ports).run(
            listOf(BatchStep(BatchVerb.TAP, label = "Search")),
        )
        val refused = outcome.results[0] as BatchStepResult.Refused
        assertEquals(BatchRefusal.AMBIGUOUS, refused.code)
        assertTrue(ports.performed.isEmpty())
    }

    // ---- Steering ----

    @Test
    fun `steer states withdraw and edit only before consumption`() {
        val queue = SteerQueue()
        val msg = queue.receive("  play lofi instead  ", 10)!!
        assertEquals(SteerState.RECEIVED, msg.state)
        assertEquals("play lofi instead", msg.text)
        assertTrue(queue.markAdded(msg.id))
        assertTrue(queue.markQueued(msg.id))
        assertFalse(queue.mayFinish())
        assertTrue(queue.edit(msg.id, "play jazz instead"))
        val consumed = queue.consumePending()
        assertEquals(listOf("play jazz instead"), consumed.map { it.text })
        assertTrue(queue.mayFinish())
        assertFalse(queue.withdraw(msg.id))
        assertFalse(queue.edit(msg.id, "too late"))
    }

    @Test
    fun `withdrawn steer does not block finish and is not consumed`() {
        val queue = SteerQueue()
        val msg = queue.receive("skip this", 0)!!
        queue.markQueued(msg.id)
        assertTrue(queue.withdraw(msg.id))
        assertTrue(queue.mayFinish())
        assertTrue(queue.consumePending().isEmpty())
        assertEquals(
            SteerState.WITHDRAWN,
            queue.snapshot().single().state,
        )
    }

    @Test
    fun `agent controls amend drain keeps old behaviour with states`() {
        val controls = AgentControls()
        val msg = controls.amend("correct the city")!!
        assertEquals(SteerState.QUEUED, msg.state)
        assertEquals(listOf("correct the city"), controls.drainAmendments())
        assertTrue(controls.drainAmendments().isEmpty())
        controls.requestStop()
        assertTrue(controls.stopRequested)
        val epochAfterStop = controls.takeoverGate.epoch
        controls.reset()
        assertFalse(controls.stopRequested)
        // Epoch never rewinds on reset.
        assertEquals(epochAfterStop, controls.takeoverGate.epoch)
    }
}
