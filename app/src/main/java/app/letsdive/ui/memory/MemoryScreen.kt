package app.letsdive.ui.memory

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import app.letsdive.agent.AgentRunner
import app.letsdive.core.memory.BackupArchive
import app.letsdive.core.memory.MemoryEntry
import app.letsdive.core.memory.MemoryKind
import app.letsdive.core.memory.MemorySearch
import app.letsdive.core.learning.LEARNED_PROVENANCE
import app.letsdive.core.learning.LearnedFeed
import app.letsdive.core.memory.ResumePolicy
import app.letsdive.data.LetsdiveDatabase
import app.letsdive.data.MemoryRepository
import app.letsdive.data.SettingsRepository
import app.letsdive.data.WorkspaceManager
import app.letsdive.data.toDomain
import app.letsdive.domain.TaskItem
import app.letsdive.ui.designsystem.DiveSpacing
import app.letsdive.ui.designsystem.diveAnimateItem
import app.letsdive.ui.designsystem.EmptyState
import app.letsdive.ui.designsystem.GlassButton
import app.letsdive.ui.designsystem.LocalIsDark
import app.letsdive.ui.designsystem.diveGreen
import app.letsdive.ui.designsystem.GlassCard
import app.letsdive.ui.designsystem.GlassSectionTitle
import app.letsdive.ui.designsystem.GradientButton
import app.letsdive.ui.designsystem.ScreenTitle
import app.letsdive.ui.designsystem.StatusChip
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Memory & continuity center (spec §2.9J + §7): LETSDIVE_HOME workspace,
 * review/correct/delete memory with provenance, checkpoints with resume,
 * provider handoffs, export/backup/restore with preview + checksums.
 * Secrets are never shown or exported.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MemoryScreen(tasks: List<TaskItem>, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember { LetsdiveDatabase.get(context) }
    val repo = remember { MemoryRepository(db.memoryDao()) }
    val settingsRepo = remember { SettingsRepository(context) }
    val settings by settingsRepo.settings.collectAsState(initial = null)
    val entries by repo.observeEntries().collectAsState(initial = emptyList())
    val checkpoints by repo.observeCheckpoints().collectAsState(initial = emptyList())
    val handoffs by repo.observeHandoffs().collectAsState(initial = emptyList())

    var message by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<MemoryEntry?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<MemoryEntry?>(null) }
    var restorePreview by remember {
        mutableStateOf<Pair<BackupArchive.Preview, Map<String, String>>?>(null)
    }
    var handoffText by remember { mutableStateOf<String?>(null) }

    val workspaceUri = settings?.workspaceUri
    val wsStatus = remember(workspaceUri) {
        WorkspaceManager.status(context, workspaceUri)
    }

    val pickWorkspace = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching { WorkspaceManager.persistPermission(context, uri) }
                settingsRepo.setWorkspaceUri(uri.toString())
                message = withContext(Dispatchers.IO) {
                    WorkspaceManager.createStructure(context, uri.toString())
                }
            }
        }
    }

    fun tasksMarkdown(): String = buildString {
        append("# Tasks\n\n")
        tasks.forEach { t ->
            append("- [").append(t.status.name).append("] ").append(t.title)
            append(" — ").append(t.objective.take(300)).append('\n')
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                message = runCatching {
                    val bytes = repo.createBackup(tasksMarkdown())
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use {
                            it.write(bytes)
                        } ?: error("could not open export file")
                    }
                    "Backup saved. No keys or passwords included."
                }.getOrElse { "Export failed: ${it.message}" }
            }
        }
    }

    val restoreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val bytes = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use {
                            app.letsdive.core.security.BoundedRead.bytes(
                                it, BackupArchive.MAX_TOTAL_BYTES + BackupArchive.MAX_ENTRY_BYTES.toLong(),
                            )
                        }
                    }.getOrNull()
                }
                if (bytes == null) {
                    message = "Could not read that file."
                } else {
                    restorePreview = BackupArchive.inspect(bytes)
                }
            }
        }
    }

    // "Learned from your work" feed: lessons distilled after every
    // finished task. Shown once here (not duplicated below); every
    // item can be corrected or deleted. Draft skills from lessons
    // wait in Skills for approval, then apply automatically.
    val learned = remember(query, entries) {
        val feed = LearnedFeed.feed(entries.map { it.toDomain() })
        if (query.isBlank()) feed
        else MemorySearch.search(query, feed, limit = 30)
    }
    val visible = remember(query, entries) {
        MemorySearch.search(
            query,
            entries.map { it.toDomain() }
                .filter { it.provenance != LEARNED_PROVENANCE },
            limit = 100,
        )
    }
    val latestCheckpoint = checkpoints.firstOrNull()?.toDomain()

    LazyColumn(
        modifier = modifier.fillMaxSize()
            .padding(horizontal = DiveSpacing.screenMargin, vertical = DiveSpacing.lg),
    ) {
        item {
            ScreenTitle("Memory", "I learn as I work — and remember for you.")
            Spacer(Modifier.height(10.dp))
            StatusChip(
                "Shared with every provider",
                diveGreen(LocalIsDark.current),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Switch AI providers any time — your memory stays, and every " +
                    "provider understands it. Secrets are never stored.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            message?.let {
                Text(
                    it, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(vertical = DiveSpacing.sm),
                )
            }

            GlassSectionTitle("📁  Workspace folder")
            Text(wsStatus.detail, style = MaterialTheme.typography.bodyMedium)
            Text(
                "Exports and backups land here. Keep a backup before uninstalling.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                Modifier.padding(vertical = DiveSpacing.sm),
                horizontalArrangement = Arrangement.spacedBy(DiveSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(DiveSpacing.sm),
            ) {
                GradientButton(
                    if (workspaceUri == null) "Choose folder"
                    else "Change folder",
                    onClick = { pickWorkspace.launch(null) },
                )
                if (workspaceUri != null && wsStatus.accessible) {
                    GlassButton(
                        "Verify structure",
                        onClick = {
                            scope.launch {
                                message = withContext(Dispatchers.IO) {
                                    WorkspaceManager.createStructure(context, workspaceUri)
                                }
                            }
                        },
                    )
                }
            }

            if (latestCheckpoint != null && ResumePolicy.canResume(latestCheckpoint)) {
                GlassSectionTitle("↻  Interrupted task")
                GlassCard(Modifier.fillMaxWidth().padding(vertical = DiveSpacing.sm)) {
                    Column {
                        Text(latestCheckpoint.task, style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Stopped at step ${latestCheckpoint.step} " +
                                "(${latestCheckpoint.status.lowercase()}). " +
                                "Your place was saved; resuming checks the screen first.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        FlowRow(
                            Modifier.padding(top = DiveSpacing.sm),
                            horizontalArrangement =
                                Arrangement.spacedBy(DiveSpacing.sm),
                            verticalArrangement =
                                Arrangement.spacedBy(DiveSpacing.sm),
                        ) {
                            GradientButton("Resume task", onClick = {
                                AgentRunner.resumeCheckpoint(context, latestCheckpoint)
                                message = "Resuming — watch the cursor/captions."
                            })
                            GlassButton(
                                "Discard",
                                onClick = {
                                    scope.launch {
                                        repo.deleteCheckpoint(latestCheckpoint.runId)
                                        message = "Saved place discarded."
                                    }
                                },
                            )
                        }
                    }
                }
            }

            GlassSectionTitle("💾  Backup & restore")
            FlowRow(
                Modifier.padding(vertical = DiveSpacing.sm),
                horizontalArrangement = Arrangement.spacedBy(DiveSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(DiveSpacing.sm),
            ) {
                GradientButton("Export backup", onClick = {
                    exportLauncher.launch("letsdive-backup.zip")
                })
                GlassButton(
                    "Restore…",
                    onClick = { restoreLauncher.launch(arrayOf("application/zip", "*/*")) },
                )
            }
            if (workspaceUri != null && wsStatus.accessible) {
                GlassButton("Back up to my folder", onClick = {
                    scope.launch {
                        val bytes = repo.createBackup(tasksMarkdown())
                        message = withContext(Dispatchers.IO) {
                            WorkspaceManager.writeBackup(
                                context, workspaceUri, bytes,
                                "letsdive-backup-${System.currentTimeMillis()}.zip",
                            )
                        }
                    }
                })
            }

            GlassSectionTitle("⇄  Switch provider")
            Text(
                "Carry a task to another provider with a clean summary.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            GlassButton(
                "Save a summary for later",
                onClick = {
                    scope.launch {
                        val s = settingsRepo.settings.first()
                        val cp = repo.latestCheckpoint()
                        handoffText = repo.generateHandoff(
                            cp?.task ?: "No active task",
                            cp?.providerId ?: s.selectedProviderId,
                            s.selectedProviderId,
                            cp?.history ?: emptyList(),
                        )
                    }
                },
                modifier = Modifier.padding(vertical = DiveSpacing.sm),
            )
            handoffText?.let {
                GlassCard(Modifier.fillMaxWidth()) {
                    Text(it, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (handoffs.isNotEmpty()) {
                Text(
                    "${handoffs.size} saved summar${if (handoffs.size == 1) "y" else "ies"} · latest " +
                        DateFormat.getDateTimeInstance()
                            .format(Date(handoffs.first().createdAtMillis)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            GlassSectionTitle("Learned from your work (${learned.size})")
            Text(
                "After every task — finished or not — I note what " +
                    "worked, which app patterns held, and what went " +
                    "wrong. Secrets are never kept. Draft skills " +
                    "from lessons wait in Skills for your approval; " +
                    "once approved I use them automatically.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (learned.isEmpty()) {
                Text(
                    "Nothing learned yet. Run a task and the first " +
                        "lesson will appear here.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = DiveSpacing.sm),
                )
            }
            learned.forEach { entry ->
                GlassCard(
                    Modifier.fillMaxWidth()
                        .padding(vertical = DiveSpacing.xs),
                ) {
                    Column {
                        Text(
                            entry.title,
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            entry.body,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            "Learned from your work · " +
                                app.letsdive.core.ui.humanTime(
                                    entry.updatedAtMillis,
                                    System.currentTimeMillis(),
                                ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant,
                        )
                        Row {
                            TextButton(onClick = { editing = entry }) {
                                Text("Correct")
                            }
                            TextButton(
                                onClick = { deleteTarget = entry },
                            ) {
                                Text(
                                    "Delete",
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }

            GlassSectionTitle("What I remember (${entries.size})")
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                label = { Text("Search memory") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            GradientButton(
                "Add memory",
                onClick = { showAdd = true },
                modifier = Modifier.padding(vertical = DiveSpacing.sm),
            )
            if (visible.isEmpty()) {
                EmptyState(
                    title = if (entries.isEmpty()) "No memory yet" else "No matches",
                    body = if (entries.isEmpty()) {
                        "Run a task and I will remember the outcome here, automatically."
                    } else {
                        "Try different words."
                    },
                )
            }
        }
        items(visible, key = { it.id }) { entry ->
            GlassCard(diveAnimateItem().fillMaxWidth().padding(vertical = DiveSpacing.xs)) {
                Column {
                    Text(entry.title, style = MaterialTheme.typography.titleSmall)
                    Text(entry.body, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        (if (entry.provenance == "agent-task") "Learned automatically"
                         else if (entry.userConfirmed) "✓ added by you" else "inferred") +
                            (if (entry.project.isNotBlank()) " · ${entry.project}" else "") +
                            " · " + app.letsdive.core.ui.humanTime(
                                entry.updatedAtMillis, System.currentTimeMillis(),
                            ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row {
                        TextButton(onClick = { editing = entry }) { Text("Correct") }
                        TextButton(onClick = { deleteTarget = entry }) {
                            Text(
                                "Delete",
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    if (showAdd || editing != null) {
        MemoryEditDialog(
            initial = editing,
            onDismiss = { showAdd = false; editing = null },
            onSave = { entry ->
                scope.launch {
                    repo.saveEntry(entry)
                    message = "Saved. Shared with every provider."
                }
                showAdd = false; editing = null
            },
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete this memory?") },
            text = { Text("\"${target.title}\" will be permanently removed.") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { repo.deleteEntry(target.id) }
                    deleteTarget = null
                }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            },
        )
    }

    restorePreview?.let { (preview, files) ->
        AlertDialog(
            onDismissRequest = { restorePreview = null },
            title = { Text("Restore preview") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    if (preview.checksumsOk) {
                        "Format v${preview.formatVersion} · ${preview.files.size} files · " +
                            "${preview.totalBytes} bytes · all checksums OK.\n" +
                            preview.files.joinToString("\n") { "• $it" } +
                            "\n\nMemory entries will be imported (existing memory is kept)."
                    } else {
                        "This backup failed verification and will NOT be restored:\n" +
                            preview.problems.joinToString("\n") { "• $it" }
                    },
                )
                }
            },
            confirmButton = {
                if (preview.checksumsOk) {
                    TextButton(onClick = {
                        scope.launch {
                            val n = repo.restoreFrom(files)
                            message = "Restored $n memory entries from backup."
                        }
                        restorePreview = null
                    }) { Text("Restore") }
                }
            },
            dismissButton = {
                TextButton(onClick = { restorePreview = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun MemoryEditDialog(
    initial: MemoryEntry?,
    onDismiss: () -> Unit,
    onSave: (MemoryEntry) -> Unit,
) {
    var title by remember { mutableStateOf(initial?.title ?: "") }
    var body by remember { mutableStateOf(initial?.body ?: "") }
    var project by remember { mutableStateOf(initial?.project ?: "") }
    var kind by remember { mutableStateOf(initial?.kind ?: MemoryKind.PREFERENCE) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add memory" else "Correct memory") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    title, { title = it }, label = { Text("Title") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                )
                OutlinedTextField(
                    body, { body = it }, label = { Text("Detail") },
                    modifier = Modifier.fillMaxWidth().padding(top = DiveSpacing.sm),
                )
                OutlinedTextField(
                    project, { project = it }, label = { Text("Project (optional)") },
                    modifier = Modifier.fillMaxWidth().padding(top = DiveSpacing.sm),
                    singleLine = true,
                )
                FlowRow(
                    Modifier.padding(top = DiveSpacing.sm),
                    horizontalArrangement = Arrangement.spacedBy(DiveSpacing.xs),
                ) {
                    MemoryKind.entries.take(3).forEach { k ->
                        TextButton(onClick = { kind = k }) {
                            Text(
                                (if (k == kind) "● " else "") + k.name.lowercase(),
                            )
                        }
                    }
                }
                Text(
                    "Never add passwords or OTPs — secrets are scrubbed automatically.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = title.isNotBlank() && body.isNotBlank(),
                onClick = {
                    onSave(
                        (initial ?: MemoryEntry(title = "", body = "")).copy(
                            kind = kind, title = title.trim(), body = body.trim(),
                            project = project.trim(), provenance = "owner",
                            userConfirmed = true, confidence = 1f,
                        ),
                    )
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
