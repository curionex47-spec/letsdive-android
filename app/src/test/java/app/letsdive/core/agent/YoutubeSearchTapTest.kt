package app.letsdive.core.agent

import app.letsdive.core.automation.NodeBounds
import app.letsdive.core.automation.NodeSnapshot
import app.letsdive.core.automation.ScreenSnapshot
import app.letsdive.core.automation.Selector
import app.letsdive.core.automation.SelectorMatcher
import app.letsdive.core.automation.SelectorResult
import app.letsdive.core.automation.TapLadder
import app.letsdive.core.automation.TapStrategy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Owner device failure (2027-01-01, v1.6.0): YouTube opened, the
 * top-right Search button could not be clicked, the same tap
 * retried, then it said it can't. These fixtures simulate the
 * YouTube top bar as accessibility trees actually expose it:
 * icon-only contentDescription, clickable parent / labelled child,
 * duplicate "Search" labels on parent and child, voice-search mic,
 * feed cards whose titles contain "search".
 */
class YoutubeSearchTapTest {

    private fun node(
        index: Int,
        text: String? = null,
        desc: String? = null,
        viewId: String? = null,
        className: String = "android.widget.ImageView",
        bounds: NodeBounds,
        clickable: Boolean = false,
        editable: Boolean = false,
        focused: Boolean = false,
        parentIndex: Int = -1,
        hint: String? = null,
    ) = NodeSnapshot(
        index = index, depth = 2, text = text, contentDescription = desc,
        className = className, viewId = viewId, bounds = bounds,
        clickable = clickable, longClickable = false, editable = editable,
        scrollable = false, enabled = true, focused = focused,
        password = false, visible = true,
        parentIndex = parentIndex, hintText = hint,
    )

    private fun snapshot(nodes: List<NodeSnapshot>) = ScreenSnapshot(
        packageName = "com.google.android.youtube", windowTitle = null,
        nodes = nodes, capturedAtMillis = System.currentTimeMillis(),
        screenWidth = 1080, screenHeight = 2400, keyboardVisible = false,
    )

    /**
     * YouTube home top bar, 1080x2400: logo left; cast, notifications,
     * Search, profile right. Search = clickable unlabelled parent
     * (index 4) wrapping a non-clickable icon labelled "Search"
     * (index 5). A voice-search mic and a feed card titled with the
     * word "search" are present as traps.
     */
    private fun youtubeHome(): ScreenSnapshot {
        val nodes = mutableListOf(
            node(0, desc = "YouTube", bounds = NodeBounds(24, 90, 300, 210),
                clickable = true),
            node(1, desc = "Cast", bounds = NodeBounds(560, 90, 680, 210),
                clickable = true),
            node(2, desc = "Notifications",
                bounds = NodeBounds(690, 90, 810, 210), clickable = true),
            node(3, desc = "Voice search",
                bounds = NodeBounds(820, 90, 900, 210), clickable = true),
            // Search button: parent owns the click, no label.
            node(4, bounds = NodeBounds(905, 85, 1025, 215),
                className = "android.view.ViewGroup", clickable = true),
            // Icon child carries the label, not clickable.
            node(5, desc = "Search", bounds = NodeBounds(935, 115, 995, 185),
                parentIndex = 4),
            node(6, desc = "Account", bounds = NodeBounds(1025, 90, 1075, 210),
                clickable = true),
            node(7, text = "How to search anything on YouTube",
                className = "android.view.ViewGroup",
                bounds = NodeBounds(0, 300, 1080, 700), clickable = true),
        )
        // Feed full of clickable labelled cards below the header.
        for (i in 0 until 80) {
            val top = 720 + i * 420
            nodes += node(
                10 + i, text = "Video number $i about searching",
                className = "android.view.ViewGroup",
                bounds = NodeBounds(0, top, 1080, top + 380),
                clickable = true,
            )
        }
        return snapshot(nodes)
    }

