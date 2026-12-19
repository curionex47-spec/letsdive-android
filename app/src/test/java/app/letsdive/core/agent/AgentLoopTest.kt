package app.letsdive.core.agent

import app.letsdive.core.automation.NodeBounds
import app.letsdive.core.automation.NodeSnapshot
import app.letsdive.core.automation.ScreenSnapshot
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentLoopTest {

    private fun node(index: Int, label: String, editable: Boolean = false) = NodeSnapshot(
        index = index, depth = 1, text = label, contentDescription = null,
        className = "android.widget.Button", viewId = null,
        bounds = NodeBounds(0, index * 100, 200, index * 100 + 80),
        clickable = true, longClickable = false, editable = editable,
        scrollable = false, enabled = true, focused = false,
        password = false, visible = true,
    )

    private fun snapshot(vararg labels: String, pkg: String = "com.example") =
        ScreenSnapshot(
            packageName = pkg, windowTitle = null,
            nodes = labels.mapIndexed { i, l -> node(i, l, editable = l == "Message") },
            capturedAtMillis = System.currentTimeMillis(),
            screenWidth = 1080, screenHeight = 2400, keyboardVisible = false,
        )

    private class FakeDevice(
        var screens: MutableList<ScreenSnapshot>,
    ) : AgentDevice {
        val executed = mutableListOf<AgentAction>()
        val captions = mutableListOf<String?>()
        override fun observe(): ScreenSnapshot? =
            screens.getOrElse(0) { screens.lastOrNull() }
        override suspend fun visualise(action: AgentAction, snapshot: ScreenSnapshot) {}
        override suspend fun execute(
            action: AgentAction, snapshot: ScreenSnapshot,
        ): ExecuteOutcome {
            executed += action
            if (screens.size > 1) screens.removeAt(0)
            return ExecuteOutcome(true, "ok ${action.type}")
        }
        override fun caption(text: String?) {
            captions += text
        }
    }

    private fun loop(
        replies: List<String>,
        device: FakeDevice,
        review: ReviewGate = ReviewGate { _, _ -> ReviewDecision.Approved },
        controls: AgentControls = AgentControls(),
        stepLimit: Int = 30,
    ): AgentLoop {
        var i = 0
        val model = AgentModel { _, _ ->
            ModelReply.Text(replies.getOrElse(i++) { replies.last() })
        }
        return AgentLoop(
            model, device, review, controls, stepLimit,
            sleeper = {},
        )
    }

    @Test fun multiStepSuccess() = runBlocking {
        val device = FakeDevice(
            mutableListOf(
                snapshot("Search", "Home"),
                snapshot("Message", "Send"),
                snapshot("Sent", "Home"),
            ),
        )
        val result = loop(
            listOf(
                """{"action":"tap","element":0,"caption":"Opening Search"}""",
                """{"action":"set_text","element":0,"text":"hello","caption":"Typing"}""",
                """{"action":"done","caption":"Message prepared"}""",
            ),
            device,
        ).run("prepare a message")
        assertEquals(AgentState.DONE, result.finalState)
        assertEquals(2, device.executed.size)
        assertTrue(device.captions.contains("Opening Search"))
    }

    @Test fun invalidActionRepairsOnceThenSafeStops() = runBlocking {
        val device = FakeDevice(mutableListOf(snapshot("Search")))
        val result = loop(
            listOf("not json at all", """{"action":"teleport","caption":"x"}"""),
            device,
        ).run("do something")
        assertEquals(AgentState.FAILED, result.finalState)
        assertTrue(device.executed.isEmpty())
        assertTrue(result.summary.contains("nothing was tapped"))
    }

    @Test fun invalidThenRepairedSucceeds() = runBlocking {
        val device = FakeDevice(mutableListOf(snapshot("Search"), snapshot("Done screen")))
        val result = loop(
            listOf(
                "```json\n{\"action\":\"tap\"}\n```", // missing element -> invalid
                """{"action":"tap","element":0,"caption":"Tapping Search"}""",
                """{"action":"done","caption":"Done"}""",
            ),
            device,
        ).run("use the search control")
        assertEquals(AgentState.DONE, result.finalState)
        assertEquals(1, device.executed.size)
    }

    @Test fun confirmationGateBlocksSendUntilApproved() = runBlocking {
        val device = FakeDevice(
            mutableListOf(snapshot("Message", "Send"), snapshot("Sent")),
        )
        var reviewed = false
        val result = loop(
            listOf(
                """{"action":"tap","element":1,"caption":"Sending","external":"send"}""",
                """{"action":"done","caption":"Sent"}""",
            ),
            device,
            review = ReviewGate { _, summary ->
                reviewed = true
                assertTrue(summary.contains("Send"))
                ReviewDecision.Approved
            },
        ).run("send it")
        assertTrue(reviewed)
        assertEquals(AgentState.DONE, result.finalState)
        assertEquals(1, device.executed.size)
    }

    @Test fun confirmationDeclinedStopsWithoutSending() = runBlocking {
        val device = FakeDevice(mutableListOf(snapshot("Message", "Send")))
        val result = loop(
            listOf("""{"action":"tap","element":1,"caption":"Sending"}"""),
            device,
            review = ReviewGate { _, _ -> ReviewDecision.Stopped },
        ).run("send it")
        assertEquals(AgentState.STOPPED, result.finalState)
        assertTrue(device.executed.isEmpty())
    }

    @Test fun noStepLimitRunsUntilDone() = runBlocking {
        // Phase 11: max-steps removed. Even with a legacy limit passed,
        // the loop keeps going until the task is done.
        val screens = (0..12).map { snapshot("Item $it", "Next") }.toMutableList()
        val device = FakeDevice(screens)
        val replies = (0..7).map {
            """{"action":"scroll","direction":"up","caption":"Scrolling $it"}"""
        } + """{"action":"done","caption":"Finished reading"}"""
        val result = loop(replies, device, stepLimit = 5).run("read everything")
        assertEquals(AgentState.DONE, result.finalState)
        assertEquals(8, device.executed.size)
    }

    @Test fun loopDetectionSwitchesStrategyInsteadOfGivingUp() = runBlocking {
        val device = FakeDevice(
            (0..8).map { snapshot("Search", "Home") }.toMutableList(),
        )
        val result = loop(
            listOf(
                """{"action":"tap","element":0,"caption":"Tapping Search"}""",
                """{"action":"tap","element":0,"caption":"Tapping Search"}""",
                """{"action":"tap","element":0,"caption":"Tapping Search"}""",
                """{"action":"done","caption":"Found another way"}""",
            ),
            device,
        ).run("open search")
        assertEquals(AgentState.DONE, result.finalState)
        assertTrue(device.captions.any { it?.contains("another way") == true })
    }

    @Test fun stopControlHaltsBeforeActing() = runBlocking {
        val controls = AgentControls().apply { stopRequested = true }
        val device = FakeDevice(mutableListOf(snapshot("Search")))
        val result = loop(
            listOf("""{"action":"tap","element":0,"caption":"Tap"}"""),
            device, controls = controls,
        ).run("task")
        assertEquals(AgentState.STOPPED, result.finalState)
        assertTrue(device.executed.isEmpty())
    }

    @Test fun pauseThenResumeContinues() = runBlocking {
        val controls = AgentControls().apply { pauseRequested = true }
        val device = FakeDevice(mutableListOf(snapshot("Search"), snapshot("Results")))
        var sleeps = 0
        var i = 0
        val replies = listOf(
            """{"action":"tap","element":0,"caption":"Tap"}""",
            """{"action":"done","caption":"Done"}""",
        )
        val agentLoop = AgentLoop(
            AgentModel { _, _ -> ModelReply.Text(replies.getOrElse(i++) { replies.last() }) },
            device,
            ReviewGate { _, _ -> ReviewDecision.Approved },
            controls,
            sleeper = {
                sleeps++
                if (sleeps >= 2) controls.pauseRequested = false
            },
        )
        val result = agentLoop.run("task")
        assertEquals(AgentState.DONE, result.finalState)
        assertTrue(sleeps >= 2)
    }

    @Test fun protocolParsesFencedAndProseWrappedJson() {
        val fenced = AgentProtocol.parseAction(
            "Here you go:\n```json\n{\"action\":\"open_app\",\"app\":\"Settings\",\"caption\":\"Opening Settings\"}\n```",
        )
        assertTrue(fenced is ActionParseResult.Parsed)
        assertEquals(
            AgentActionType.OPEN_APP,
            (fenced as ActionParseResult.Parsed).action.type,
        )
        assertTrue(
            AgentProtocol.parseAction("""{"action":"tap"}""")
                is ActionParseResult.Invalid,
        )
        assertTrue(
            ConfirmationPolicy.requiresReview(
                AgentAction(AgentActionType.TAP, elementIndex = 1, caption = "x"),
                "Send",
            ),
        )
    }
}
