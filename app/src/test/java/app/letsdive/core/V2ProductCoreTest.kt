package app.letsdive.core

import app.letsdive.core.control.ControlRoute
import app.letsdive.core.control.ControlRoutePolicy
import app.letsdive.core.control.ProbeOutcome
import app.letsdive.core.control.SelfCheckId
import app.letsdive.core.control.SelfCheckProbe
import app.letsdive.core.control.SelfCheckResult
import app.letsdive.core.control.SelfCheckRunner
import app.letsdive.core.control.SelfCheckStatus
import app.letsdive.core.control.VirtualScreenFeasibility
import app.letsdive.core.control.VirtualScreenLease
import app.letsdive.core.control.VirtualScreenProbe
import app.letsdive.core.helper.HelperStatus
import app.letsdive.core.overlay.AnnotationKind
import app.letsdive.core.overlay.AskScreenDraft
import app.letsdive.core.overlay.AskScreenState
import app.letsdive.core.overlay.CapsuleConfig
import app.letsdive.core.overlay.CapsuleShortcut
import app.letsdive.core.overlay.CapsuleState
import app.letsdive.core.overlay.CapsuleStateMachine
import app.letsdive.core.overlay.CapsuleArcGeometry
import app.letsdive.core.overlay.DockEdge
import app.letsdive.core.overlay.NormRect
import app.letsdive.core.overlay.ScreenAnnotation
import app.letsdive.core.provider.KeyRotation
import app.letsdive.core.provider.KeySlot
import app.letsdive.core.provider.KeyState
import app.letsdive.core.provider.TokenAccounting
import app.letsdive.core.provider.UsageEvent
import app.letsdive.core.provider.VoiceUsage
import app.letsdive.core.skills.SkillDefinition
import app.letsdive.core.skills.SkillRisk
import app.letsdive.core.skills.SkillTrial
import app.letsdive.core.skills.SkillTrust
import app.letsdive.core.workflow.SavedTask
import app.letsdive.core.workflow.SavedTaskBlanks
import app.letsdive.core.workflow.SavedTaskList
import app.letsdive.core.automation.NodeBounds
import app.letsdive.core.automation.NodeSnapshot
import app.letsdive.core.automation.ScreenSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V2ProductCoreTest {

    // ---- Saved tasks with blanks ----

    @Test
    fun `saved task blanks fill repeated names and refuse missing`() {
        val template = "Message {{Contact}}: hi {{Contact}}, about {{Topic}}"
        assertEquals(
            listOf("Contact", "Topic"),
            SavedTaskBlanks.names(template),
        )
        val filled = SavedTaskBlanks.fill(
            template,
            mapOf("Contact" to "Asha", "Topic" to "the trip"),
        ) as SavedTaskBlanks.FillResult.Filled
        assertEquals("Message Asha: hi Asha, about the trip", filled.text)
        val missing = SavedTaskBlanks.fill(template, mapOf("Contact" to "Asha"))
        assertEquals(
            listOf("Topic"),
            (missing as SavedTaskBlanks.FillResult.Missing).names,
        )
        val tooMany = (1..13).joinToString(" ") { "{{B$it}}" }
        assertTrue(
            SavedTaskBlanks.fill(tooMany, emptyMap())
                is SavedTaskBlanks.FillResult.Invalid,
        )
    }

    @Test
    fun `saved task storage cannot persist blank values and reorders`() {
        val task = SavedTask("1", "Msg", "Hi {{Contact}}", 0)
        val encoded = SavedTaskList.encode(task)
        assertFalse(encoded.contains("Asha"))
        assertEquals(task, SavedTaskList.decode(encoded))
        val tasks = listOf(
            SavedTask("a", "A", "x", 0),
            SavedTask("b", "B", "y", 1),
            SavedTask("c", "C", "z", 2),
        )
        val moved = SavedTaskList.move(tasks, "c", -2)
        assertEquals(listOf("c", "a", "b"), moved.map { it.id })
        assertEquals(listOf(0, 1, 2), moved.map { it.sortOrder })
    }

    // ---- Skill trial lifecycle ----

    private fun skill(
        trust: SkillTrust,
        risk: SkillRisk = SkillRisk.LOW,
    ) = SkillDefinition(
        id = "s1", name = "Open search", version = 1,
        purpose = "p", triggers = listOf("search"), steps = listOf("tap"),
        risk = risk, verification = listOf("field visible"), trust = trust,
    )

    @Test
    fun `trial promotes after two verified successes`() {
        var s = SkillTrial.approveTrial(skill(SkillTrust.DRAFT))!!
        assertEquals(SkillTrust.TESTING, s.trust)
        assertTrue(SkillTrial.usableInTrial(s))
        s = SkillTrial.recordOutcome(s, true, 100).skill
        assertEquals(SkillTrust.TESTING, s.trust)
        val promoted = SkillTrial.recordOutcome(s, true, 200)
        assertEquals(SkillTrial.Transition.PROMOTED, promoted.transition)
        assertEquals(SkillTrust.APPROVED, promoted.skill.trust)
        assertTrue(promoted.ownerMessage!!.contains("trial"))
    }

    @Test
    fun `trial demotes after three failures and owner can restore`() {
        var s = SkillTrial.approveTrial(skill(SkillTrust.QUARANTINED))!!
        repeat(2) { s = SkillTrial.recordOutcome(s, false, 0, "nope").skill }
        assertEquals(SkillTrust.TESTING, s.trust)
        val demoted = SkillTrial.recordOutcome(s, false, 0, "nope")
        assertEquals(SkillTrial.Transition.DEMOTED, demoted.transition)
        assertEquals(SkillTrust.DISABLED, demoted.skill.trust)
        assertFalse(demoted.skill.enabled)
        val restored = SkillTrial.restore(demoted.skill)!!
        assertEquals(SkillTrust.TESTING, restored.trust)
        assertEquals(0, restored.failureCount)
    }

    @Test
    fun `high risk skill is never usable in trial and nothing auto approves`() {
        val high = SkillTrial.approveTrial(
            skill(SkillTrust.DRAFT, SkillRisk.HIGH),
        )!!
        assertFalse(SkillTrial.usableInTrial(high))
        assertFalse(SkillTrial.usable(high))
        assertNull(SkillTrial.approveTrial(skill(SkillTrust.APPROVED)))
        // Outcomes on a draft change nothing.
        val draft = skill(SkillTrust.DRAFT)
        assertEquals(
            draft,
            SkillTrial.recordOutcome(draft, true, 0).skill,
        )
    }

    // ---- Multi-key rotation ----

    @Test
    fun `key rotation round robin cooldown rejected re-enable`() {
        val rotation = KeyRotation(
            listOf(
                KeySlot("k1", "groq"),
                KeySlot("k2", "groq"),
                KeySlot("k3", "other"),
            ),
        )
        assertEquals("k1", rotation.next("groq", 0)!!.keyId)
        assertEquals("k2", rotation.next("groq", 0)!!.keyId)
        // Once per request: tried keys are skipped.
        assertEquals(
            "k2",
            rotation.next("groq", 0, alreadyTried = setOf("k1"))!!.keyId,
        )
        rotation.recordFailure("k1", 429, nowMillis = 0, retryAfterMillis = 5_000)
        assertEquals("k2", rotation.next("groq", 1_000)!!.keyId)
        assertEquals(5_000L, rotation.nextFreeAtMillis("groq", 1_000))
        rotation.recordFailure("k2", 401, nowMillis = 1_000)
        assertNull(rotation.next("groq", 1_000))
        // Cooldown expiry frees k1; rejected k2 needs owner.
        assertEquals("k1", rotation.next("groq", 6_000)!!.keyId)
        assertTrue(rotation.reEnable("k2"))
        assertEquals(
            KeyState.READY,
            rotation.slots().first { it.keyId == "k2" }.state,
        )
    }

    // ---- Token accounting ----

    private fun usage(
        task: String, provider: String, day: Long,
        input: Int, output: Int, estimated: Boolean = false,
    ) = UsageEvent(task, provider, "m1", day, input, output, estimated, 0)

    @Test
    fun `token totals aggregate per task day provider with estimated split`() {
        val events = listOf(
            usage("t1", "groq", 100, 1_000, 200),
            usage("t1", "groq", 100, 500, 100, estimated = true),
            usage("t2", "gemini", 101, 2_000, 300),
        )
        val byTask = TokenAccounting.byTask(events)
        assertEquals(1_200L, byTask.getValue("t1").reportedTotal)
        assertEquals(600L, byTask.getValue("t1").estimatedTotal)
        assertTrue(byTask.getValue("t1").plainWords().contains("estimated"))
        assertEquals(2_300L, TokenAccounting.byDay(events)
            .getValue(101).reportedTotal)
        assertEquals(2, TokenAccounting.byProvider(events)
            .getValue("groq").requests)
        val line = TokenAccounting.taskSummaryLine(
            events.filter { it.taskId == "t1" },
            durationMillis = 42_000,
            timeToFirstFeedbackMillis = 900,
        )
        assertTrue(line, line.contains("42.0s"))
        assertTrue(line, line.contains("2 model calls"))
        assertTrue(line, line.contains("first reply"))
        // Voice usage stays separate from tokens.
        assertTrue(VoiceUsage(12.0, 300).plainWords().contains("listened"))
    }

    // ---- Self-check ----

    @Test
    fun `self check report overall and redacted shareable text`() {
        val report = SelfCheckRunner.run(
            probes = mapOf(
                SelfCheckId.ACCESSIBILITY to SelfCheckProbe {
                    SelfCheckResult(
                        SelfCheckId.ACCESSIBILITY, SelfCheckStatus.PASS, "On.",
                    )
                },
                SelfCheckId.HELPER to SelfCheckProbe {
                    SelfCheckResult(
                        SelfCheckId.HELPER, SelfCheckStatus.PARTIAL,
                        "Helper off (optional).", "Turn it on in Settings if wanted.",
                    )
                },
                SelfCheckId.PROVIDER to SelfCheckProbe {
                    error("boom with secret sk-123")
                },
            ),
            nowMillis = 0,
            only = setOf(
                SelfCheckId.ACCESSIBILITY,
                SelfCheckId.HELPER,
                SelfCheckId.PROVIDER,
                SelfCheckId.VOICE_IN,
            ),
        )
        assertEquals(SelfCheckStatus.FAIL, report.overall)
        assertEquals(
            SelfCheckStatus.SKIPPED,
            report.results.first { it.id == SelfCheckId.VOICE_IN }.status,
        )
        val text = report.shareableText("2.0.0", "Realme 15T")
        assertFalse(text.contains("sk-123"))
        assertTrue(text.contains("Accessibility service: PASS"))
    }

    // ---- Capsule arc ----

    @Test
    fun `capsule middle shortcuts swap replace and restore safely`() {
        val config = CapsuleConfig()
        val swapped = config.swapMiddle(1, 2)
        assertEquals(CapsuleShortcut.TALK, swapped.shortcuts[1])
        assertEquals(CapsuleShortcut.ASK_SCREEN, swapped.shortcuts[2])
        // Fixed ends cannot move.
        assertEquals(config, config.swapMiddle(0, 2))
        val replaced = config.replaceMiddle(1, CapsuleShortcut.NEW_TASK)
        assertEquals(CapsuleShortcut.NEW_TASK, replaced.shortcuts[1])
        // Duplicate replacement refused.
        assertEquals(config, config.replaceMiddle(1, CapsuleShortcut.TALK))
        val restored = CapsuleConfig.restore(
            listOf("TALK", "junk", "TALK"), arcEnabled = true,
        )
        assertEquals(CapsuleShortcut.PROGRESS, restored.shortcuts.first())
        assertEquals(CapsuleShortcut.HIDE, restored.shortcuts.last())
        assertEquals(6, restored.shortcuts.size)
    }

    @Test
    fun `capsule arc geometry mirrors by edge and half dock hitbox`() {
        val left = CapsuleArcGeometry.points(6, DockEdge.LEFT, 200f)
        val right = CapsuleArcGeometry.points(6, DockEdge.RIGHT, 200f)
        assertTrue(left.all { it.x > 0 })
        assertTrue(right.all { it.x < 0 })
        assertEquals(50, CapsuleArcGeometry.dockedHitWidth(100))
        assertEquals(
            CapsuleState.ARC_OPEN,
            CapsuleStateMachine.onTap(CapsuleState.PILL, arcEnabled = true),
        )
        assertEquals(
            CapsuleState.PILL,
            CapsuleStateMachine.onTap(CapsuleState.PILL, arcEnabled = false),
        )
        assertEquals(
            CapsuleState.NEEDS_YOU,
            CapsuleStateMachine.onNeedsYou(CapsuleState.DOCKED_HALF),
        )
        assertEquals(
            CapsuleState.PILL,
            CapsuleStateMachine.onBlankAreaTap(CapsuleState.ARC_OPEN),
        )
    }

    // ---- Ask about screen ----

    @Test
    fun `ask screen region nothing sends until owner sends`() {
        val draft = AskScreenDraft(NormRect(0.1f, 0.2f, 0.9f, 0.6f))
        assertFalse(draft.send())
        assertTrue(
            draft.addAnnotation(
                ScreenAnnotation(
                    AnnotationKind.BOX, NormRect(0.2f, 0.3f, 0.4f, 0.5f),
                ),
            ),
        )
        assertFalse(draft.markReady(""))
        assertTrue(draft.markReady("What does this mean?"))
        assertEquals(AskScreenState.READY_TO_SEND, draft.state)
        assertTrue(draft.send())
        assertFalse(draft.send())

        val cancelled = AskScreenDraft(NormRect(0f, 0f, 0.5f, 0.5f))
        cancelled.cancel()
        assertEquals(AskScreenState.CANCELLED, cancelled.state)
        assertFalse(cancelled.markReady("hi"))
    }

    @Test
    fun `ask screen redaction suggests mosaic over password fields`() {
        val passwordNode = NodeSnapshot(
            index = 0, depth = 1, text = null,
            contentDescription = "Password", className = "android.widget.EditText",
            viewId = null, bounds = NodeBounds(100, 500, 900, 620),
            clickable = true, longClickable = false, editable = true,
            scrollable = false, enabled = true, focused = false,
            password = true, visible = true,
        )
        val snapshot = ScreenSnapshot(
            packageName = "com.example", windowTitle = null,
            nodes = listOf(passwordNode), capturedAtMillis = 0,
            screenWidth = 1080, screenHeight = 2400, keyboardVisible = false,
        )
        val suggestions = AskScreenDraft.redactionSuggestions(
            snapshot, NormRect(0f, 0f, 1f, 1f),
        )
        assertEquals(1, suggestions.size)
        assertEquals(AnnotationKind.MOSAIC, suggestions.single().kind)
        assertTrue(suggestions.single().suggested)
        // Region conversion is clamped and exact.
        val px = NormRect(-1f, 0.5f, 2f, 1f).toPixels(1080, 2400)
        assertEquals(NodeBounds(0, 1200, 1080, 2400), px)
    }

    // ---- Virtual screen feasibility / routes / lease ----

    @Test
    fun `virtual screen is not run by default and detached never falls back`() {
        val feasibility = VirtualScreenFeasibility()
        assertFalse(feasibility.ready)
        assertTrue(feasibility.plainWords().contains("NOT RUN"))
        val detached = ControlRoutePolicy.choose(
            allowed = ControlRoute.entries.toSet(),
            accessibilityReady = true,
            helperStatus = HelperStatus.READY,
            feasibility = feasibility,
            detached = true,
        )
        assertNull(detached.route)
        assertTrue(detached.reason.contains("will not"))
        // Visible route still works normally.
        val visible = ControlRoutePolicy.choose(
            allowed = setOf(ControlRoute.ACCESSIBILITY),
            accessibilityReady = true,
            helperStatus = HelperStatus.OFF,
            feasibility = feasibility,
            detached = false,
        )
        assertEquals(ControlRoute.ACCESSIBILITY, visible.route)
    }

    @Test
    fun `virtual screen ready only when every probe passes`() {
        var feasibility = VirtualScreenFeasibility()
        for (probe in VirtualScreenProbe.entries) {
            feasibility = feasibility.withOutcome(probe, ProbeOutcome.PASS)
        }
        assertTrue(feasibility.ready)
        val failed = feasibility.withOutcome(
            VirtualScreenProbe.INPUT_ROUTING, ProbeOutcome.FAIL,
        )
        assertFalse(failed.ready)
        assertTrue(failed.plainWords().contains("not available"))
    }

    @Test
    fun `virtual screen lease close wins and stale generation cannot inject`() {
        val lease = VirtualScreenLease()
        val gen = lease.beginOpen("run1")!!
        assertNull(lease.beginOpen("run2"))
        assertFalse(lease.mayInject("run1", gen))
        assertTrue(lease.markOpen(gen))
        assertTrue(lease.mayInject("run1", gen))
        lease.close()
        assertFalse(lease.mayInject("run1", gen))
        val gen2 = lease.beginOpen("run2")!!
        assertFalse(lease.markOpen(gen)) // stale generation
        assertTrue(lease.markOpen(gen2))
    }
}
