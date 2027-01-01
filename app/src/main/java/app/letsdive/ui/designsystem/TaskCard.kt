package app.letsdive.ui.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.letsdive.core.ui.TaskFix
import app.letsdive.core.ui.humanTime
import app.letsdive.core.ui.taskReason
import app.letsdive.domain.TaskItem
import app.letsdive.domain.TaskStatus

@Composable
fun taskStatusColor(status: TaskStatus): Color {
    val dark = LocalIsDark.current
    return when (status) {
        TaskStatus.RUNNING, TaskStatus.COMPLETED -> diveGreen(dark)
        TaskStatus.BLOCKED, TaskStatus.FAILED -> diveRed(dark)
        TaskStatus.PAUSED -> diveAmber(dark)
        TaskStatus.RECEIVED -> diveIndigo(dark)
        TaskStatus.DRAFT, TaskStatus.CANCELLED -> diveGrey(dark)
    }
}

/**
 * One task, glass card: title, status dot + plain reason, human time,
 * attachments count, and the one-tap fix when it needs something.
 * Never a bare "not started" (Phase 10).
 */
@Composable
fun TaskCard(
    task: TaskItem,
    hasApiKey: Boolean,
    agentRunning: Boolean = false,
    onClick: () -> Unit,
    onFix: (TaskFix) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val reason = taskReason(task.status, hasApiKey, agentRunning)
    val reasonText = task.statusReason?.takeIf {
        task.status == TaskStatus.BLOCKED || task.status == TaskStatus.FAILED ||
            task.status == TaskStatus.PAUSED
    } ?: reason.text
    GlassCard(
        modifier = modifier.fillMaxWidth().padding(vertical = 5.dp)
            .semantics {
                contentDescription = "Task: ${task.title}. ${task.status.label}. $reasonText"
            },
        onClick = onClick,
        contentPadding = 16.dp,
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Box(
                Modifier.padding(top = 6.dp).size(10.dp).clip(CircleShape)
                    .background(taskStatusColor(task.status)),
            )
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(
                    task.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    reasonText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    buildString {
                        append(humanTime(task.updatedAtMillis, System.currentTimeMillis()))
                        if (task.attachments.isNotEmpty()) {
                            append("  ·  ${task.attachments.size} attached")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            StatusChip(task.status.label, taskStatusColor(task.status))
        }
        if (reason.fix != TaskFix.NONE && reason.fixLabel != null) {
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                GradientButton(
                    text = reason.fixLabel,
                    onClick = { onFix(reason.fix) },
                )
            }
        }
    }
}
