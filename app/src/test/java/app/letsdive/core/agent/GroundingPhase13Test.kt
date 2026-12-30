package app.letsdive.core.agent

import app.letsdive.core.automation.NodeBounds
import app.letsdive.core.automation.NodeSnapshot
import app.letsdive.core.automation.ScreenCapability
import app.letsdive.core.automation.ScreenSnapshot
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 13 simulated-screen fixtures: YouTube Shorts sparse tree,
 * splash wait, vision grounding, search flow, WhatsApp open,
 * play-video tap centre, music click. Device behaviour stays NOT RUN
 * until the owner tests on his Realme; these prove the decision
 * logic and loop wiring.
 */
class GroundingPhase13Test {

    private fun node(
        index: Int,
        label: String?,
        clickable: Boolean = true,
        editable: Boolean = false,
        bounds: NodeBounds = NodeBounds(0, index * 100, 200, index * 100 + 80),
    ) = NodeSnapshot(
        index = index, depth = 1, text = label, contentDescription = null,
        className = "android.widget.Button", viewId = null,
        bounds = bounds, clickable = clickable, longClickable = false,
        editable = editable, scrollable = false, enabled = true,
        focused = false, password = false, visible = true,
    )

    private fun snapshot(
        pkg: String?,
        nodes: List<NodeSnapshot>,
    ) = ScreenSnapshot(
        packageName = pkg, windowTitle = null, nodes = nodes,
        capturedAtMillis = System.currentTimeMillis(),
        screenWidth = 1080, screenHeight = 2400, keyboardVisible = false,
    )

    /** YouTube Shorts as captured on device: package, ~no semantics. */
    private fun shortsSnapshot() = snapshot(
        "com.google.android.youtube",
        listOf(node(0, null, clickable = false)),
    )

    @Test fun shortsTreeIsUnsupportedButNotADeadEnd() {
        val shorts = shortsSnapshot()
        assertEquals(ScreenCapability.UNSUPPORTED, shorts.capability)
        // First: wait for splash/transition to settle.
        assertEquals(
            Grounding.Route.WAIT_AND_REOBSERVE,
            Grounding.route(shorts, waitedMillis = 0, visionAvailable = true),
        )
        // Settled + sharing + vision: ground from the frame.
        assertEquals(
            Grounding.Route.VISION,
            Grounding.route(
                shorts,
                waitedMillis = Grounding.STABLE_WAIT_MILLIS,
                visionAvailable = true,
            ),
        )
        // No vision route: recover (back/home), never bare dead-end.
        assertEquals(
            Grounding.Route.RECOVER,
            Grounding.route(
                shorts,
                waitedMillis = Grounding.STABLE_WAIT_MILLIS,
                visionAvailable = false,
            ),
        )
    }

    @Test fun labelledScreenUsesSemantics() {
        val home = snapshot(
            "com.google.android.youtube",
            listOf(node(0, "Search"), node(1, "Home")),
        )
        assertEquals(
            Grounding.Route.SEMANTIC,
            Grounding.route(home, waitedMillis = 0, visionAvailable = false),
        )
        assertTrue(Grounding.semanticsUsable(home))
    }

    @Test fun visionTargetFractionsMapToExactCentre() {
        // Search icon top-right of a 1080x2400 screen.
        val target = Grounding.parseVisionTarget(
            """{"found":true,"label":"Search","x":0.92,"y":0.06,"confidence":0.9}""",
            frameWidth = 540, frameHeight = 1200,
            screenWidth = 1080, screenHeight = 2400,
        )
        assertNotNull(target)
        assertEquals("Search", target!!.label)
        assertEquals(993, target.x)
        assertEquals(144, target.y)
    }

    @Test fun visionTargetFramePixelsScaleUp() {
        // Model answered in downscaled-frame pixels instead.
        val target = Grounding.parseVisionTarget(
            """{"found":true,"label":"Play","x":270,"y":600}""",
            frameWidth = 540, frameHeight = 1200,
            screenWidth = 1080, screenHeight = 2400,
        )
        assertNotNull(target)
        assertEquals(540, target!!.x)
        assertEquals(1200, target.y)
    }

