package app.letsdive.core.agent

import app.letsdive.core.automation.NodeBounds
import app.letsdive.core.automation.NodeSnapshot
import app.letsdive.core.automation.ScreenSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FastMatchTest {

    private fun matched(result: FastMatchResult): LabelMatch {
        assertTrue("expected Matched, was $result", result is FastMatchResult.Matched)
        return (result as FastMatchResult.Matched).match
    }

    @Test
    fun `exact beats normalized and prefix`() {
        val m = matched(
            FastMatch.match("Search", listOf("search", "Search", "Search now")),
        )
        assertEquals(1, m.index)
        assertEquals(MatchTier.EXACT, m.tier)
    }

    @Test
    fun `normalized exact folds case and punctuation`() {
        val m = matched(FastMatch.match("sign in!", listOf("Home", "Sign In")))
        assertEquals(1, m.index)
        assertEquals(MatchTier.NORMALIZED_EXACT, m.tier)
    }

    @Test
    fun `token set ignores word order`() {
        val m = matched(
            FastMatch.match("settings wifi", listOf("WiFi settings", "Bluetooth")),
        )
        assertEquals(0, m.index)
        assertEquals(MatchTier.TOKEN_SET, m.tier)
    }

    @Test
    fun `prefix prefers the closer label`() {
        val m = matched(
            FastMatch.match(
                "search",
                listOf("Search the whole internet now", "Search now"),
            ),
        )
        assertEquals(1, m.index)
        assertEquals(MatchTier.PREFIX, m.tier)
    }

    @Test
    fun `all tokens contained and substring tiers`() {
        val contained = matched(
            FastMatch.match("wifi settings", listOf("Open WiFi and network settings")),
        )
        assertEquals(MatchTier.ALL_TOKENS_CONTAINED, contained.tier)
        val substring = matched(
            FastMatch.match("earch", listOf("Search")),
        )
        assertEquals(MatchTier.SUBSTRING, substring.tier)
    }

    @Test
    fun `token overlap needs half the query words`() {
        val m = matched(
            FastMatch.match(
                "lofi beats relax",
                listOf("Lofi beats to study", "Cooking show"),
            ),
        )
        assertEquals(0, m.index)
        assertEquals(MatchTier.TOKEN_OVERLAP, m.tier)
        assertEquals(
            FastMatchResult.NoMatch,
            FastMatch.match("lofi beats relax chill", listOf("Lofi only")),
        )
    }

    @Test
    fun `fuzzy edit tolerates a small typo only`() {
        val m = matched(FastMatch.match("searh", listOf("Search", "Settings")))
        assertEquals(0, m.index)
        assertEquals(MatchTier.FUZZY_EDIT, m.tier)
        assertEquals(
            FastMatchResult.NoMatch,
            FastMatch.match("xyzzy", listOf("Search", "Settings")),
        )
    }

    @Test
    fun `ties are rejected as ambiguous never first wins`() {
        val result = FastMatch.match(
            "delete", listOf("Delete", "Delete", "Cancel"),
        )
        assertTrue(result is FastMatchResult.Ambiguous)
        val candidates = (result as FastMatchResult.Ambiguous).candidates
        assertEquals(listOf(0, 1), candidates.map { it.index })
    }

    @Test
    fun `blank query and blank labels never match`() {
        assertEquals(FastMatchResult.NoMatch, FastMatch.match("  ", listOf("Search")))
        assertEquals(FastMatchResult.NoMatch, FastMatch.match("search", listOf("", "  ")))
        assertEquals(FastMatchResult.NoMatch, FastMatch.match("search", emptyList()))
    }

    @Test
    fun `hinglish action words fold to the english label`() {
        assertEquals(
            0,
            matched(FastMatch.match("khojo dabao", listOf("Search", "Home"))).index,
        )
        assertEquals(
            1,
            matched(FastMatch.match("bhejo", listOf("Cancel", "Send"))).index,
        )
        assertEquals(
            0,
            matched(FastMatch.match("wapas jao", listOf("Back", "Next"))).index,
        )
        assertEquals("search", FastMatch.normalize("Please khojo!"))
    }

    @Test
    fun `devanagari words fold to the english label`() {
        assertEquals(
            0,
            matched(FastMatch.match("खोजें पर टैप करो", listOf("Search", "Home"))).index,
        )
        assertEquals(
            1,
            matched(FastMatch.match("सेटिंग्स खोलो", listOf("Photos", "Settings"))).index,
        )
        assertEquals(
            0,
            matched(FastMatch.match("भेजो", listOf("Send", "Cancel"))).index,
        )
        assertEquals("settings", FastMatch.normalize("सेटिंग्स"))
    }

    @Test
    fun `numbered choice parses english forms`() {
        assertEquals(2, FastMatch.parseNumberedChoice("tap number three", 5))
        assertEquals(0, FastMatch.parseNumberedChoice("number 1", 5))
        assertEquals(1, FastMatch.parseNumberedChoice("the second one", 5))
        assertEquals(3, FastMatch.parseNumberedChoice("4th wala", 5))
        assertEquals(0, FastMatch.parseNumberedChoice("first", 3))
    }

    @Test
    fun `numbered choice parses hindi and devanagari forms`() {
        assertEquals(2, FastMatch.parseNumberedChoice("teesra wala", 5))
        assertEquals(1, FastMatch.parseNumberedChoice("number do", 5))
        assertEquals(4, FastMatch.parseNumberedChoice("paanchva", 5))
        assertEquals(2, FastMatch.parseNumberedChoice("तीसरा", 5))
        assertEquals(2, FastMatch.parseNumberedChoice("नंबर तीन", 5))
        assertEquals(2, FastMatch.parseNumberedChoice("number ३", 5))
        assertEquals(0, FastMatch.parseNumberedChoice("पहला वाला", 5))
    }

    @Test
    fun `numbered choice rejects missing out of range and conflicting`() {
        assertNull(FastMatch.parseNumberedChoice("tap search", 5))
        assertNull(FastMatch.parseNumberedChoice("number nine", 5))
        assertNull(FastMatch.parseNumberedChoice("number 0", 5))
        assertNull(FastMatch.parseNumberedChoice("two or three", 5))
        assertNull(FastMatch.parseNumberedChoice("number two", 0))
        // Same number repeated is still one clear choice.
        assertEquals(1, FastMatch.parseNumberedChoice("two, number two", 5))
    }

    private fun node(
        index: Int,
        label: String?,
        clickable: Boolean = true,
        editable: Boolean = false,
        enabled: Boolean = true,
        visible: Boolean = true,
        password: Boolean = false,
    ) = NodeSnapshot(
        index = index, depth = 1, text = label, contentDescription = null,
        className = "android.widget.Button", viewId = null,
        bounds = NodeBounds(0, index * 100, 400, index * 100 + 80),
        clickable = clickable, longClickable = false, editable = editable,
        scrollable = false, enabled = enabled, focused = false,
        password = password, visible = visible,
    )

    private fun snapshot(vararg nodes: NodeSnapshot) = ScreenSnapshot(
        packageName = "com.example", windowTitle = null,
        nodes = nodes.toList(), capturedAtMillis = 0,
        screenWidth = 1080, screenHeight = 2400, keyboardVisible = false,
    )

    @Test
    fun `node matching skips unsafe and unlabelled nodes`() {
        val screen = snapshot(
            node(0, "Search", visible = false),
            node(1, "Search", enabled = false),
            node(2, "Search", password = true),
            node(3, null),
            node(4, "Search", editable = true),
            node(5, "Search"),
        )
        assertEquals(5, matched(FastMatch.matchNodes("search", screen)).index)
        // The field itself is findable only when explicitly asked.
        val fieldOnly = snapshot(node(0, "Search", editable = true))
        assertEquals(
            FastMatchResult.NoMatch,
            FastMatch.matchNodes("search", fieldOnly),
        )
        assertEquals(
            0,
            matched(
                FastMatch.matchNodes(
                    "search", fieldOnly, includeEditable = true,
                ),
            ).index,
        )
    }

    @Test
    fun `node matching reports duplicate labels ambiguous`() {
        val screen = snapshot(node(0, "Delete"), node(1, "Delete"))
        val result = FastMatch.matchNodes("delete", screen)
        assertTrue(result is FastMatchResult.Ambiguous)
        assertEquals(
            listOf(0, 1),
            (result as FastMatchResult.Ambiguous).candidates.map { it.index },
        )
    }

    @Test
    fun `latency budgets compose`() {
        assertEquals(
            LatencyBudgets.SNAPSHOT_MS + LatencyBudgets.MATCH_MS +
                LatencyBudgets.DISPATCH_MS,
            LatencyBudgets.TAP_CHAIN_MS,
        )
        assertEquals(
            LatencyBudgets.TAP_CHAIN_MS + LatencyBudgets.VERIFY_MS,
            LatencyBudgets.STEP_TOTAL_MS,
        )
        assertEquals(LatencyBudgets.MATCH_MS, FastStep.MATCH.budgetMs)
    }

    @Test
    fun `step timing records duration and breaches`() {
        val ok = StepTiming(FastStep.MATCH, startedAtMillis = 100, endedAtMillis = 130)
        assertEquals(30, ok.durationMs)
        assertTrue(ok.withinBudget)
        assertEquals(0, ok.overByMs)
        val slow = StepTiming(FastStep.MATCH, startedAtMillis = 0, endedAtMillis = 90)
        assertFalse(slow.withinBudget)
        assertEquals(40, slow.overByMs)
        val record = TimingRecord(listOf(ok, slow))
        assertEquals(120, record.totalMs)
        assertEquals(listOf(slow), record.breaches)
        assertEquals(slow, record.slowest)
        assertTrue(record.summaryLine().contains("over by 40ms"))
    }

    @Test
    fun `step timer uses injected clock and records on throw`() {
        var now = 1_000L
        val timer = StepTimer { now }
        val value = timer.time(FastStep.SNAPSHOT) {
            now += 40
            "snap"
        }
        assertEquals("snap", value)
        try {
            timer.time(FastStep.MATCH) {
                now += 10
                error("boom")
            }
        } catch (expected: IllegalStateException) {
            // Recorded below despite the throw.
        }
        val record = timer.record()
        assertEquals(2, record.steps.size)
        assertEquals(50, record.totalMs)
        assertEquals(FastStep.SNAPSHOT, record.steps[0].step)
        assertEquals(FastStep.MATCH, record.steps[1].step)
    }
}
