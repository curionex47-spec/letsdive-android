package app.letsdive.ui.memory

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import app.letsdive.agent.AgentRunner
import app.letsdive.core.memory.BackupArchive
import app.letsdive.core.memory.MemoryEntry
import app.letsdive.core.memory.MemoryKind
import app.letsdive.core.memory.MemorySearch
import app.letsdive.core.memory.ResumePolicy
import app.letsdive.data.LetsdiveDatabase
import app.letsdive.data.MemoryRepository
import app.letsdive.data.SettingsRepository
import app.letsdive.data.WorkspaceManager
import app.letsdive.data.toDomain
import app.letsdive.domain.TaskItem
import app.letsdive.ui.designsystem.DiveSpacing
import app.letsdive.ui.designsystem.EmptyState
import app.letsdive.ui.designsystem.SectionTitle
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
                    "Backup exported (${bytes.size} bytes, checksums in manifest.json). No secrets included."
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

    val visible = remember(query, entries) {
        MemorySearch.search(query, entries.map { it.toDomain() }, limit = 100)
    }
    val latestCheckpoint = checkpoints.firstOrNull()?.toDomain()

    LazyColumn(
        modifier = modifier.fillMaxSize()
            .padding(horizontal = DiveSpacing.screenMargin, vertical = DiveSpacing.lg),
    ) {
        item {
            Text("Memory", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Your memory belongs to LETSDIVE, not to any provider. " +
                    "Review, correct or delete anything here.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            message?.let {
                Text(
                    it, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(vertical = DiveSpacing.sm),
                )
            }

            SectionTitle("LETSDIVE_HOME workspace")
            Text(wsStatus.detail, style = MaterialTheme.typography.bodyMedium)
            Text(
                "Private indexes, checkpoints and encrypted keys stay in " +
                    "app-private storage; exports/backups go to this folder. " +
                    "Uninstalling may remove app-private data — keep a backup.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.padding(vertical = DiveSpacing.sm)) {
                Button(onClick = { pickWorkspace.launch(null) }) {
                    Text(if (workspaceUri == null) "Choose folder" else "Change folder")
                }
                if (workspaceUri != null && wsStatus.accessible) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                message = withContext(Dispatchers.IO) {
                                    WorkspaceManager.createStructure(context, workspaceUri)
                                }
                            }
                        },
                        modifier = Modifier.padding(start = DiveSpacing.sm),
                    ) { Text("Verify structure") }
                }
            }

            if (latestCheckpoint != null && ResumePolicy.canResume(latestCheckpoint)) {
                SectionTitle("Interrupted task")
                Card(Modifier.fillMaxWidth().padding(vertical = DiveSpacing.sm)) {
                    Column(Modifier.padding(DiveSpacing.md)) {
                        Text(latestCheckpoint.task, style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Stopped at step ${latestCheckpoint.step} " +
                                "(${latestCheckpoint.status.lowercase()}). " +
                                "Checkpoint survived; resume re-checks the screen first.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Row(Modifier.padding(top = DiveSpacing.sm)) {
                            Button(onClick = {
                                AgentRunner.resumeCheckpoint(context, latestCheckpoint)
                                message = "Resuming — watch the cursor/captions."
                            }) { Text("Resume task") }
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        repo.deleteCheckpoint(latestCheckpoint.runId)
                                        message = "Checkpoint discarded."
                                    }
                                },
                                modifier = Modifier.padding(start = DiveSpacing.sm),
                            ) { Text("Discard") }
                        }
                    }
                }
            }

            SectionTitle("Backup & restore")
            Row(Modifier.padding(vertical = DiveSpacing.sm)) {
                Button(onClick = {
                    exportLauncher.launch("letsdive-backup.zip")
                }) { Text("Export backup") }
                OutlinedButton(
                    onClick = { restoreLauncher.launch(arrayOf("application/zip", "*/*")) },
                    modifier = Modifier.padding(start = DiveSpacing.sm),
                ) { Text("Restore…") }
            }
            if (workspaceUri != null && wsStatus.accessible) {
                OutlinedButton(onClick = {
                    scope.launch {
                        val bytes = repo.createBackup(tasksMarkdown())
                        message = withContext(Dispatchers.IO) {
                            WorkspaceManager.writeBackup(
                                context, workspaceUri, bytes,
                                "letsdive-backup-${System.currentTimeMillis()}.zip",
                            )
                        }
                    }
                }) { Text("Backup to LETSDIVE_HOME") }
            }

            SectionTitle("Provider handoff")
            Text(
                "Generate an explicit state summary to continue a task on " +
                    "another provider. Hidden reasoning is never transferred.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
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
            ) { Text("Generate handoff summary") }
            handoffText?.let {
                Card(Modifier.fillMaxWidth()) {
                    Text(
                        it, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(DiveSpacing.md),
                    )
                }
            }
            if (handoffs.isNotEmpty()) {
                Text(
                    "${handoffs.size} handoff(s) saved · latest " +
                        DateFormat.getDateTimeInstance()
                            .format(Date(handoffs.first().createdAtMillis)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SectionTitle("Stored memory (${entries.size})")
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                label = { Text("Search memory") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            Button(
                onClick = { showAdd = true },
                modifier = Modifier.padding(vertical = DiveSpacing.sm),
            ) { Text("Add memory") }
            if (visible.isEmpty()) {
                EmptyState(
                    title = if (entries.isEmpty()) "No memory yet" else "No matches",
                    body = if (entries.isEmpty()) {
                        "Add a preference or project fact, or run an agent task — outcomes are remembered here."
                    } else {
                        "Try different words."
                    },
                )
            }
        }
        items(visible, key = { it.id }) { entry ->
            Card(Modifier.fillMaxWidth().padding(vertical = DiveSpacing.xs)) {
                Column(Modifier.padding(DiveSpacing.md)) {
                    Text(entry.title, style = MaterialTheme.typography.titleSmall)
                    Text(entry.body, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "${entry.kind.name.lowercase()} · source: ${entry.provenance}" +
                            (if (entry.userConfirmed) " · owner-confirmed" else " · inferred") +
                            (if (entry.project.isNotBlank()) " · ${entry.project}" else "") +
                            " · " + DateFormat.getDateInstance()
                                .format(Date(entry.updatedAtMillis)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row {
                        TextButton(onClick = { editing = entry }) { Text("Correct") }
                        TextButton(onClick = { deleteTarget = entry }) { Text("Delete") }
                    }
                }
            }
        }
    }

    if (showAdd || editing != null) {
        MemoryEditDialog(
            initial = editing,
            onDismiss = { showAdd = false; editing = null },
            onSave = { entry ->
                scope.launch {
                    repo.saveEntry(entry)
                    message = "Memory saved (secrets are scrubbed before storage)."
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
                }) { Text("Delete") }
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
            Column {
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
                Row(Modifier.padding(top = DiveSpacing.sm)) {
                    MemoryKind.entries.take(3).forEach { k ->
                        TextButton(onClick = { kind = k }) {
                            Text(
                                (if (k == kind) "● " else "") + k.name.lowercase(),
                            )
                        }
                    }
                }
                Text(
                    "Never enter passwords, OTPs or payment details — they are scrubbed and refused storage as secrets.",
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
