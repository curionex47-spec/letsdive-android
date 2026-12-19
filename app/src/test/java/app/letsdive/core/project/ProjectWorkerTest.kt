package app.letsdive.core.project

import app.letsdive.core.idempotency.AttemptOutcome
import app.letsdive.core.idempotency.GuardDecision
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectWorkerTest {

    // ---------- intake guards ----------
    @Test fun attachmentGuardsAndDuplicates() {
        val items = AttachmentInventory.classify(
            listOf(
                AttachmentInput("u1", "notes.md", "text/markdown", 100),
                AttachmentInput("u2", "notes.md", "text/markdown", 100),
                AttachmentInput("u3", "big.txt", "text/plain", 5_000_000),
                AttachmentInput("u4", "photo.png", "image/png", 1000),
            ),
        )
        assertEquals(InspectionState.EXTRACTED, items[0].state)
        assertEquals("notes.md", items[1].duplicateOf)
        assertEquals(InspectionState.INVENTORIED_ONLY, items[2].state)
        assertEquals(InspectionState.UNINSPECTED, items[3].state)
        assertTrue(items[3].reason.contains("never discarded"))
    }

    @Test fun extractedTextRedactedAndBounded() {
        val clean = AttachmentInventory.sanitiseExtracted(
            "password=hunter2 " + "x".repeat(100_000),
        )
        assertFalse(clean.contains("hunter2"))
        assertTrue(clean.length <= AttachmentInventory.MAX_EXTRACT_CHARS)
    }

    // ---------- research planner ----------
    @Test fun offlineTemplateLabelledAndProviderParse() {
        val template = ResearchPlanner.templatePlan("Write a guide")
        assertEquals(PlannerSource.OFFLINE_TEMPLATE, template.source)
        assertTrue(template.questions.size >= 3)
        val parsed = ResearchPlanner.parseProviderPlan(
            "1. What does the official API say?\n- Which versions are supported?\n" +
                "* What licence applies here?\nshort",
            "goal",
        )
        assertEquals(PlannerSource.PROVIDER, parsed.source)
        assertEquals(3, parsed.questions.size)
        // Unusable provider reply falls back, still labelled.
        assertEquals(
            PlannerSource.OFFLINE_TEMPLATE,
            ResearchPlanner.parseProviderPlan("ok", "goal").source,
        )
    }

    // ---------- criteria versioning ----------
    @Test fun criteriaReviseVersionsAndRoundTrips() {
        val v1 = CriteriaBuilder.defaults("Ship the report")
        val v2 = CriteriaBuilder.revise(
            v1,
            v1.criteria + AcceptanceCriterion(
                "c9", "Mentions budget", CriterionCheck.KEYWORD_PRESENT, "budget",
            ),
            "Owner added budget criterion",
        )
        assertEquals(2, v2.version)
        assertEquals(v1.criteria.size + 1, v2.criteria.size)
        val decoded = CriteriaBuilder.decode(CriteriaBuilder.encode(v2))!!
        assertEquals(2, decoded.version)
        assertEquals("budget", decoded.criteria.last().parameter)
        assertEquals("Owner added budget criterion", decoded.changeNote)
    }

    // ---------- work package versioning ----------
    @Test fun workPackageVersionsNeverOverwrite() {
        val criteria = CriteriaBuilder.defaults("Goal")
        val research = ResearchPlanner.templatePlan("Goal")
        val v1 = WorkPackageBuilder.build(
            "Goal", "", research, "", criteria, emptyList(), 1, "Initial",
        )
        val v2 = WorkPackageBuilder.build(
            "Goal", "", research, "", criteria, emptyList(),
            WorkPackageBuilder.nextVersion(v1, "fix"), "Correction",
        )
        assertEquals("work-package-v1.md", v1.fileName)
        assertEquals("work-package-v2.md", v2.fileName)
        assertTrue(v1.sha256 != v2.sha256)
        assertTrue(v1.markdown.contains("Zero-Spend"))
        assertTrue(v1.markdown.contains("Acceptance criteria"))
    }

    // ---------- duplicate guard ----------
    @Test fun duplicateSubmissionDecisions() {
        assertTrue(
            DuplicateSubmissionGuard.decide(null) is GuardDecision.Proceed,
        )
        assertTrue(
            DuplicateSubmissionGuard.decide(AttemptOutcome.SUCCEEDED)
                is GuardDecision.AlreadyDone,
        )
        assertTrue(
            DuplicateSubmissionGuard.decide(AttemptOutcome.UNCERTAIN)
                is GuardDecision.InspectFirst,
        )
        assertTrue(
            DuplicateSubmissionGuard.decide(AttemptOutcome.IN_FLIGHT)
                is GuardDecision.InspectFirst,
        )
        assertTrue(
            DuplicateSubmissionGuard.decide(AttemptOutcome.FAILED_NO_EFFECT)
                is GuardDecision.RetryAllowed,
        )
        // Same content => same key; new version => new key.
        assertEquals(
            DuplicateSubmissionGuard.keyFor(7, "abcdef0123456789ff"),
            DuplicateSubmissionGuard.keyFor(7, "abcdef0123456789ff"),
        )
        assertTrue(
            DuplicateSubmissionGuard.keyFor(7, "abcdef0123456789ff") !=
                DuplicateSubmissionGuard.keyFor(7, "1234567890abcdef00"),
        )
    }

    // ---------- QA evaluation ----------
    @Test fun qaPassFailManual() {
        val criteria = CriteriaSet(
            1,
            listOf(
                AcceptanceCriterion("a", "Long enough", CriterionCheck.MIN_LENGTH, "10"),
                AcceptanceCriterion(
                    "b", "Mentions budget", CriterionCheck.KEYWORD_PRESENT, "budget",
                ),
                AcceptanceCriterion("c", "Cites", CriterionCheck.CITES_SOURCE),
                AcceptanceCriterion("d", "Owner judgement", CriterionCheck.MANUAL),
            ),
            "test",
        )
        val good = QaEvaluator.evaluate(
            criteria, "Budget plan with detail. Source: https://example.com/docs",
        )
        assertEquals(QaVerdict.NEEDS_MANUAL, good.overall)
        assertTrue(good.failed.isEmpty())
        val bad = QaEvaluator.evaluate(criteria, "short")
        assertEquals(QaVerdict.FAIL, bad.overall)
        assertEquals(3, bad.failed.size)
        val honestNoSource = QaEvaluator.evaluate(
            criteria, "Budget details here, no source available for this.",
        )
        assertTrue(honestNoSource.failed.isEmpty())
    }

    @Test fun correctionBoundIsTwo() {
        assertTrue(CorrectionPolicy.mayCorrect(0))
        assertTrue(CorrectionPolicy.mayCorrect(1))
        assertFalse(CorrectionPolicy.mayCorrect(2))
        assertFalse(CorrectionPolicy.mayCorrect(3))
    }

    @Test fun stallDetection() {
        val now = 1_000_000L
        assertTrue(
            StallDetector.isStalled(ProjectState.MONITORING, now - 700_000, now),
        )
        assertFalse(
            StallDetector.isStalled(ProjectState.MONITORING, now - 1000, now),
        )
        assertFalse(
            StallDetector.isStalled(ProjectState.PAUSED, 0, now),
        )
        assertFalse(
            StallDetector.isStalled(ProjectState.COMPLETED, 0, now),
        )
    }

    // ---------- report ----------
    @Test fun reportContainsEvidenceAndBlockers() {
        val criteria = CriteriaBuilder.defaults("Goal X")
        val qa = QaEvaluator.evaluate(criteria, "tiny")
        val report = EvidenceReport.generate(
            ReportInput(
                title = "T", goal = "Goal X",
                finalState = ProjectState.BLOCKED,
                stageLog = listOf("1 INTAKE: ok"),
                attachments = emptyList(),
                research = ResearchPlanner.templatePlan("Goal X"),
                sources = emptyList(), criteria = criteria,
                workPackageVersions = listOf(1), qa = qa,
                correctionsUsed = 2, resultExcerpt = "tiny",
                blockers = listOf("Provider absent"),
                generatedAtMillis = 42,
            ),
        )
        assertTrue(report.contains("Final state: BLOCKED"))
        assertTrue(report.contains("OFFLINE_TEMPLATE"))
        assertTrue(report.contains("Provider absent"))
        assertTrue(report.contains("Corrections used: 2 / 2"))
        assertTrue(report.contains("[FAIL]"))
    }

    // ---------- full pipeline with fake provider ----------
    private class FakeStore : ProjectStore {
        val files = mutableMapOf<String, String>()
        val submissions = mutableMapOf<String, AttemptOutcome>()
        val sources = mutableListOf<String>()
        var saves = 0
        override suspend fun save(assignment: ProjectAssignment) { saves++ }
        override suspend fun event(assignmentId: Long, message: String) {}
        override suspend fun submissionOutcome(key: String) = submissions[key]
        override suspend fun recordSubmission(
            key: String, outcome: AttemptOutcome, detail: String,
        ) { submissions[key] = outcome }
        override suspend fun writeFile(relativePath: String, content: String): String {
            files[relativePath] = content
            return "fake://$relativePath"
        }
        override suspend fun recordSource(url: String, claim: String) {
            sources += url
        }
    }

    private fun longResult(tag: String) =
        "$tag result. " + "Detailed findings with budget notes. ".repeat(20) +
            "Source: https://example.com/reference"

    @Test fun pipelineCompletesWithCorrectionCycle() = runBlocking {
        val store = FakeStore()
        var submissionCalls = 0
        val provider = ProjectProvider { prompt ->
            when {
                prompt.contains("research planner") -> ProviderOutcome.Text(
                    "What do official docs say about this?\n" +
                        "Which versions are supported today?\n" +
                        "What licence and limits apply?",
                )
                prompt.contains("Research these questions") ->
                    ProviderOutcome.Text("Notes. https://example.com/research")
                prompt.contains("Revise the result") -> {
                    submissionCalls++
                    ProviderOutcome.Text(longResult("Corrected"))
                }
                else -> {
                    submissionCalls++
                    // First result deliberately fails QA (too short, no source).
                    ProviderOutcome.Text("tiny")
                }
            }
        }
        val assignment = ProjectAssignment(
            id = 7, title = "Guide", goal = "Write the guide",
            manualQaApproved = true,
        )
        val done = ProjectPipeline(provider, store, now = { 1000L }).run(assignment)
        assertEquals(ProjectState.COMPLETED, done.state)
        assertEquals(1, done.correctionsUsed)
        assertEquals(2, submissionCalls)
        assertEquals(2, done.workPackageVersion)
        assertTrue(store.files.keys.any { it.endsWith("work-package-v1.md") })
        assertTrue(store.files.keys.any { it.endsWith("work-package-v2.md") })
        assertTrue(store.files.keys.any { it.endsWith("result-v2.md") })
        assertTrue(store.files.keys.any { it.endsWith("report.md") })
        assertTrue(done.reportMarkdown.contains("COMPLETED"))
        assertTrue(store.sources.isNotEmpty())
        assertTrue(store.saves > 10) // checkpointed every transition
    }

    @Test fun pipelineProviderAbsentBlocksHonestly() = runBlocking {
        val store = FakeStore()
        val provider = ProjectProvider {
            ProviderOutcome.Failure("BLOCKED_LOCALLY: no API key saved")
        }
        val assignment = ProjectAssignment(id = 8, title = "T", goal = "Do it")
        val done = ProjectPipeline(provider, store, now = { 1000L }).run(assignment)
        assertEquals(ProjectState.BLOCKED, done.state)
        assertTrue(done.blocker.contains("no API key"))
        assertEquals(PlannerSource.OFFLINE_TEMPLATE, done.research!!.source)
        assertTrue(done.resultText.isEmpty())
        assertTrue(done.reportMarkdown.isEmpty())
        // Work package still produced before the honest block.
        assertTrue(store.files.keys.any { it.contains("work-package-v1") })
    }

    @Test fun pipelineManualQaPausesForOwner() = runBlocking {
        val store = FakeStore()
        val provider = ProjectProvider { prompt ->
            when {
                prompt.contains("research planner") ->
                    ProviderOutcome.Failure("no key")
                prompt.contains("Research these questions") ->
                    ProviderOutcome.Text("notes, no source available")
                else -> ProviderOutcome.Text(longResult("Good"))
            }
        }
        val assignment = ProjectAssignment(id = 9, title = "T", goal = "Do it")
        val paused = ProjectPipeline(provider, store, now = { 1000L }).run(assignment)
        assertEquals(ProjectState.PAUSED, paused.state)
        assertTrue(paused.blocker.contains("manual criteria"))
        // Owner approves, resume completes.
        paused.manualQaApproved = true
        val done = ProjectPipeline(provider, store, now = { 2000L }).run(paused)
        assertEquals(ProjectState.COMPLETED, done.state)
    }

    @Test fun pipelineDuplicateGuardInspectFirst() = runBlocking {
        val store = FakeStore()
        var calls = 0
        val provider = ProjectProvider { prompt ->
            calls++
            when {
                prompt.contains("research planner") ->
                    ProviderOutcome.Failure("no key")
                prompt.contains("Research these questions") ->
                    ProviderOutcome.Text("notes")
                else -> ProviderOutcome.Text(longResult("R"))
            }
        }
        val assignment = ProjectAssignment(
            id = 10, title = "T", goal = "Do it", manualQaApproved = true,
        )
        // Pre-seed an uncertain submission for the exact v1 package key by
        // running once with a failing-uncertain provider, then retrying.
        val uncertain = ProjectProvider { prompt ->
            when {
                prompt.contains("research planner") ->
                    ProviderOutcome.Failure("no key")
                prompt.contains("Research these questions") ->
                    ProviderOutcome.Text("notes")
                else -> ProviderOutcome.Failure("network timeout", noEffect = false)
            }
        }
        val first = ProjectPipeline(uncertain, store, now = { 1000L }).run(assignment)
        assertEquals(ProjectState.BLOCKED, first.state)
        val callsBefore = calls
        val second = ProjectPipeline(provider, store, now = { 2000L }).run(first)
        assertEquals(ProjectState.BLOCKED, second.state)
        assertTrue(second.blocker.contains("inspect before any retry"))
        assertEquals(callsBefore, calls) // submission never repeated
    }
}