    @Test
    fun `search affordance resolves icon to clickable ancestor`() {
        val home = youtubeHome()
        val target = ElementFinder.searchAffordance(home)
        assertNotNull(target)
        // The clickable parent, not the mic, not the feed card.
        assertEquals(4, target!!.index)
        assertTrue(target.clickable)
    }

    @Test
    fun `search affordance works when parent also labelled Search`() {
        val home = snapshot(
            listOf(
                node(0, desc = "Search", bounds = NodeBounds(900, 85, 1030, 215),
                    className = "android.view.ViewGroup", clickable = true),
                node(1, desc = "Search", bounds = NodeBounds(935, 115, 995, 185),
                    parentIndex = 0),
            ),
        )
        val candidates = ElementFinder.searchAffordanceCandidates(home)
        // One control cluster = one candidate.
        assertEquals(1, candidates.size)
        assertEquals(0, candidates.single().index)
    }

    @Test
    fun `selector with bounds hint resolves duplicate Search labels`() {
        // Parent and icon child both carry contentDescription
        // "Search": previously Ambiguous -> BLOCKED -> no tap at all.
        val home = snapshot(
            listOf(
                node(0, desc = "Search", bounds = NodeBounds(900, 85, 1030, 215),
                    className = "android.view.ViewGroup", clickable = true),
                node(1, desc = "Search", bounds = NodeBounds(935, 115, 995, 185),
                    parentIndex = 0),
                node(2, desc = "Search", bounds = NodeBounds(40, 2200, 200, 2320),
                    clickable = true),
            ),
        )
        val result = SelectorMatcher.resolve(
            home,
            Selector(
                contentDescription = "Search",
                coordinates = NodeBounds(935, 115, 995, 185),
            ),
            System.currentTimeMillis(),
        )
        assertTrue(result is SelectorResult.Unique)
        // Clickable parent of the picked cluster, not bottom nav.
        assertEquals(0, (result as SelectorResult.Unique).node.index)
    }

    @Test
    fun `distinct same label controls without hint stay ambiguous`() {
        val home = snapshot(
            listOf(
                node(0, text = "Delete", bounds = NodeBounds(0, 100, 300, 200),
                    clickable = true),
                node(1, text = "Delete", bounds = NodeBounds(0, 500, 300, 600),
                    clickable = true),
            ),
        )
        val result = SelectorMatcher.resolve(
            home, Selector(text = "Delete"), System.currentTimeMillis(),
        )
        assertTrue(result is SelectorResult.Ambiguous)
    }

    @Test
    fun `fast match finds icon only search`() {
        val home = youtubeHome()
        val result = FastMatch.matchNodes("search dabao", home)
        assertTrue(result is FastMatchResult.Matched)
        assertEquals(
            5, (result as FastMatchResult.Matched).match.index,
        )
    }

    @Test
    fun `screen listing shows Search before feed cards`() {
        val rendered = AgentProtocol.renderScreen(youtubeHome())
        assertTrue(rendered.contains("Search"))
        // Header chrome is listed, feed does not bury it past the cap.
        val searchAt = rendered.indexOf("Search")
        val feedAt = rendered.indexOf("Video number")
        assertTrue(searchAt >= 0 && (feedAt < 0 || searchAt < feedAt))
    }

    @Test
    fun `bounds clamp to visible display`() {
        // Icon running past the right edge and above the top.
        val bounds = NodeBounds(1000, -30, 1140, 150)
        val center = bounds.clampedCenter(1080, 2400)
        assertNotNull(center)
        assertTrue(center!!.first in 2..1078)
        assertTrue(center.second in 2..2398)
        // Fully off-screen: no invented point.
        assertNull(NodeBounds(1200, 100, 1400, 200).clampedCenter(1080, 2400))
        // Coordinate selector with partly off-screen bounds resolves
        // to the visible part instead of refusing.
        val result = SelectorMatcher.resolve(
            youtubeHome(), Selector(coordinates = bounds),
            System.currentTimeMillis(),
        )
        assertTrue(result is SelectorResult.Unique)
        val visible = (result as SelectorResult.Unique).node.bounds
        assertTrue(visible.right <= 1080 && visible.top >= 0)
    }

