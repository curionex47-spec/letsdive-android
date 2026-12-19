package app.letsdive.ui.tasks

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.letsdive.core.ui.TaskFix
import app.letsdive.core.ui.humanSize
import app.letsdive.core.ui.humanTime
import app.letsdive.core.ui.taskReason
import app.letsdive.domain.TaskItem
import app.letsdive.domain.TaskStatus
import app.letsdive.ui.designsystem.EmptyState
import app.letsdive.ui.designsystem.Entrance
import app.letsdive.ui.designsystem.ErrorState
import app.letsdive.ui.designsystem.GlassButton
import app.letsdive.ui.designsystem.GlassCard
import app.letsdive.ui.designsystem.GlassSectionTitle
import app.letsdive.ui.designsystem.GradientButton
import app.letsdive.ui.designsystem.LoadingState
import app.letsdive.ui.designsystem.ScreenTitle
import app.letsdive.ui.designsystem.StatusChip
import app.letsdive.ui.designsystem.TaskCard
import app.letsdive.ui.designsystem.taskStatusColor

private enum class TaskFilter(val label: String) {
    ALL("All"), ACTIVE("Active"), WAITING("Waiting"), DONE("Done"),
}

/** Tasks (Phase 10): search, filters, swipe to delete, plain reasons. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TasksScreen(
    tasks: List<TaskItem>?,
    hasApiKey: Boolean,
    onOpenTask: (Long) -> Unit,
    onGoHome: () -> Unit,
    onRunTask: (TaskItem) -> Unit = {},
    onDeleteTask: (TaskItem) -> Unit = {},
    onOpenProviders: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(TaskFilter.ALL) }
    Column(
        modifier = modifier.fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        ScreenTitle("Tasks", "Swipe a task away to delete it.")
        Spacer(Modifier.height(12.dp))
        GlassCard(Modifier.fillMaxWidth(), contentPadding = 6.dp) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth()
                    .semantics { contentDescription = "Search tasks" },
                placeholder = { Text("Search tasks") },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                ),
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TaskFilter.entries.forEach { f ->
                if (f == filter) {
                    GradientButton(f.label, onClick = { filter = f })
                } else {
                    GlassButton(f.label, onClick = { filter = f })
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        when {
            tasks == null -> LoadingState(label = "Loading tasks…")
            tasks.isEmpty() -> EmptyState(
                title = "No tasks yet",
                body = "Ask for something on Home — it lands here.",
                actionLabel = "Go to Home",
                onAction = onGoHome,
            )
            else -> {
                val filtered = tasks.filter { task ->
                    val matchesQuery = query.isBlank() ||
                        task.title.contains(query, ignoreCase = true) ||
                        task.objective.contains(query, ignoreCase = true)
                    val matchesFilter = when (filter) {
                        TaskFilter.ALL -> true
                        TaskFilter.ACTIVE -> task.status == TaskStatus.RUNNING
                        TaskFilter.WAITING -> task.status in setOf(
                            TaskStatus.RECEIVED, TaskStatus.PAUSED,
                            TaskStatus.BLOCKED, TaskStatus.DRAFT,
                        )
                        TaskFilter.DONE -> task.status in setOf(
                            TaskStatus.COMPLETED, TaskStatus.FAILED,
                            TaskStatus.CANCELLED,
                        )
                    }
                    matchesQuery && matchesFilter
                }
                if (filtered.isEmpty()) {
                    EmptyState(
                        title = "Nothing matches",
                        body = "Try a different search or filter.",
                    )
                } else {
                    LazyColumn(Modifier.fillMaxSize()) {
                        itemsIndexed(filtered, key = { _, t -> t.id }) { index, task ->
                            val dismissState = rememberSwipeToDismissBoxState(
                                confirmValueChange = { value ->
                                    if (value != SwipeToDismissBoxValue.Settled) {
                                        onDeleteTask(task)
                                        true
                                    } else {
                                        false
                                    }
                                },
                            )
                            Entrance(index) {
                                SwipeToDismissBox(
                                    state = dismissState,
                                    backgroundContent = {
                                        Box(
                                            Modifier.fillMaxSize().padding(16.dp),
                                            contentAlignment = Alignment.CenterEnd,
                                        ) {
                                            Text(
                                                "Delete",
                                                color = Color(0xFFF87171),
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                        }
                                    },
                                ) {
                                    TaskCard(
                                        task = task,
                                        hasApiKey = hasApiKey,
                                        onClick = { onOpenTask(task.id) },
                                        onFix = { fix ->
                                            when (fix) {
                                                TaskFix.ADD_KEY -> onOpenProviders()
                                                TaskFix.RUN_NOW, TaskFix.RESUME,
                                                TaskFix.RETRY -> onRunTask(task)
                                                TaskFix.NONE -> Unit
                                            }
                                        },
                                    )
                                }
                            }
                        }
                        item { Spacer(Modifier.height(110.dp)) }
                    }
                }
            }
        }
    }
}

/**
 * Task detail (Phase 10): fully scrollable, status + plain reason first,
 * full prompt, attachments (any type), result, run/retry/delete.
 */
