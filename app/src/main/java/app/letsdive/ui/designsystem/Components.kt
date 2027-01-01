package app.letsdive.ui.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.letsdive.domain.TaskStatus

/** Compact status pill: color + text, never color alone (§2.4). */
@Composable
fun StatusPill(status: TaskStatus, modifier: Modifier = Modifier) {
    // Deep status hues read well on white but sink into black; dark theme
    // uses brightened foregrounds on the same translucent tint.
    val dark = LocalIsDark.current
    val green = if (dark) Color(0xFF4ADE80) else DiveColors.Green
    val red = if (dark) Color(0xFFF87171) else DiveColors.Red
    val amber = if (dark) Color(0xFFFBBF24) else DiveColors.Amber
    val (bg, fg) = when (status) {
        TaskStatus.COMPLETED -> green.copy(alpha = 0.16f) to green
        TaskStatus.BLOCKED, TaskStatus.FAILED -> red.copy(alpha = 0.16f) to red
        TaskStatus.RUNNING -> green.copy(alpha = 0.16f) to green
        TaskStatus.PAUSED -> amber.copy(alpha = 0.18f) to amber
        TaskStatus.RECEIVED -> MaterialTheme.colorScheme.primaryContainer to
            MaterialTheme.colorScheme.onPrimaryContainer
        TaskStatus.DRAFT, TaskStatus.CANCELLED ->
            MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }
    val animatedBg by androidx.compose.animation.animateColorAsState(
        targetValue = bg,
        animationSpec = DiveMotion.effects(rememberReducedMotion()),
        label = "statusPillBg",
    )
    val animatedFg by androidx.compose.animation.animateColorAsState(
        targetValue = fg,
        animationSpec = DiveMotion.effects(rememberReducedMotion()),
        label = "statusPillFg",
    )
    Surface(modifier = modifier, color = animatedBg, shape = RoundedCornerShape(50)) {
        Text(
            text = status.label,
            style = MaterialTheme.typography.labelMedium,
            color = animatedFg,
            maxLines = 1,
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
        modifier = modifier.fillMaxWidth()
            .padding(horizontal = DiveSpacing.lg, vertical = DiveSpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        BrandMark(
            modifier = Modifier.size(56.dp),
            routeColor = MaterialTheme.colorScheme.outline,
            contentDescription = null,
        )
        Spacer(Modifier.height(DiveSpacing.md))
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(DiveSpacing.xs))
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(DiveSpacing.lg))
            GradientButton(text = actionLabel, onClick = onAction)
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
        WorkingDots()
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
            GlassButton(text = "Try again", onClick = onRetry)
        }
    }
}

/** Small colored dot + label row used for truthful state indicators. */
@Composable
fun StateRow(dotColor: Color, label: String, modifier: Modifier = Modifier, detail: String? = null) {
    Row(modifier = modifier.fillMaxWidth().padding(vertical = DiveSpacing.sm), verticalAlignment = Alignment.Top) {
        Box(
            Modifier.padding(top = 7.dp).size(10.dp).clip(CircleShape)
                .background(dotColor),
        )
        Column(Modifier.weight(1f).padding(start = DiveSpacing.md)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) {
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
