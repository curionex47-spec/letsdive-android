package app.letsdive.core.agent

import app.letsdive.core.automation.NodeBounds
import app.letsdive.core.automation.NodeSnapshot
import app.letsdive.core.automation.ScreenSnapshot
import app.letsdive.core.skills.BuiltInSkills
import app.letsdive.core.skills.SkillMatcher
import app.letsdive.core.skills.SkillValidator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phase 11: fast paths, element finding, skill auto-match/switch. */
class FastPathTest {

    private fun node(
        index: Int, label: String?, desc: String? = null,
        clickable: Boolean = true, editable: Boolean = false,
        focused: Boolean = false, top: Int = index * 100,
    ) = NodeSnapshot(
        index = index, depth = 1, text = label, contentDescription = desc,
        className = if (editable) "android.widget.EditText" else "android.widget.Button",
        viewId = null, bounds = NodeBounds(0, top, 400, top + 80),
        clickable = clickable, longClickable = false, editable = editable,
        scrollable = false, enabled = true, focused = focused,
        password = false, visible = true,
    )

    private fun snapshot(pkg: String, vararg nodes: NodeSnapshot) = ScreenSnapshot(
        packageName = pkg, windowTitle = null, nodes = nodes.toList(),
        capturedAtMillis = System.currentTimeMillis(),
        screenWidth = 1080, screenHeight = 2400, keyboardVisible = false,
    )

    @Test
    fun `parses youtube search shapes`() {
        val a = FastPathParser.parse("open youtube and search lofi beats")
        assertEquals("YouTube", a?.appLabel)
        assertEquals("lofi beats", a?.query)
        val b = FastPathParser.parse("search skydive on youtube")
        assertEquals("skydive", b?.query)
        val c = FastPathParser.parse("play lofi beats on youtube")
        assertTrue(c?.playFirstMatch == true)
        assertEquals("lofi beats", c?.query)
        val d = FastPathParser.parse("open whatsapp")
        assertEquals("WhatsApp", d?.appLabel)
        assertNull(d?.query)
        assertNull(FastPathParser.parse("write a poem about the moon and send it"))
    }

    @Test
    fun `finder picks labelled search and field, refuses unlabelled tap`() {
        val screen = snapshot(
            "com.google.android.youtube",
            node(0, null, desc = null),
            node(1, null, desc = "Search", top = 40),
            node(2, "lofi beats", editable = true, focused = true, top = 120),
            node(3, "Lofi beats to relax", top = 300),
        )
        assertEquals(1, ElementFinder.searchAffordance(screen)?.index)
        assertEquals(2, ElementFinder.queryField(screen)?.index)
        assertEquals(3, ElementFinder.resultMatch(screen, "lofi beats")?.index)
        assertTrue(ElementFinder.resultsVisible(screen, "lofi beats"))
        assertTrue(
            ElementFinder.unlabelledTapRefused(screen, screen.nodes[0]),
        )
        assertFalse(
            ElementFinder.unlabelledTapRefused(screen, screen.nodes[1]),
        )
    }

    @Test
    fun `youtube search fast path runs without model`() = runBlocking {
        val home = snapshot(
            "com.google.android.youtube",
            node(0, null, desc = "Search", top = 40),
            node(1, "Some random video", top = 300),
        )
        val searching = snapshot(
            "com.google.android.youtube",
            node(0, "", editable = true, focused = true, top = 40),
        )
        val typed = snapshot(
            "com.google.android.youtube",
            node(0, "lofi beats", editable = true, focused = true, top = 40),
        )
        val results = snapshot(
            "com.google.android.youtube",
            node(0, "lofi beats", editable = false, top = 40),
            node(1, "Lofi beats to relax", top = 300),
        )
        val screens = mutableListOf(home, searching, typed, results)
        val executed = mutableListOf<AgentAction>()
        val device = object : AgentDevice {
            override fun observe(): ScreenSnapshot =
                screens.getOrElse(0) { results }
            override suspend fun visualise(action: AgentAction, snapshot: ScreenSnapshot) {}
            override suspend fun execute(
                action: AgentAction, snapshot: ScreenSnapshot,
            ): ExecuteOutcome {
                executed += action
                if (screens.size > 1) screens.removeAt(0)
                return ExecuteOutcome(true, "ok ${action.type}")
            }
            override fun caption(text: String?) {}
        }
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
        val result = loop.run("open youtube and search lofi beats")
        assertEquals(AgentState.DONE, result.finalState)
        assertFalse(modelCalled)
        assertEquals(
            listOf(
                AgentActionType.TAP, AgentActionType.SET_TEXT, AgentActionType.SUBMIT,
            ),
            executed.map { it.type },
        )
        assertEquals("lofi beats", executed[1].text)
    }

    @Test
    fun `built in skills many valid and auto match by task and app`() {
        assertTrue(BuiltInSkills.all.size >= 16)
        BuiltInSkills.all.forEach { skill ->
            assertEquals(
                "skill ${skill.id}: ${SkillValidator.validate(skill)}",
                emptyList<String>(), SkillValidator.validate(skill),
            )
        }
        val yt = SkillMatcher.match(
            "search lofi on youtube", BuiltInSkills.all,
            packageName = "com.google.android.youtube",
        )
        assertEquals("builtin.youtube-search", yt?.id)
        val wa = SkillMatcher.match(
            "message mom on whatsapp", BuiltInSkills.all,
            packageName = "com.whatsapp",
        )
        assertEquals("builtin.whatsapp-review", wa?.id)
        // Auto-switch: same task, screen now in Chrome -> chrome skill wins.
        val chrome = SkillMatcher.match(
            "search the web for weather", BuiltInSkills.all,
            packageName = "com.android.chrome",
        )
        assertEquals("builtin.chrome-search", chrome?.id)
        assertNotNull(
            SkillMatcher.match("summarize this page", BuiltInSkills.all),
        )
    }
}
