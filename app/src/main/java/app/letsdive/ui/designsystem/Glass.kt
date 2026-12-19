package app.letsdive.ui.designsystem

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Phase 10 signature look (owner directive): ONE aurora gradient —
 * indigo -> violet -> teal — over deep navy (dark) / soft periwinkle
 * (light), frosted-glass surfaces floating above it. Implemented
 * natively in Compose; inspiration documented in docs/UI_PHASE10.md.
 * Glass = translucent fill + 1dp light border + soft shadow. No real
 * backdrop blur: it is GPU-expensive on mid-range phones and Compose
 * blur does not sample what is behind a surface anyway.
 */
object DiveGradient {
    val Indigo = Color(0xFF4F46E5)
    val Violet = Color(0xFF9333EA)
    val Teal = Color(0xFF14B8A6)
    val Cyan = Color(0xFF22D3EE)

    val signature: Brush = Brush.linearGradient(listOf(Indigo, Violet, Teal))
    val signatureSoft: Brush = Brush.linearGradient(
        listOf(Indigo.copy(alpha = 0.85f), Violet.copy(alpha = 0.85f), Teal.copy(alpha = 0.85f)),
    )
}

val LocalIsDark = staticCompositionLocalOf { true }

/** Static aurora backdrop: base wash + three soft colour orbs. Drawn once
 *  per frame by Canvas; no animation loop, so scrolling stays cheap. */
@Composable
fun GradientBackground(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val dark = LocalIsDark.current
    Box(modifier = modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(
                brush = Brush.verticalGradient(
                    if (dark) listOf(Color(0xFF0A0F2A), Color(0xFF070B1E), Color(0xFF04141C))
                    else listOf(Color(0xFFEEF2FF), Color(0xFFF5F3FF), Color(0xFFECFDF9)),
                ),
            )
            val orbAlpha = if (dark) 0.34f else 0.30f
            fun orb(center: Offset, radius: Float, color: Color) {
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(color.copy(alpha = orbAlpha), Color.Transparent),
                        center = center, radius = radius,
                    ),
                    radius = radius, center = center,
                )
            }
            orb(Offset(size.width * 0.08f, size.height * 0.04f), size.width * 0.85f, DiveGradient.Indigo)
            orb(Offset(size.width * 0.96f, size.height * 0.30f), size.width * 0.75f, DiveGradient.Violet)
            orb(Offset(size.width * 0.25f, size.height * 0.96f), size.width * 0.80f, DiveGradient.Teal)
        }
        content()
    }
}

fun glassFill(dark: Boolean): Color =
    if (dark) Color.White.copy(alpha = 0.07f) else Color.White.copy(alpha = 0.58f)

fun glassBorder(dark: Boolean): Color =
    if (dark) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.75f)

val GlassShape = RoundedCornerShape(24.dp)
val GlassShapeSmall = RoundedCornerShape(18.dp)

/** Frosted glass card. Optional click with ripple-free scale feedback. */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = GlassShape,
    onClick: (() -> Unit)? = null,
    contentPadding: Dp = 18.dp,
    content: @Composable () -> Unit,
) {
    val dark = LocalIsDark.current
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.985f else 1f,
        animationSpec = tween(LocalMotionTokens.current.fastMillis),
        label = "glassPress",
    )
    Box(
        modifier = modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .shadow(elevation = if (dark) 10.dp else 6.dp, shape = shape, clip = false)
            .clip(shape)
            .background(glassFill(dark), shape)
            .border(1.dp, glassBorder(dark), shape)
            .then(
                if (onClick != null) Modifier.clickable(role = Role.Button) { onClick() }
                else Modifier,
            )
            .padding(contentPadding),
    ) {
        Column { content() }
    }
}

/** Primary call-to-action: signature gradient pill, white text. */
@Composable
fun GradientButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier = modifier
            .shadow(if (enabled) 8.dp else 0.dp, shape, clip = false)
            .clip(shape)
            .background(
                if (enabled) DiveGradient.signature
                else Brush.linearGradient(listOf(Color.Gray.copy(alpha = 0.35f), Color.Gray.copy(alpha = 0.35f))),
                shape,
            )
            .clickable(enabled = enabled, role = Role.Button) { onClick() }
            .padding(horizontal = 22.dp, vertical = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = Color.White,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** Quiet glass pill button for secondary actions. */
@Composable
fun GlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val dark = LocalIsDark.current
    val shape = RoundedCornerShape(50)
    Box(
        modifier = modifier
            .clip(shape)
            .background(glassFill(dark), shape)
            .border(1.dp, glassBorder(dark), shape)
            .clickable(enabled = enabled, role = Role.Button) { onClick() }
            .padding(horizontal = 18.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = if (enabled) MaterialTheme.colorScheme.onBackground
            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
        )
    }
}

/** Small status chip: dot + short human label. */
@Composable
fun StatusChip(text: String, dotColor: Color, modifier: Modifier = Modifier) {
    val dark = LocalIsDark.current
    val shape = RoundedCornerShape(50)
    Row(
        modifier = modifier
            .clip(shape)
            .background(glassFill(dark), shape)
            .border(1.dp, glassBorder(dark), shape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(dotColor))
        Text(text, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
fun GlassSectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier.padding(top = 22.dp, bottom = 10.dp),
    )
}

/** Staggered fade+rise entrance. Collapses to instant under reduced motion
 *  (motion tokens are 0 then). Runs once per composition. */
@Composable
fun Entrance(index: Int = 0, content: @Composable () -> Unit) {
    val motion = LocalMotionTokens.current
    var shown by remember { mutableStateOf(motion.standardMillis == 0) }
    LaunchedEffect(Unit) { shown = true }
    val progress by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(
            durationMillis = motion.emphasizedMillis,
            delayMillis = if (motion.standardMillis == 0) 0 else index * 55,
        ),
        label = "entrance",
    )
    Box(
        Modifier.graphicsLayer {
            alpha = progress
            translationY = (1f - progress) * 36f
        },
    ) { content() }
}

/** Gradient text for hero words. */
@Composable
fun GradientText(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.displaySmall.copy(
            brush = DiveGradient.signature,
            fontWeight = FontWeight.Bold,
        ),
        modifier = modifier,
    )
}

@Composable
fun ScreenTitle(title: String, subtitle: String? = null, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        if (subtitle != null) {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
    }
}
