package app.letsdive.ui.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.letsdive.core.session.SessionGrouping
import app.letsdive.core.ui.humanTime
import app.letsdive.domain.TaskItem
import app.letsdive.domain.TaskStatus

/**
 * Phase 13 talking-session box: one card per session, headline names
 * the work, tap expands the commands inside — each line with status,
 * resume/run and a clearly visible Delete (with confirm). Replaces
 * line-by-line task spam on Home and Tasks.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SessionCard(
    session: SessionGrouping.SessionBox,
    hasApiKey: Boolean,
    onOpenTask: (Long) -> Unit,
    onRunTask: (TaskItem) -> Unit = {},
    onDeleteTask: (TaskItem) -> Unit = {},
    initiallyExpanded: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var expanded by remember(session.sessionId) {
        mutableStateOf(initiallyExpanded)
    }
    GlassCard(
        modifier = modifier.fillMaxWidth().padding(vertical = 5.dp),
        onClick = { expanded = !expanded },
        contentPadding = 16.dp,
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    session.headline,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    "${session.summaryLine}  ·  " +
                        humanTime(
                            session.lastActivityMillis,
                            System.currentTimeMillis(),
                        ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            StatusChip(
                text = when {
                    session.runningCount > 0 -> "Working"
                    session.needsAttention -> "Check"
                    else -> "${session.commandCount}"
                },
                dotColor = when {
                    session.runningCount > 0 -> diveGreen(LocalIsDark.current)
                    session.needsAttention -> diveAmber(LocalIsDark.current)
                    else -> diveIndigo(LocalIsDark.current)
                },
                live = session.runningCount > 0,
            )
            val chevron = androidx.compose.animation.core.animateFloatAsState(
                targetValue = if (expanded) 90f else 0f,
                animationSpec = DiveMotion.spatial(rememberReducedMotion()),
                label = "sessionChevron",
            )
            Text(
                "▸",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .graphicsLayer {
                        rotationZ = chevron.value
                    },
            )
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = expanded,
            enter = androidx.compose.animation.expandVertically(
                animationSpec = DiveMotion.spatial(rememberReducedMotion()),
            ) + androidx.compose.animation.fadeIn(
                DiveMotion.effects(rememberReducedMotion()),
            ),
            exit = androidx.compose.animation.shrinkVertically(
                animationSpec = DiveMotion.spatial(rememberReducedMotion()),
            ) + androidx.compose.animation.fadeOut(
                DiveMotion.effects(rememberReducedMotion(), 140),
            ),
        ) {
          Column {
            Spacer(Modifier.height(10.dp))
            session.tasks.forEach { task ->
                SessionCommandLine(
                    task = task,
                    hasApiKey = hasApiKey,
                    onOpen = { onOpenTask(task.id) },
                    onRun = { onRunTask(task) },
                    onDelete = { onDeleteTask(task) },
                )
            }
          }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SessionCommandLine(
    task: TaskItem,
    hasApiKey: Boolean,
    onOpen: () -> Unit,
    onRun: () -> Unit,
    onDelete: () -> Unit,
) {
    var confirmDelete by remember(task.id) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    task.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    task.statusReason ?: task.status.label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            StatusChip(task.status.label, taskStatusColor(task.status))
        }
        Spacer(Modifier.height(8.dp))
        // FlowRow: buttons wrap to the next line instead of squeezing
        // into vertical letter strips (Phase 13 glitch class).
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            GlassButton("Open", onClick = onOpen)
            when (task.status) {
                TaskStatus.RUNNING -> Unit
                TaskStatus.COMPLETED -> GlassButton(
                    "Run again", onClick = onRun,
                )
                TaskStatus.PAUSED, TaskStatus.BLOCKED,
                TaskStatus.FAILED -> GradientButton(
                    "Resume", onClick = onRun,
                )
                else -> GradientButton("Run", onClick = onRun)
            }
            DangerButton("Delete", onClick = { confirmDelete = true })
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this command?") },
            text = {
                Text(
                    "\"${task.title.take(80)}\" will be removed. " +
                        "Attached files stay.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDelete()
                }) {
                    Text(
                        "Delete",
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold,
                    )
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