@Composable
fun TaskDetailScreen(
    task: TaskItem?,
    loadFailed: Boolean,
    hasApiKey: Boolean,
    onBack: () -> Unit,
    onSetStatus: (TaskItem, TaskStatus) -> Unit,
    onDelete: (TaskItem) -> Unit,
    onRunTask: (TaskItem) -> Unit = {},
    onOpenProviders: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var confirmDelete by remember { mutableStateOf(false) }
    Column(
        modifier = modifier.fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        app.letsdive.ui.designsystem.BackChip(label = "Tasks", onBack = onBack)
        when {
            loadFailed -> ErrorState(
                title = "Couldn't load this task",
                body = "Your other tasks are fine.",
                onRetry = onBack,
            )
            task == null -> LoadingState(label = "Loading…")
            else -> {
                val reason = taskReason(task.status, hasApiKey)
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                ) {
                    Entrance(0) {
                        Column {
                            Text(
                                task.title,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                StatusChip(task.status.label, taskStatusColor(task.status))
                                Text(
                                    humanTime(task.updatedAtMillis, System.currentTimeMillis()),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Entrance(1) {
                        GlassCard(Modifier.fillMaxWidth()) {
                            Text(
                                task.statusReason ?: reason.text,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                            )
                            if (reason.fix != TaskFix.NONE && reason.fixLabel != null) {
                                Spacer(Modifier.height(12.dp))
                                GradientButton(
                                    text = reason.fixLabel,
                                    onClick = {
                                        when (reason.fix) {
                                            TaskFix.ADD_KEY -> onOpenProviders()
                                            else -> onRunTask(task)
                                        }
                                    },
                                )
                            }
                        }
                    }

                    GlassSectionTitle("What you asked")
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text(task.objective, style = MaterialTheme.typography.bodyLarge)
                    }

                    if (task.attachments.isNotEmpty()) {
                        GlassSectionTitle("Attachments")
                        task.attachments.forEach { a ->
                            GlassCard(
                                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                contentPadding = 14.dp,
                            ) {
                                Text(
                                    "📎  ${a.displayName}",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    listOfNotNull(
                                        a.mimeType ?: "file",
                                        humanSize(a.sizeBytes),
                                    ).joinToString("  ·  "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    if (!task.resultSummary.isNullOrBlank()) {
                        GlassSectionTitle("Result")
                        GlassCard(Modifier.fillMaxWidth()) {
                            Text(task.resultSummary, style = MaterialTheme.typography.bodyLarge)
                        }
                    }

                    Spacer(Modifier.height(24.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (task.status == TaskStatus.RUNNING) {
                            GlassButton("Pause", onClick = {
                                app.letsdive.agent.AgentRunner.pause()
                                onSetStatus(task, TaskStatus.PAUSED)
                            })
                        }
                        GlassButton("Delete", onClick = { confirmDelete = true })
                    }
                    Spacer(Modifier.height(110.dp))
                }

                if (confirmDelete) {
                    AlertDialog(
                        onDismissRequest = { confirmDelete = false },
                        title = { Text("Delete this task?") },
                        text = { Text("The task record goes. Attached files stay.") },
                        confirmButton = {
                            TextButton(onClick = { confirmDelete = false; onDelete(task) }) {
                                Text("Delete", color = MaterialTheme.colorScheme.error)
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { confirmDelete = false }) {
                                Text("Keep")
                            }
                        },
                    )
                }
            }
        }
    }
}