    @Test
    fun `tap ladder points never repeat`() {
        val bounds = NodeBounds(905, 85, 1025, 215)
        val center = TapLadder.pointFor(
            TapStrategy.GESTURE_CENTER, bounds, 1080, 2400,
        )
        val offset = TapLadder.pointFor(
            TapStrategy.GESTURE_OFFSET, bounds, 1080, 2400,
            triedPoints = listOfNotNull(center),
        )
        assertNotNull(center)
        assertNotNull(offset)
        assertNotEquals(center, offset)
        assertTrue(bounds.contains(offset!!.first, offset.second))
        // Vision point repeating a tried point gets nudged.
        val nudged = TapLadder.avoidRepeat(
            center!!, 1080, 2400, listOf(center),
        )
        assertNotNull(nudged)
        assertNotEquals(center, nudged)
        assertEquals(
            TapStrategy.GESTURE_CENTER,
            TapLadder.next(setOf(TapStrategy.SEMANTIC_CLICK)),
        )
        assertNull(TapLadder.next(TapLadder.RUNGS))
    }

    @Test
    fun `query field found by hint text`() {
        val searching = snapshot(
            listOf(
                node(0, bounds = NodeBounds(120, 85, 900, 215),
                    className = "android.widget.EditText",
                    editable = true, focused = true, hint = "Search YouTube"),
                node(1, desc = "Voice search",
                    bounds = NodeBounds(920, 85, 1030, 215), clickable = true),
            ),
        )
        assertEquals(0, ElementFinder.queryField(searching)?.index)
    }

    @Test
    fun `submit button is not the top bar search icon`() {
        val home = youtubeHome()
        assertNull(ElementFinder.submitButton(home))
    }

    // ---- end-to-end search flow with a failing tap ladder ----