    @Test fun visionTargetRejectsNotFoundAndOffScreen() {
        assertNull(
            Grounding.parseVisionTarget(
                """{"found":false,"reason":"no search icon"}""",
                540, 1200, 1080, 2400,
            ),
        )
        assertNull(
            Grounding.parseVisionTarget(
                """{"found":true,"label":"X","x":900,"y":600}""",
                540, 1200, 1080, 2400,
            ),
        )
        assertNull(
            Grounding.parseVisionTarget(
                "I cannot see anything", 540, 1200, 1080, 2400,
            ),
        )
    }

    @Test fun visionTargetToleratesProseAroundJson() {
        val target = Grounding.parseVisionTarget(
            "The video is here: {\"found\":true,\"label\":\"short video\"," +
                "\"x\":0.5,\"y\":0.5} tap it",
            540, 1200, 1080, 2400,
        )
        assertNotNull(target)
        assertEquals(540, target!!.x)
        assertEquals(1200, target.y)
    }

    // ---- loop-level fixtures ----

    /**
     * Screens advance on execute, or after [observesBeforeAdvance]
     * observations (splash -> content while the loop waits).
     */
    private class FixtureDevice(
        screens: List<Pair<ScreenSnapshot, Int>>,
        override val visionAvailable: Boolean,
        var visionTarget: Grounding.VisionTarget?,
    ) : AgentDevice {
        private val queue = screens.toMutableList()
        private var observesLeft = queue.firstOrNull()?.second ?: 0
        val executed = mutableListOf<AgentAction>()
        val visualised = mutableListOf<AgentAction>()

        override fun observe(): ScreenSnapshot? {
            val current = queue.firstOrNull()?.first ?: return null
            if (queue.size > 1 && --observesLeft <= 0) {
                queue.removeAt(0)
                observesLeft = queue.first().second
            }
            return current
        }

        private fun advance() {
            if (queue.size > 1) {
                queue.removeAt(0)
                observesLeft = queue.first().second
            }
        }
        override suspend fun visualise(
            action: AgentAction,
            snapshot: ScreenSnapshot,
        ) {
            visualised += action
        }

        override suspend fun execute(
            action: AgentAction,
            snapshot: ScreenSnapshot,
        ): ExecuteOutcome {
            executed += action
            advance()
            return ExecuteOutcome(true, "ok ${action.type}")
        }

        override fun caption(text: String?) = Unit

        override suspend fun visionGround(
            task: String,
            history: List<String>,
        ): Grounding.VisionTarget? = visionTarget
    }

    private fun loopWith(
        device: FixtureDevice,
        replies: List<String>,
    ): AgentLoop {
        var i = 0
        var now = 0L
        return AgentLoop(
            model = AgentModel { _, _ ->
                ModelReply.Text(replies.getOrElse(i++) { replies.last() })
            },
            device = device,
            reviewGate = ReviewGate { _, _ -> ReviewDecision.Approved },
            clock = { now },
            sleeper = { now += it },
        )
    }

    @Test fun shortsVisionTapThenSearchFlow() = runBlocking {
        // Shorts (empty tree) -> vision taps Search -> search field
        // appears -> model types query -> submit -> done.
        val searchScreen = snapshot(
            "com.google.android.youtube",
            listOf(
                node(0, "Search YouTube", editable = true),
                node(1, "Search"),
            ),
        )
        val results = snapshot(
            "com.google.android.youtube",
            listOf(node(0, "Techno Gamer"), node(1, "Home")),
        )
        val device = FixtureDevice(
            screens = listOf(
                shortsSnapshot() to 100,
                searchScreen to 100,
                results to 100,
            ),
            visionAvailable = true,
            visionTarget = Grounding.VisionTarget("Search", 993, 144),
        )
        val result = loopWith(
            device,
            listOf(
                """{"action":"set_text","element":0,"text":"Techno Gamer","caption":"Typing"}""",
                """{"action":"submit","caption":"Searching"}""",
                """{"action":"done","caption":"Results on screen"}""",
            ),
        ).run("search Techno Gamer")
        assertEquals(AgentState.DONE, result.finalState)
        val visionTap = device.executed.first()
        assertEquals(AgentActionType.TAP, visionTap.type)
        assertEquals(993, visionTap.targetX)
        assertEquals(144, visionTap.targetY)
        assertEquals("Search", visionTap.targetLabel)
        // Cursor travelled to the exact centre before the tap.
        assertEquals(993, device.visualised.first().targetX)
    }

