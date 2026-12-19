package app.letsdive.core.automation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectorAndSnapshotTest {

    private fun node(
        index: Int,
        text: String? = null,
        desc: String? = null,
        viewId: String? = null,
        className: String? = "android.widget.Button",
        clickable: Boolean = true,
        editable: Boolean = false,
        enabled: Boolean = true,
        visible: Boolean = true,
        password: Boolean = false,
        bounds: NodeBounds = NodeBounds(0, index * 100, 200, index * 100 + 80),
    ) = NodeSnapshot(
        index = index, depth = 1, text = text, contentDescription = desc,
        className = className, viewId = viewId, bounds = bounds,
        clickable = clickable, longClickable = false, editable = editable,
        scrollable = false, enabled = enabled, focused = false,
        password = password, visible = visible,
    )

    private fun snapshot(
        nodes: List<NodeSnapshot>,
        packageName: String? = "com.example.app",
        capturedAt: Long = 1_000L,
    ) = ScreenSnapshot(
        packageName = packageName, windowTitle = null, nodes = nodes,
        capturedAtMillis = capturedAt, screenWidth = 1080, screenHeight = 2400,
        keyboardVisible = false,
    )

    @Test
    fun `view id beats text and matches short id`() {
        val snap = snapshot(
            listOf(
                node(0, text = "Send", viewId = "com.example:id/send_btn"),
                node(1, text = "Send"),
            ),
        )
        val result = SelectorMatcher.resolve(snap, Selector(viewId = "send_btn"), 1_100)
        assertTrue(result is SelectorResult.Unique)
        assertEquals(0, (result as SelectorResult.Unique).node.index)
        assertEquals(Selector.Strategy.VIEW_ID, result.strategy)
    }

    @Test
    fun `ambiguous text match is refused, never guessed`() {
        val snap = snapshot(listOf(node(0, text = "Delete"), node(1, text = "Delete")))
        val result = SelectorMatcher.resolve(snap, Selector(text = "Delete"), 1_100)
        assertTrue(result is SelectorResult.Ambiguous)
        assertEquals(2, (result as SelectorResult.Ambiguous).matches.size)
    }

    @Test
    fun `disabled and invisible nodes do not match actionable selector`() {
        val snap = snapshot(
            listOf(
                node(0, text = "Pay", enabled = false),
                node(1, text = "Pay", visible = false),
            ),
        )
        val result = SelectorMatcher.resolve(snap, Selector(text = "Pay"), 1_100)
        assertTrue(result is SelectorResult.NotFound)
    }

    @Test
    fun `content description matching is case insensitive`() {
        val snap = snapshot(listOf(node(0, desc = "Self-test Input Field", editable = true)))
        val result = SelectorMatcher.resolve(
            snap, Selector(contentDescription = "self-test input field"), 1_100,
        )
        assertTrue(result is SelectorResult.Unique)
    }

    @Test
    fun `coordinate selector requires fresh on-screen observation`() {
        val bounds = NodeBounds(100, 100, 300, 200)
        val fresh = snapshot(listOf(node(0, text = "x")), capturedAt = 1_000)
        assertTrue(
            SelectorMatcher.resolve(fresh, Selector(coordinates = bounds), 2_500)
                is SelectorResult.Unique,
        )
        // Stale observation: refuse (§4.6).
        assertTrue(
            SelectorMatcher.resolve(fresh, Selector(coordinates = bounds), 9_999)
                is SelectorResult.NotFound,
        )
        // Off-screen centre: refuse.
        assertTrue(
            SelectorMatcher.resolve(
                fresh, Selector(coordinates = NodeBounds(2_000, 100, 2_200, 200)), 1_100,
            ) is SelectorResult.NotFound,
        )
    }

    @Test
    fun `empty selector is invalid`() {
        assertEquals(
            SelectorResult.Invalid,
            SelectorMatcher.resolve(snapshot(listOf(node(0))), Selector(), 1_100),
        )
    }

    @Test
    fun `password text is redacted at sanitisation and never labelled`() {
        val secret = node(0, text = "hunter2", password = true, editable = true).sanitised()
        assertNull(secret.text)
        assertTrue(!secret.label.contains("hunter2"))
        val snap = snapshot(listOf(secret))
        assertTrue(!snap.containsText("hunter2"))
    }

    @Test
    fun `capability detection is honest about unreadable screens`() {
        assertEquals(
            ScreenCapability.UNSUPPORTED,
            snapshot(emptyList()).capability,
        )
        assertEquals(
            ScreenCapability.UNSUPPORTED,
            snapshot(listOf(node(0, text = "x")), packageName = null).capability,
        )
        assertEquals(
            ScreenCapability.SUPPORTED,
            snapshot(listOf(node(0, text = "Increment counter"))).capability,
        )
        // Tree exists but no labelled interactive nodes: PARTIAL, not SUPPORTED.
        val bare = (0..5).map {
            node(it, text = null, clickable = false, className = "android.view.View")
        }
        assertEquals(ScreenCapability.PARTIAL, snapshot(bare).capability)
    }
}