    private class YoutubeDevice(
        /** Strategies that fail to open search, in order. */
        private val failingStrategies: Set<TapStrategy>,
    ) : AgentDevice {
        var screen: ScreenSnapshot
        val executed = mutableListOf<AgentAction>()
        val captions = mutableListOf<String?>()
        private val home: ScreenSnapshot
        private val searching: ScreenSnapshot
        private val typed: ScreenSnapshot
        private val results: ScreenSnapshot

        init {
            home = ScreenSnapshot(
                packageName = "com.google.android.youtube", windowTitle = null,
                nodes = listOf(
                    NodeSnapshot(
                        index = 4, depth = 2, text = null,
                        contentDescription = null,
                        className = "android.view.ViewGroup", viewId = null,
                        bounds = NodeBounds(905, 85, 1025, 215),
                        clickable = true, longClickable = false,
                        editable = false, scrollable = false, enabled = true,
                        focused = false, password = false, visible = true,
                    ),
                    NodeSnapshot(
                        index = 5, depth = 3, text = null,
                        contentDescription = "Search",
                        className = "android.widget.ImageView", viewId = null,
                        bounds = NodeBounds(935, 115, 995, 185),
                        clickable = false, longClickable = false,
                        editable = false, scrollable = false, enabled = true,
                        focused = false, password = false, visible = true,
                        parentIndex = 4,
                    ),
                ),
                capturedAtMillis = System.currentTimeMillis(),
                screenWidth = 1080, screenHeight = 2400,
                keyboardVisible = false,
            )
            fun fieldScreen(text: String?) = ScreenSnapshot(
                packageName = "com.google.android.youtube", windowTitle = null,
                nodes = listOf(
                    NodeSnapshot(
                        index = 0, depth = 2, text = text,
                        contentDescription = null,
                        className = "android.widget.EditText", viewId = null,
                        bounds = NodeBounds(120, 85, 900, 215),
                        clickable = true, longClickable = false,
                        editable = true, scrollable = false, enabled = true,
                        focused = true, password = false, visible = true,
                        hintText = "Search YouTube",
                    ),
                ),
                capturedAtMillis = System.currentTimeMillis(),
                screenWidth = 1080, screenHeight = 2400,
                keyboardVisible = true,
            )
            searching = fieldScreen("")
            typed = fieldScreen("lofi beats")
            results = ScreenSnapshot(
                packageName = "com.google.android.youtube", windowTitle = null,
                nodes = listOf(
                    NodeSnapshot(
                        index = 0, depth = 2, text = "lofi beats",
                        contentDescription = null,
                        className = "android.widget.TextView", viewId = null,
                        bounds = NodeBounds(120, 85, 900, 215),
                        clickable = true, longClickable = false,
                        editable = false, scrollable = false, enabled = true,
                        focused = false, password = false, visible = true,
                    ),
                    NodeSnapshot(
                        index = 1, depth = 2, text = "Lofi beats to relax",
                        contentDescription = null,
                        className = "android.view.ViewGroup", viewId = null,
                        bounds = NodeBounds(0, 300, 1080, 700),
                        clickable = true, longClickable = false,
                        editable = false, scrollable = false, enabled = true,
                        focused = false, password = false, visible = true,
                    ),
                ),
                capturedAtMillis = System.currentTimeMillis(),
                screenWidth = 1080, screenHeight = 2400,
                keyboardVisible = false,
            )
            screen = home
        }

        override fun observe(): ScreenSnapshot = screen
        override suspend fun visualise(
            action: AgentAction, snapshot: ScreenSnapshot,
        ) {}
        override fun caption(text: String?) {
            captions += text
        }

        override suspend fun execute(
            action: AgentAction, snapshot: ScreenSnapshot,
        ): ExecuteOutcome {
            executed += action
            return when (action.type) {
                AgentActionType.TAP -> {
                    val strategy = action.tapStrategy ?: TapStrategy.AUTO
                    if (strategy in failingStrategies) {
                        // Dispatched but search did not open.
                        ExecuteOutcome(false, "UNCERTAIN via ${strategy.name}")
                    } else {
                        screen = searching
                        ExecuteOutcome(true, "ok via ${strategy.name}")
                    }
                }
                AgentActionType.SET_TEXT -> {
                    screen = typed
                    ExecuteOutcome(true, "typed")
                }
                AgentActionType.SUBMIT -> {
                    screen = results
                    ExecuteOutcome(true, "submitted")
                }
                AgentActionType.SCROLL -> ExecuteOutcome(true, "scrolled")
                else -> ExecuteOutcome(true, "ok ${action.type}")
            }
        }
    }

    private fun runSearch(
        device: YoutubeDevice,
        task: String = "open youtube and search lofi beats",
    ): AgentRunResult =
        runBlocking {
            var modelCalled = false
            val loop = AgentLoop(
                AgentModel { _, _ ->
                    modelCalled = true
                    ModelReply.Text("""{"action":"done","caption":"model"}""")
                },
                device,
                ReviewGate { _, _ -> ReviewDecision.Approved },
                sleeper = {},
            )
            val result = loop.run(task)
            assertFalse("model must not be needed", modelCalled)
            result
        }

    @Test
    fun `search opens on semantic click first try`() {
        val device = YoutubeDevice(failingStrategies = emptySet())
        val result = runSearch(device)
        assertEquals(AgentState.DONE, result.finalState)
        val taps = device.executed.filter { it.type == AgentActionType.TAP }
        assertEquals(1, taps.size)
        assertEquals(TapStrategy.SEMANTIC_CLICK, taps.single().tapStrategy)
        assertEquals(
            listOf(
                AgentActionType.TAP, AgentActionType.SET_TEXT,
                AgentActionType.SUBMIT,
            ),
            device.executed.map { it.type },
        )
    }