    @Test fun splashWaitsThenSemanticsArrive() = runBlocking {
        // Splash (empty) for a few polls, then the real tree: the
        // loop must wait, not declare unreadable.
        val splash = snapshot(null, emptyList())
        val chats = snapshot(
            "com.whatsapp",
            listOf(node(0, "Chats"), node(1, "Search")),
        )
        val device = FixtureDevice(
            screens = listOf(splash to 3, chats to 100),
            visionAvailable = false,
            visionTarget = null,
        )
        val result = loopWith(
            device,
            listOf("""{"action":"done","caption":"WhatsApp open"}"""),
        ).run("open WhatsApp")
        assertEquals(AgentState.DONE, result.finalState)
    }

    @Test fun playShortVideoTapsCentre() = runBlocking {
        val playing = snapshot(
            "com.google.android.youtube",
            listOf(node(0, "Pause"), node(1, "Like")),
        )
        val device = FixtureDevice(
            screens = listOf(shortsSnapshot() to 100, playing to 100),
            visionAvailable = true,
            visionTarget = Grounding.VisionTarget(
                "short video", 540, 1200,
            ),
        )
        val result = loopWith(
            device,
            listOf("""{"action":"done","caption":"Playing the short"}"""),
        ).run("tap this short to play it")
        assertEquals(AgentState.DONE, result.finalState)
        assertEquals(540, device.executed.first().targetX)
        assertEquals(1200, device.executed.first().targetY)
    }

    @Test fun musicClickViaVision() = runBlocking {
        val player = snapshot(
            "com.spotify.music",
            listOf(node(0, "Pause"), node(1, "Next")),
        )
        val device = FixtureDevice(
            screens = listOf(
                snapshot(
                    "com.spotify.music",
                    listOf(node(0, null, clickable = false)),
                ) to 100,
                player to 100,
            ),
            visionAvailable = true,
            visionTarget = Grounding.VisionTarget("Play button", 540, 1800),
        )
        val result = loopWith(
            device,
            listOf("""{"action":"done","caption":"Music playing"}"""),
        ).run("play the music")
        assertEquals(AgentState.DONE, result.finalState)
        assertEquals("Play button", device.executed.first().targetLabel)
    }

    @Test fun unreadableWithoutVisionRecoversWithPlainReason() =
        runBlocking {
            val device = FixtureDevice(
                screens = listOf(shortsSnapshot() to 100),
                visionAvailable = false,
                visionTarget = null,
            )
            val result = loopWith(
                device,
                listOf("""{"action":"done","caption":"x"}"""),
            ).run("search something")
            assertEquals(AgentState.FAILED, result.finalState)
            // Recovery tried (back) before stopping, plain reason.
            assertTrue(
                device.executed.any { it.type == AgentActionType.BACK },
            )
            assertTrue(result.summary.contains("screen sharing"))
        }

    @Test fun coordinateTapNeedsLabel() {
        val bare = AgentProtocol.parseAction(
            """{"action":"tap","x":100,"y":200,"caption":"tap"}""",
        )
        assertTrue(bare is ActionParseResult.Invalid)
        val labelled = AgentProtocol.parseAction(
            """{"action":"tap","x":100,"y":200,"target":"Search","caption":"tap"}""",
        )
        assertTrue(labelled is ActionParseResult.Parsed)
    }
}
