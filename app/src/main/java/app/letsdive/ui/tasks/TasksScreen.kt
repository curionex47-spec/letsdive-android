package app.letsdive.ui.tasks

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.letsdive.domain.TaskItem
import app.letsdive.domain.TaskStatus
import app.letsdive.ui.designsystem.DiveSpacing
import app.letsdive.ui.designsystem.EmptyState
import app.letsdive.ui.designsystem.ErrorState
import app.letsdive.ui.designsystem.LoadingState
import app.letsdive.ui.designsystem.SectionTitle
import app.letsdive.ui.designsystem.StatusPill
import app.letsdive.ui.home.TaskRow
import app.letsdive.ui.home.formatBytes
import java.text.DateFormat
import java.util.Date

/** Tasks library (spec §2.9G): search + real local records. */
@Composable
fun TasksScreen(
    tasks: List<TaskItem>?,
    onOpenTask: (Long) -> Unit,
    onGoHome: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by remember { mutableStateOf("") }
    Column(
        modifier = modifier.fillMaxSize()
            .padding(horizontal = DiveSpacing.screenMargin, vertical = DiveSpacing.lg),
    ) {
        Text("Tasks", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(DiveSpacing.md))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Search tasks" },
            placeholder = { Text("Search tasks") },
            singleLine = true,
        )
        Spacer(Modifier.height(DiveSpacing.md))
        when {
            tasks == null -> LoadingState(label = "Loading tasks…")
            tasks.isEmpty() -> EmptyState(
                title = "No tasks yet",
                body = "Create your first task from Home. It is stored only on this phone.",
                actionLabel = "Go to Home",
                onAction = onGoHome,
            )
            else -> {
                val filtered = tasks.filter {
                    query.isBlank() ||
                        it.title.contains(query, ignoreCase = true) ||
                        it.objective.contains(query, ignoreCase = true)
                }
                if (filtered.isEmpty()) {
                    EmptyState(
                        title = "No matching tasks",
                        body = "Nothing matches \"$query\". Try a shorter search.",
                    )
                } else {
                    LazyColumn {
                        items(filtered, key = { it.id }) { task ->
                            TaskRow(task = task, onClick = { onOpenTask(task.id) })
                        }
                    }
                }
            }
        }
    }
}

/**
 * Task detail backed by the real Room record. Phase 1 honestly shows that
 * execution has not started; pause/cancel/delete act on the stored record.
 */
@Composable
fun TaskDetailScreen(
    task: TaskItem?,
    loadFailed: Boolean,
    onBack: () -> Unit,
    onSetStatus: (TaskItem, TaskStatus) -> Unit,
    onDelete: (TaskItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirmDelete by remember { mutableStateOf(false) }
    Column(
        modifier = modifier.fillMaxSize()
            .padding(horizontal = DiveSpacing.screenMargin, vertical = DiveSpacing.lg),
    ) {
        TextButton(onClick = onBack) { Text("← Back to tasks") }
        when {
            loadFailed -> ErrorState(
                title = "Task could not be loaded",
                body = "The local record could not be read. Your other tasks are unaffected.",
                onRetry = onBack,
            )
            task == null -> LoadingState(label = "Loading task…")
            else -> {
                Spacer(Modifier.height(DiveSpacing.sm))
                Text(task.title, style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(DiveSpacing.sm))
                StatusPill(task.status)
                SectionTitle("Objective")
                Text(task.objective, style = MaterialTheme.typography.bodyLarge)
                SectionTitle("Attachments")
                if (task.attachments.isEmpty()) {
                    Text(
                        "No attachments.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    task.attachments.forEach { a ->
                        Text(
                            "• ${a.displayName}" +
                                (a.sizeBytes?.let { " (${formatBytes(it)})" } ?: "") +
                                " — inventoried, not yet inspected",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(vertical = DiveSpacing.xs),
                        )
                    }
                }
                SectionTitle("State")
                Text(
                    "Saved locally on this phone. Execution (automation and the " +
                        "Project Worker) arrives in later phases, so this task has " +
                        "not been started and nothing has been sent anywhere.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(DiveSpacing.sm))
                Text(
                    "Created ${formatDate(task.createdAtMillis)} · Updated ${formatDate(task.updatedAtMillis)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(DiveSpacing.xl))
                if (task.status == TaskStatus.RECEIVED) {
                    OutlinedButton(
                        onClick = { onSetStatus(task, TaskStatus.PAUSED) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Pause task") }
                }
                if (task.status == TaskStatus.PAUSED) {
                    Button(
                        onClick = { onSetStatus(task, TaskStatus.RECEIVED) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Resume (back to Received)") }
                }
                Spacer(Modifier.height(DiveSpacing.sm))
                OutlinedButton(
                    onClick = { confirmDelete = true },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Delete task", color = MaterialTheme.colorScheme.error) }

                if (confirmDelete) {
                    AlertDialog(
                        onDismissRequest = { confirmDelete = false },
                        title = { Text("Delete this task?") },
                        text = {
                            Text(
                                "The local task record will be deleted from this phone. " +
                                    "Attached files themselves are not deleted.",
                            )
                        },
                        confirmButton = {
                            TextButton(onClick = { confirmDelete = false; onDelete(task) }) {
                                Text("Delete", color = MaterialTheme.colorScheme.error)
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { confirmDelete = false }) { Text("Keep task") }
                        },
                    )
                }
            }
        }
    }
}

private fun formatDate(millis: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(millis))
