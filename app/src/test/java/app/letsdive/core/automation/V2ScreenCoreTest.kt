package app.letsdive.core.automation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V2ScreenCoreTest {

    private fun node(
        index: Int,
        label: String? = null,
        desc: String? = null,
        bounds: NodeBounds = NodeBounds(900, 40, 1040, 160),
        clickable: Boolean = true,
        viewId: String? = null,
        parentIndex: Int = -1,
        className: String = "android.widget.ImageButton",
    ) = NodeSnapshot(
        index = index, depth = 1, text = label, contentDescription = desc,
        className = className, viewId = viewId, bounds = bounds,
        clickable = clickable, longClickable = false, editable = false,
        scrollable = false, enabled = true, focused = false,
        password = false, visible = true, parentIndex = parentIndex,
    )

    private fun snapshot(
        nodes: List<NodeSnapshot>,
        pkg: String = "com.example.app",
        title: String? = "Home",
        generation: Long = 0,
    ) = ScreenSnapshot(
        packageName = pkg, windowTitle = title, nodes = nodes,
        capturedAtMillis = 1_000, screenWidth = 1080, screenHeight = 2400,
        keyboardVisible = false, generation = generation,
    )

    // ---- Snapshot generation / revision ----

    @Test
    fun `clock change is a revision not a new generation`() {
        val tracker = SnapshotTracker()
        val first = snapshot(listOf(node(0, label = "10:24")))
        val (s1, c1) = tracker.stamp(first)
        assertEquals(SnapshotChange.FIRST, c1)
        val (s2, c2) = tracker.stamp(
            snapshot(listOf(node(0, label = "10:25"))),
        )
        assertEquals(SnapshotChange.UNCHANGED, c2)
        assertEquals(s1.generation, s2.generation)
        val (s3, c3) = tracker.stamp(
            snapshot(listOf(node(0, label = "Settings"))),
        )
        assertEquals(SnapshotChange.CONTENT_REFRESH, c3)
        assertEquals(s1.generation, s3.generation)
        assertTrue(s3.revision > s2.revision)
    }

    @Test
    fun `package or window change bumps generation`() {
        val tracker = SnapshotTracker()
        val (s1, _) = tracker.stamp(snapshot(listOf(node(0, label = "A"))))
        val (s2, c2) = tracker.stamp(
            snapshot(listOf(node(0, label = "A")), pkg = "com.other"),
        )
        assertEquals(SnapshotChange.NEW_SCREEN, c2)
        assertEquals(s1.generation + 1, s2.generation)
        assertEquals(1L, s2.revision)
        tracker.invalidate()
        val (s3, _) = tracker.stamp(
            snapshot(listOf(node(0, label = "A")), pkg = "com.other"),
        )
        assertTrue(s3.generation > s2.generation)
    }

    // ---- Execution lease / takeover epoch ----

    @Test
    fun `stop invalidates queued taps from before stop`() {
        val gate = TakeoverGate()
        val lease = (gate.acquire(LeaseOwner.OWNER_TASK, "run1", 0)
            as LeaseVerdict.Granted).lease
        assertTrue(gate.mayDispatch(lease))
        gate.takeover()
        assertFalse(gate.mayDispatch(lease))
        assertFalse(gate.isCurrentEpoch(lease.epoch))
    }

    @Test
    fun `owner task preempts background but background cannot override pause`() {
        val gate = TakeoverGate()
        val bg = (gate.acquire(LeaseOwner.BACKGROUND, "bg", 0)
            as LeaseVerdict.Granted).lease
        val owner = gate.acquire(LeaseOwner.OWNER_TASK, "owner", 1)
        assertTrue(owner is LeaseVerdict.Granted)
        assertFalse(gate.mayDispatch(bg))
        gate.release("owner")
        gate.setOwnerPaused(true)
        assertTrue(
            gate.acquire(LeaseOwner.BACKGROUND, "bg2", 2)
                is LeaseVerdict.Refused,
        )
        assertTrue(
            gate.acquire(LeaseOwner.OWNER_TASK, "owner2", 3)
                is LeaseVerdict.Granted,
        )
    }

    @Test
    fun `second run cannot steal the lease`() {
        val gate = TakeoverGate()
        gate.acquire(LeaseOwner.OWNER_TASK, "run1", 0)
        assertTrue(
            gate.acquire(LeaseOwner.HELPER, "helper", 1)
                is LeaseVerdict.Refused,
        )
        gate.release("run1")
        assertTrue(
            gate.acquire(LeaseOwner.HELPER, "helper", 2)
                is LeaseVerdict.Granted,
        )
    }

    // ---- Target resolver ----

    @Test
    fun `hinglish and hindi aliases resolve the search control`() {
        val snap = snapshot(
            listOf(
                node(0, desc = "Search"),
                node(1, desc = "Home", bounds = NodeBounds(0, 40, 140, 160)),
            ),
        )
        for (query in listOf("search", "khojo", "dhundo", "खोजें", "सर्च")) {
            val result = TargetResolver.resolve(snap, query)
            assertTrue("$query -> $result", result is ResolveResult.Found)
            assertEquals(
                0, (result as ResolveResult.Found).target.tapNode.index,
            )
        }
    }

    @Test
    fun `ambiguous duplicates refuse instead of guessing`() {
        val snap = snapshot(
            listOf(
                node(0, desc = "Search", bounds = NodeBounds(0, 40, 140, 160)),
                node(1, desc = "Search", bounds = NodeBounds(900, 40, 1040, 160)),
            ),
        )
        assertTrue(
            TargetResolver.resolve(snap, "search")
                is ResolveResult.Ambiguous,
        )
    }

    @Test
    fun `icon label resolves to clickable parent as one candidate`() {
        val parent = node(0, bounds = NodeBounds(880, 30, 1060, 180))
        val icon = node(
            1, desc = "Search", clickable = false, parentIndex = 0,
            bounds = NodeBounds(920, 60, 1020, 150),
        )
        val result = TargetResolver.resolve(snapshot(listOf(parent, icon)), "khojo")
        assertTrue(result is ResolveResult.Found)
        assertEquals(0, (result as ResolveResult.Found).target.tapNode.index)
        assertNotNull(result.target.tapPoint)
    }

    @Test
    fun `not found and weak matches stay not found`() {
        val snap = snapshot(listOf(node(0, desc = "Profile")))
        assertTrue(
            TargetResolver.resolve(snap, "search")
                is ResolveResult.NotFound,
        )
    }

    @Test
    fun `covered target is refused and partial cover shifts tap point`() {
        val snap = snapshot(listOf(node(0, desc = "Search")))
        val fullCover = listOf(
            CoverRect(NodeBounds(850, 0, 1080, 300), "a dialog"),
        )
        val covered = TargetResolver.resolve(snap, "search", fullCover)
        assertTrue(covered is ResolveResult.Covered)
        assertEquals("a dialog", (covered as ResolveResult.Covered).byWhat)

        val halfCover = listOf(
            CoverRect(NodeBounds(970, 0, 1080, 300), "a dialog"),
        )
        val found = TargetResolver.resolve(snap, "search", halfCover)
        assertTrue(found is ResolveResult.Found)
        val point = (found as ResolveResult.Found).target.tapPoint!!
        assertTrue("tap x=${point.first} must avoid cover", point.first < 970)
    }

    @Test
    fun `occlusion uncovered picks largest surviving piece`() {
        val bounds = NodeBounds(0, 0, 200, 100)
        val uncovered = Occlusion.uncovered(
            bounds,
            listOf(CoverRect(NodeBounds(0, 0, 150, 100))),
        )
        assertEquals(NodeBounds(150, 0, 200, 100), uncovered)
        assertNull(
            Occlusion.uncovered(
                bounds,
                listOf(CoverRect(NodeBounds(-10, -10, 300, 300))),
            ),
        )
    }

    // ---- Live re-identification ----

    @Test
    fun `live check accepts same element and moved element`() {
        val seenSnap = snapshot(listOf(node(0, desc = "Search")), generation = 3)
        val seen = SeenTarget.of(seenSnap, seenSnap.nodes[0])
        val same = LiveReidentifier.check(seen, snapshot(listOf(node(0, desc = "Search"))))
        assertTrue(same is LiveCheck.Live && !same.moved)
        val moved = LiveReidentifier.check(
            seen,
            snapshot(
                listOf(node(0, desc = "Search", bounds = NodeBounds(700, 40, 840, 160))),
            ),
        )
        assertTrue(moved is LiveCheck.Live && moved.moved)
    }

    @Test
    fun `live check refuses gone element app change and duplicates`() {
        val seenSnap = snapshot(listOf(node(0, desc = "Search")))
        val seen = SeenTarget.of(seenSnap, seenSnap.nodes[0])
        assertTrue(
            LiveReidentifier.check(seen, snapshot(listOf(node(0, desc = "Home"))))
                is LiveCheck.Stale,
        )
        assertTrue(
            LiveReidentifier.check(
                seen,
                snapshot(listOf(node(0, desc = "Search")), pkg = "com.other"),
            ) is LiveCheck.Stale,
        )
        val dup = snapshot(
            listOf(
                node(0, desc = "Search", bounds = NodeBounds(0, 40, 140, 160)),
                node(1, desc = "Search", bounds = NodeBounds(400, 40, 540, 160)),
            ),
        )
        assertTrue(LiveReidentifier.check(seen, dup) is LiveCheck.Ambiguous)
    }

    // ---- Settle ----

    @Test
    fun `settle waits for quiet stable fingerprint`() {
        val policy = SettlePolicy.forKind(SettleKind.ACTION)
        val decider = SettleDecider(policy, startedAtMillis = 0, baselineFingerprint = "a")
        assertNull(decider.onSample(SettleSample(50, "b")))
        assertNull(decider.onSample(SettleSample(100, "b")))
        assertEquals(
            SettleOutcome.SETTLED,
            decider.onSample(SettleSample(50 + policy.quietMillis, "b")),
        )
    }

    @Test
    fun `settle no-change and truncated read are honest`() {
        val policy = SettlePolicy.forKind(SettleKind.ACTION)
        val decider = SettleDecider(policy, 0, "a")
        assertEquals(
            SettleOutcome.NO_CHANGE,
            decider.onSample(SettleSample(policy.firstEventMillis, "a")),
        )
        val truncated = SettleDecider(policy, 0, "a")
        assertEquals(
            SettleOutcome.TRUNCATED_READ,
            truncated.onSample(SettleSample(10, "b", truncated = true)),
        )
    }

    @Test
    fun `animated surface stops at animated cap`() {
        val policy = SettlePolicy.forKind(SettleKind.ACTION)
        val decider = SettleDecider(policy, 0, "f0")
        var outcome: SettleOutcome? = null
        var t = 0L
        var frame = 0
        while (t <= policy.animatedCapMillis + 200 && outcome == null) {
            outcome = decider.onSample(SettleSample(t, "f${frame++}"))
            t += 100
        }
        assertEquals(SettleOutcome.ANIMATED, outcome)
    }

    @Test
    fun `busy detection ignores determinate progress labels`() {
        val loading = snapshot(listOf(node(0, label = "Loading…", clickable = false)))
        assertTrue(ScreenBusy.isBusy(loading))
        val hindi = snapshot(listOf(node(0, label = "लोड हो रहा है", clickable = false)))
        assertTrue(ScreenBusy.isBusy(hindi))
        val normal = snapshot(listOf(node(0, label = "Videos", clickable = false)))
        assertFalse(ScreenBusy.isBusy(normal))
        assertTrue(ScreenBusy.isBlank(snapshot(emptyList())))
    }

    @Test
    fun `speculative settle restarts on change but not on clock`() {
        val spec = SpeculativeSettle()
        spec.onQuickSettled("screen|#:#")
        // Same digit-insensitive fingerprint: no restart.
        assertTrue(
            spec.onWatchedSample("screen|#:#") is SpeculativeState.Thinking,
        )
        assertTrue(
            spec.onWatchedSample("other") is SpeculativeState.Restart,
        )
        spec.resumeAfterRestart("other")
        assertTrue(spec.onFullWindowQuiet() is SpeculativeState.Confirmed)
    }

    @Test
    fun `speculative settle falls back after bounded restarts`() {
        val spec = SpeculativeSettle(maxRestarts = 2)
        spec.onQuickSettled("a")
        spec.onWatchedSample("b"); spec.resumeAfterRestart("b")
        spec.onWatchedSample("c"); spec.resumeAfterRestart("c")
        assertTrue(
            spec.onWatchedSample("d")
                is SpeculativeState.FallBackToFullSettle,
        )
    }

    @Test
    fun `faster speed never shrinks quiet gap`() {
        val policy = SettlePolicy.forKind(SettleKind.APP_OPEN)
        val faster = policy.scaled(0.5)
        assertEquals(policy.quietMillis, faster.quietMillis)
        assertEquals(policy.stableGapMillis, faster.stableGapMillis)
        assertTrue(faster.capMillis < policy.capMillis)
    }
}
