package app.letsdive.ui.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.letsdive.domain.TaskStatus

/** Compact status pill: color + text, never color alone (§2.4). */
@Composable
fun StatusPill(status: TaskStatus, modifier: Modifier = Modifier) {
    val (bg, fg) = when (status) {
        TaskStatus.COMPLETED -> DiveColors.Green.copy(alpha = 0.14f) to DiveColors.Green
        TaskStatus.BLOCKED, TaskStatus.FAILED -> DiveColors.Red.copy(alpha = 0.12f) to DiveColors.Red
        TaskStatus.RUNNING -> DiveColors.Green.copy(alpha = 0.14f) to DiveColors.Green
        TaskStatus.PAUSED -> DiveColors.Amber.copy(alpha = 0.16f) to DiveColors.Amber
        TaskStatus.RECEIVED -> MaterialTheme.colorScheme.primaryContainer to
            MaterialTheme.colorScheme.onPrimaryContainer
        TaskStatus.DRAFT, TaskStatus.CANCELLED ->
            MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(modifier = modifier, color = bg, shape = MaterialTheme.shapes.small) {
        Text(
            text = status.label,
            style = MaterialTheme.typography.labelMedium,
            color = fg,
            modifier = Modifier.padding(horizontal = DiveSpacing.sm, vertical = DiveSpacing.xs),
        )
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = modifier.padding(top = DiveSpacing.xl, bottom = DiveSpacing.sm),
    )
}

/** Honest empty state: what is missing and the next useful action (§2.9N). */
@Composable
fun EmptyState(
    modifier: Modifier = Modifier,
    title: String,
    body: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = DiveSpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        BrandMark(
            modifier = Modifier.size(56.dp),
            routeColor = MaterialTheme.colorScheme.outline,
            contentDescription = null,
        )
        Spacer(Modifier.height(DiveSpacing.md))
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(DiveSpacing.xs))
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(DiveSpacing.lg))
            Button(onClick = onAction) { Text(actionLabel) }
        }
    }
}

@Composable
fun LoadingState(modifier: Modifier = Modifier, label: String = "Loading…") {
    Row(
        modifier = modifier.fillMaxWidth().padding(DiveSpacing.xl)
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(start = DiveSpacing.md),
        )
    }
}

/** Error state with a concrete next step and optional retry (§2.9N). */
@Composable
fun ErrorState(
    modifier: Modifier = Modifier,
    title: String,
    body: String,
    onRetry: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = DiveSpacing.xl)
            .semantics { liveRegion = LiveRegionMode.Assertive },
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
        Spacer(Modifier.height(DiveSpacing.xs))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (onRetry != null) {
            Spacer(Modifier.height(DiveSpacing.md))
            OutlinedButton(onClick = onRetry) { Text("Try again") }
        }
    }
}

/** Small colored dot + label row used for truthful state indicators. */
@Composable
fun StateRow(dotColor: Color, label: String, modifier: Modifier = Modifier, detail: String? = null) {
    Row(modifier = modifier.fillMaxWidth().padding(vertical = DiveSpacing.sm), verticalAlignment = Alignment.Top) {
        Surface(color = dotColor, shape = MaterialTheme.shapes.extraSmall, modifier = Modifier.size(10.dp)) {}
        Column(Modifier.padding(start = DiveSpacing.md)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) {
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
