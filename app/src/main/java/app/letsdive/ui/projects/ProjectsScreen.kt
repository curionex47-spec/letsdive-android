package app.letsdive.ui.projects

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.letsdive.agent.AgentRunner
import app.letsdive.core.project.AcceptanceCriterion
import app.letsdive.core.project.CriterionCheck
import app.letsdive.core.project.ProjectAssignment
import app.letsdive.core.project.ProjectState
import app.letsdive.core.project.StallDetector
import app.letsdive.data.LetsdiveDatabase
import app.letsdive.data.ProjectRepository
import app.letsdive.data.toAssignment
import app.letsdive.project.ProjectWorkerRunner
import app.letsdive.ui.designsystem.DiveSpacing
import app.letsdive.ui.designsystem.EmptyState
import app.letsdive.ui.designsystem.GlassSectionTitle as SectionTitle
import kotlinx.coroutines.launch

/**
 * Projects destination (Phase 7 Project Worker): create assignments with
 * SAF attachments, watch honest stage progress, edit versioned criteria,
 * review QA, approve manual criteria, read the evidence report.
 * Provider absence shows as BLOCKED with the exact reason — never faked.
 */
@Composable
fun ProjectsScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = remember {
        ProjectRepository(LetsdiveDatabase.get(context).projectDao())
    }
    val projects by repo.observeAll().collectAsState(initial = emptyList())
    val running by ProjectWorkerRunner.running.collectAsState()
    var openId by remember { mutableStateOf<Long?>(null) }
    var showCreate by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    val open = projects.firstOrNull { it.id == openId }?.toAssignment()
    if (open != null) {
        ProjectDetail(
            assignment = open,
            isRunning = open.id in running,
            onBack = { openId = null },
            modifier = modifier,
        )
        return
    }

    LazyColumn(modifier = modifier.fillMaxSize().padding(horizontal = DiveSpacing.lg)) {
        item {
            SectionTitle("Projects — autonomous worker")
            Text(
                "Give an assignment once: intake, research plan, work package, " +
                    "free-provider execution, independent QA, bounded corrections " +
                    "and an evidence report. Every stage is checkpointed.",
                style = MaterialTheme.typography.bodyMedium,
            )
            message?.let {
                Text(it, modifier = Modifier.padding(top = DiveSpacing.sm))
            }
            Button(
                onClick = { showCreate = true },
                modifier = Modifier.padding(vertical = DiveSpacing.md),
            ) { Text("New assignment") }
        }
        if (projects.isEmpty()) {
            item {
                EmptyState(
                    title = "No projects yet",
                    body = "Create an assignment with a goal and optional " +
                        "txt/md attachments. Without a free provider key the " +
                        "worker still plans and packages, then blocks honestly " +
                        "at submission.",
                )
            }
        }
        items(projects, key = { it.id }) { entity ->
            val a = entity.toAssignment()
            val stalled = StallDetector.isStalled(
                a.state, a.lastProgressAtMillis, System.currentTimeMillis(),
            ) && a.id !in running
            app.letsdive.ui.designsystem.GlassCard(
                modifier = Modifier.fillMaxWidth().padding(bottom = DiveSpacing.sm),
                onClick = { openId = a.id },
            ) {
                    Text(a.title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        a.goal.take(140),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "State: ${a.state.name}" +
                            (if (a.id in running) " · running" else "") +
                            (if (stalled) " · STALLED (no progress 10m+)" else "") +
                            " · work package v${a.workPackageVersion}" +
                            " · corrections ${a.correctionsUsed}/2",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (a.blocker.isNotBlank()) {
                        Text(
                            a.blocker,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
            }
        }
    }

    if (showCreate) {
        CreateAssignmentDialog(
            onDismiss = { showCreate = false },
            onCreate = { title, goal, contextText, uris ->
                showCreate = false
                scope.launch {
                    val (attachments, extracted) =
                        ProjectWorkerRunner.intakeAttachments(context, uris)
                    val id = repo.create(
                        ProjectAssignment(
                            id = 0, title = title, goal = goal,
                            context = contextText, attachments = attachments,
                            extractedContext = extracted,
                            lastProgressAtMillis = System.currentTimeMillis(),
                        ),
                    )
                    message = "Assignment created. Starting worker…"
                    openId = id
                    ProjectWorkerRunner.run(context, id)
                }
            },
        )
    }
}

@Composable
private fun CreateAssignmentDialog(
    onDismiss: () -> Unit,
    onCreate: (String, String, String, List<Uri>) -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var goal by remember { mutableStateOf("") }
    var contextText by remember { mutableStateOf("") }
    var uris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { picked -> if (picked.isNotEmpty()) uris = picked }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New assignment") },
        text = {
            Column {
                OutlinedTextField(
                    value = title, onValueChange = { title = it },
                    label = { Text("Title") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = goal, onValueChange = { goal = it },
                    label = { Text("Goal — exact outcome wanted") },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    minLines = 3,
                )
                OutlinedTextField(
                    value = contextText, onValueChange = { contextText = it },
                    label = { Text("Context / constraints (optional)") },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    minLines = 2,
                )
                OutlinedButton(
                    onClick = { picker.launch(arrayOf("*/*")) },
                    modifier = Modifier.padding(top = 8.dp),
                ) {
                    Text(
                        if (uris.isEmpty()) "Attach files (txt/md extracted)"
                        else "${uris.size} file(s) attached — tap to change",
                    )
                }
                Text(
                    "Other types are inventoried as uninspected, never discarded. " +
                        "Extraction guard: 2 MB per file.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            Button(
                enabled = title.isNotBlank() && goal.isNotBlank(),
                onClick = { onCreate(title.trim(), goal.trim(), contextText.trim(), uris) },
            ) { Text("Create & run") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun ProjectDetail(
    assignment: ProjectAssignment,
    isRunning: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = remember {
        ProjectRepository(LetsdiveDatabase.get(context).projectDao())
    }
    var showReport by remember { mutableStateOf(false) }
    var showResult by remember { mutableStateOf(false) }
    var editingCriteria by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val a = assignment
    val terminal = a.state == ProjectState.COMPLETED ||
        a.state == ProjectState.CANCELLED || a.state == ProjectState.FAILED

    LazyColumn(modifier = modifier.fillMaxSize().padding(horizontal = DiveSpacing.lg)) {
        stickyHeader {
            app.letsdive.ui.designsystem.BackChip(
                label = "Projects", onBack = onBack,
                modifier = Modifier.padding(vertical = 10.dp),
            )
        }
        item {
            Text(a.title, style = MaterialTheme.typography.headlineSmall)
            Text(a.goal, style = MaterialTheme.typography.bodyMedium)
            Text(
                "State: ${a.state.name}" +
                    (if (isRunning) " · running now" else "") +
                    " · corrections ${a.correctionsUsed}/2" +
                    " · work package v${a.workPackageVersion}",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = DiveSpacing.sm),
            )
            if (a.blocker.isNotBlank()) {
                Text(
                    a.blocker, color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = DiveSpacing.sm),
                )
            }
            FlowRow(
                Modifier.padding(vertical = DiveSpacing.md),
                horizontalArrangement = Arrangement.spacedBy(DiveSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(DiveSpacing.sm),
            ) {
                if (!terminal && !isRunning) {
                    Button(onClick = { ProjectWorkerRunner.run(context, a.id) }) {
                        Text(
                            when (a.state) {
                                ProjectState.RECEIVED -> "Run worker"
                                ProjectState.PAUSED, ProjectState.BLOCKED -> "Resume"
                                else -> "Continue"
                            },
                        )
                    }
                }
                if (isRunning) {
                    OutlinedButton(
                        onClick = { ProjectWorkerRunner.requestPause(a.id) },
                    ) { Text("Pause after stage", maxLines = 1, softWrap = false) }
                }
                OutlinedButton(
                    onClick = {
                        AgentRunner.start(
                            context,
                            "Work on this project goal in apps if needed: ${a.goal}",
                        )
                    },
                    modifier = Modifier.padding(start = DiveSpacing.sm),
                ) { Text("Run agent in apps", maxLines = 1, softWrap = false) }
            }
            if (a.state == ProjectState.PAUSED && a.qa != null &&
                a.qa!!.failed.isEmpty() && !a.manualQaApproved
            ) {
                Button(onClick = {
                    scope.launch {
                        val fresh = repo.load(a.id) ?: return@launch
                        fresh.manualQaApproved = true
                        repo.save(fresh)
                        repo.event(a.id, "Owner approved manual QA criteria.")
                        ProjectWorkerRunner.run(context, a.id)
                    }
                }) { Text("Approve manual QA & finish") }
            }
        }
        item { SectionTitle("Attachments") }
        if (a.attachments.isEmpty()) {
            item { Text("None attached.", style = MaterialTheme.typography.bodyMedium) }
        }
        items(a.attachments) { att ->
            Text(
                "• ${att.input.displayName} — ${att.state.name}" +
                    (if (att.extractedChars > 0) " (${att.extractedChars} chars)" else "") +
                    "\n  ${att.reason}" +
                    (att.duplicateOf?.let { "\n  Possible duplicate of $it" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(bottom = DiveSpacing.sm),
            )
        }
        item {
            SectionTitle("Research")
            a.research?.let { plan ->
                Text(
                    "Planner: ${plan.source.name}" +
                        if (plan.source.name == "OFFLINE_TEMPLATE") {
                            " (provider unavailable — labelled fallback)"
                        } else "",
                    style = MaterialTheme.typography.bodySmall,
                )
                plan.questions.forEach {
                    Text("• $it", style = MaterialTheme.typography.bodyMedium)
                }
            } ?: Text("Not planned yet.", style = MaterialTheme.typography.bodyMedium)
            if (a.researchNotes.isNotBlank()) {
                Text(
                    a.researchNotes.take(1500),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = DiveSpacing.sm),
                )
            }
        }
        item {
            SectionTitle("Acceptance criteria")
            a.criteria?.let { set ->
                Text(
                    "Version ${set.version} — ${set.changeNote}",
                    style = MaterialTheme.typography.bodySmall,
                )
                set.criteria.forEach { c ->
                    Text("• ${c.text} [${c.check.name}]",
                        style = MaterialTheme.typography.bodyMedium)
                }
                OutlinedButton(
                    onClick = { editingCriteria = true },
                    modifier = Modifier.padding(top = DiveSpacing.sm),
                ) { Text("Edit criteria (new version)") }
            } ?: Text("Generated at intake.", style = MaterialTheme.typography.bodyMedium)
        }
        item {
            SectionTitle("Independent QA")
            a.qa?.let { qa ->
                Text("Overall: ${qa.overall.name}",
                    style = MaterialTheme.typography.titleSmall)
                qa.items.forEach { item ->
                    Text(
                        "[${item.verdict.name}] ${item.criterionText}\n  ${item.evidence}",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(bottom = DiveSpacing.sm),
                    )
                }
            } ?: Text("QA runs after a result is retrieved.",
                style = MaterialTheme.typography.bodyMedium)
        }
        item {
            SectionTitle("Result & report")
            Row {
                OutlinedButton(
                    enabled = a.resultText.isNotBlank(),
                    onClick = { showResult = !showResult },
                ) { Text(if (showResult) "Hide result" else "View result") }
                OutlinedButton(
                    enabled = a.reportMarkdown.isNotBlank(),
                    onClick = { showReport = !showReport },
                    modifier = Modifier.padding(start = DiveSpacing.sm),
                ) { Text(if (showReport) "Hide report" else "Evidence report") }
            }
            if (a.resultText.isBlank()) {
                Text(
                    "No result yet — nothing is marked complete without one.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (showResult) Text(a.resultText, style = MaterialTheme.typography.bodyMedium)
            if (showReport) {
                Text(a.reportMarkdown, style = MaterialTheme.typography.bodySmall)
            }
        }
        item { SectionTitle("Stage evidence") }
        items(a.stageLog.reversed()) { line ->
            Text(line, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(bottom = 4.dp))
        }
        item {
            OutlinedButton(
                onClick = { confirmDelete = true },
                modifier = Modifier.padding(vertical = DiveSpacing.lg),
            ) { Text("Delete project") }
        }
    }

    if (editingCriteria) {
        EditCriteriaDialog(
            assignment = a,
            onDismiss = { editingCriteria = false },
            onSave = { edited, note ->
                editingCriteria = false
                scope.launch {
                    val fresh = repo.load(a.id) ?: return@launch
                    repo.reviseCriteria(fresh, edited, note)
                }
            },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete project?") },
            text = {
                Text(
                    "Deletes the in-app record and audit log. Files already " +
                        "written to LETSDIVE_HOME/projects stay untouched.",
                )
            },
            confirmButton = {
                Button(onClick = {
                    confirmDelete = false
                    scope.launch { repo.delete(a.id); onBack() }
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun EditCriteriaDialog(
    assignment: ProjectAssignment,
    onDismiss: () -> Unit,
    onSave: (List<AcceptanceCriterion>, String) -> Unit,
) {
    val existing = assignment.criteria?.criteria.orEmpty()
    var lines by remember {
        mutableStateOf(existing.joinToString("\n") { it.text })
    }
    var note by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit criteria — new version") },
        text = {
            Column {
                Text(
                    "One criterion per line. Existing automated checks are kept " +
                        "by position; new lines become manual checks. History is " +
                        "never overwritten.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = lines, onValueChange = { lines = it },
                    label = { Text("Criteria") }, minLines = 4,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                OutlinedTextField(
                    value = note, onValueChange = { note = it },
                    label = { Text("What changed and why (required)") },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            Button(
                enabled = note.isNotBlank() && lines.isNotBlank(),
                onClick = {
                    val edited = lines.lines().map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .mapIndexed { index, text ->
                            val old = existing.getOrNull(index)
                            AcceptanceCriterion(
                                id = old?.id ?: "c${index + 1}",
                                text = text,
                                check = old?.check ?: CriterionCheck.MANUAL,
                                parameter = old?.parameter ?: "",
                            )
                        }
                    onSave(edited, note.trim())
                },
            ) { Text("Save new version") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