    @Test
    fun `failed semantic click escalates to gesture centre not same tap`() {
        val device = YoutubeDevice(
            failingStrategies = setOf(TapStrategy.SEMANTIC_CLICK),
        )
        val result = runSearch(device)
        assertEquals(AgentState.DONE, result.finalState)
        val taps = device.executed.filter { it.type == AgentActionType.TAP }
        assertEquals(
            listOf(TapStrategy.SEMANTIC_CLICK, TapStrategy.GESTURE_CENTER),
            taps.map { it.tapStrategy },
        )
        // No identical attempt repeated.
        assertEquals(taps.size, taps.map { it.signature }.distinct().size)
    }

    @Test
    fun `failed centre escalates to offset point`() {
        val device = YoutubeDevice(
            failingStrategies = setOf(
                TapStrategy.SEMANTIC_CLICK, TapStrategy.GESTURE_CENTER,
            ),
        )
        val result = runSearch(device)
        assertEquals(AgentState.DONE, result.finalState)
        val taps = device.executed.filter { it.type == AgentActionType.TAP }
        assertEquals(
            listOf(
                TapStrategy.SEMANTIC_CLICK, TapStrategy.GESTURE_CENTER,
                TapStrategy.GESTURE_OFFSET,
            ),
            taps.map { it.tapStrategy },
        )
    }

    @Test
    fun `click search button shape opens search without typing`() {
        val plan = FastPathParser.parse(
            "open youtube and click the search button",
        )
        assertNotNull(plan)
        assertTrue(plan!!.openSearchOnly)
        assertEquals("com.google.android.youtube", plan.appPackage)
        assertTrue(
            FastPathParser.parse("tap the search icon")!!.openSearchOnly,
        )
        val device = YoutubeDevice(
            failingStrategies = setOf(TapStrategy.SEMANTIC_CLICK),
        )
        val result = runSearch(
            device, "open youtube and click the search button",
        )
        assertEquals(AgentState.DONE, result.finalState)
        assertTrue(result.summary.contains("Search is open"))
        // Ladder escalated, nothing typed or submitted.
        assertEquals(
            listOf(TapStrategy.SEMANTIC_CLICK, TapStrategy.GESTURE_CENTER),
            device.executed.map { it.tapStrategy },
        )
    }

    @Test
    fun `model repeating failed tap gets offset strategy`() = runBlocking {
        // Generic (non-fast-path) task: model taps element 0, it
        // fails, model repeats the identical action. The loop must
        // escalate strategy instead of executing the same tap again.
        val screen = snapshot(
            listOf(
                node(0, desc = "Search", bounds = NodeBounds(900, 85, 1030, 215),
                    clickable = true),
            ),
        )
        val executed = mutableListOf<AgentAction>()
        var tapCount = 0
        val device = object : AgentDevice {
            override fun observe(): ScreenSnapshot = screen
            override suspend fun visualise(
                action: AgentAction, snapshot: ScreenSnapshot,
            ) {}
            override fun caption(text: String?) {}
            override suspend fun execute(
                action: AgentAction, snapshot: ScreenSnapshot,
            ): ExecuteOutcome {
                executed += action
                tapCount++
                return if (tapCount == 1) {
                    ExecuteOutcome(false, "UNCERTAIN: no change")
                } else {
                    ExecuteOutcome(true, "ok")
                }
            }
        }
        var i = 0
        val replies = listOf(
            """{"action":"tap","element":0,"caption":"Tapping Search"}""",
            """{"action":"tap","element":0,"caption":"Tapping Search"}""",
            """{"action":"done","caption":"Search opened"}""",
        )
        val loop = AgentLoop(
            AgentModel { _, _ ->
                ModelReply.Text(replies.getOrElse(i++) { replies.last() })
            },
            device,
            ReviewGate { _, _ -> ReviewDecision.Approved },
            sleeper = {},
        )
        val result = loop.run("tap the search control")
        assertEquals(AgentState.DONE, result.finalState)
        assertEquals(2, executed.size)
        assertNull(executed[0].tapStrategy)
        assertEquals(TapStrategy.GESTURE_OFFSET, executed[1].tapStrategy)
    }
}
