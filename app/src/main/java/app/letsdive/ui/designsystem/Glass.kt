package app.letsdive.ui.designsystem

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.sin

/**
 * Black-gradient look: true black -> charcoal backdrop (dark) or clean
 * white -> neutral grey (light), dark-glass cards, and ONE restrained
 * teal -> violet accent gradient reserved for primary actions, selection
 * and hero words. Implemented natively in Compose; clean-room tokens, no
 * copied assets. Glass = near-solid charcoal/white fill + 1dp hairline
 * border, no elevation shadow (see GradientBackground note). No real
 * backdrop blur: GPU-expensive on mid-range phones and Compose blur does
 * not sample what is behind a surface anyway.
 */
object DiveGradient {
    // Legacy names kept for API compatibility; values retuned to the
    // restrained teal/violet accent pair.
    // Legacy names kept; values are the one teal family now.
    val Indigo = Color(0xFF0F766E)
    val Violet = Color(0xFF115E59)
    val Teal = Color(0xFF0F766E)   // white text on this ~5.5:1
    val Cyan = Color(0xFF2DD4BF)
    val TealBright = Color(0xFF2DD4BF)
    val VioletBright = Color(0xFF5EEAD4)

    /** Selected/filled accent carrying white text (both themes). */
    val signature: Brush = Brush.linearGradient(listOf(Teal, Violet))
    val signatureSoft: Brush = Brush.linearGradient(
        listOf(Teal.copy(alpha = 0.88f), Violet.copy(alpha = 0.88f)),
    )
    /** Accent text/marks on black (live/agent state only). */
    val signatureBright: Brush =
        Brush.linearGradient(listOf(TealBright, VioletBright))
}

val LocalIsDark = staticCompositionLocalOf { true }

/**
 * Black -> charcoal gradient backdrop. ROOT CAUSE of the Phase 10
 * "rectangle inside a rectangle" glitch: GlassCard/GradientButton/nav
 * stacked Modifier.shadow(elevation, clip=false) UNDER a near-transparent
 * fill (alpha 0.07). The elevation shadow is a dark rounded-rect drawn
 * behind the surface; through the translucent fill you could see its
 * inset shape as a second, inner rectangle. Fix: glass surfaces carry
 * NO elevation shadow at all (border + slightly deeper fill give the
 * edge), and the only shadow left is under the fully opaque gradient
 * button. Nested glass-in-glass and opaque M3 Card surfaces were the
 * second source and are flattened at call sites.
 *
 * Cheap motion: the mesh is drawn once into a Canvas scaled 1.18x and
 * drifted with a graphicsLayer translation (compositor transform, read
 * in the draw phase) — no per-frame recomposition, no blur, no redraw
 * of the gradient. A static grain of faint dots adds texture.
 */
@Composable
fun GradientBackground(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val dark = LocalIsDark.current
    // Static backdrop (v1.7.0 performance): drawn once, no infinite
    // drift animation, no grain pass. The black gradient lives in the
    // top 40% and eases into flat bg/base, so lists/forms sit on a
    // calm flat canvas; one faint teal glow marks the hero area.
    Box(modifier = modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(
                color = if (dark) DiveColors.Black else DiveColors.Paper,
            )
            val topH = size.height * 0.40f
            drawRect(
                brush = Brush.verticalGradient(
                    colors = if (dark) {
                        listOf(DiveColors.Charcoal, DiveColors.Black)
                    } else {
                        listOf(Color.White, DiveColors.Paper)
                    },
                    startY = 0f,
                    endY = topH,
                ),
                size = androidx.compose.ui.geometry.Size(size.width, topH),
            )
            if (dark) {
                val glowCenter = Offset(size.width * 0.5f, size.height * 0.10f)
                val glowRadius = size.width * 0.70f
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(
                            DiveGradient.TealBright.copy(alpha = 0.10f),
                            Color.Transparent,
                        ),
                        center = glowCenter, radius = glowRadius,
                    ),
                    radius = glowRadius, center = glowCenter,
                )
            }
        }
        content()
    }
}

/**
 * Clean card fill: near-solid dark glass in dark theme (predictable white
 * -text contrast over any part of the gradient), near-solid white in
 * light. Hairline border does the separating, not shadow or saturation.
 */
fun glassFill(dark: Boolean): Color =
    if (dark) DiveColors.CardDark else Color.White

fun glassBorder(dark: Boolean): Color =
    if (dark) Color.White.copy(alpha = 0.08f)
    else DiveColors.Ink.copy(alpha = 0.10f)

/**
 * Theme-aware status hues. The bright variants read on black (6.4-9.5:1
 * on the dark card) but wash out on white (1.9-3.0:1), so light theme
 * uses deepened equivalents (5.0-6.5:1 on white). Use these for status
 * text and dots instead of hardcoding the bright hexes.
 */
fun diveGreen(dark: Boolean): Color = if (dark) Color(0xFF34D399) else DiveColors.Green
fun diveAmber(dark: Boolean): Color = if (dark) Color(0xFFFBBF24) else DiveColors.Amber
fun diveRed(dark: Boolean): Color = if (dark) Color(0xFFF87171) else DiveColors.Red
fun diveIndigo(dark: Boolean): Color = if (dark) Color(0xFF93C5FD) else DiveColors.Blue
fun diveGrey(dark: Boolean): Color = if (dark) Color(0xFF7C868F) else Color(0xFF5B6472)

val GlassShape = RoundedCornerShape(16.dp)
val GlassShapeSmall = RoundedCornerShape(12.dp)

/** Frosted glass card. No elevation shadow (see GradientBackground note):
 *  border + fill only, so nothing shows through as an inner rectangle. */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = GlassShape,
    onClick: (() -> Unit)? = null,
    contentPadding: Dp = 16.dp,
    content: @Composable () -> Unit,
) {
    val dark = LocalIsDark.current
    Box(
        modifier = modifier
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
    val dark = LocalIsDark.current
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                // White acts (dark) / ink acts (light): the one
                // primary action per screen, never a colour wash.
                when {
                    !enabled -> MaterialTheme.colorScheme.surfaceVariant
                    dark -> Color(0xFFF4F6F8)
                    else -> Color(0xFF101417)
                },
                shape,
            )
            .clickable(enabled = enabled, role = Role.Button) { onClick() }
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .padding(horizontal = 22.dp, vertical = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = when {
                !enabled -> MaterialTheme.colorScheme.onSurfaceVariant
                dark -> Color(0xFF050607)
                else -> Color(0xFFF7F8F9)
            },
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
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
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .padding(horizontal = 18.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = if (enabled) MaterialTheme.colorScheme.onBackground
            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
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
            .widthIn(max = 190.dp)
            .clip(shape)
            .background(glassFill(dark), shape)
            .border(1.dp, glassBorder(dark), shape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(dotColor))
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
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
            translationY = (1f - progress) * 16f
        },
    ) { content() }
}

/** Gradient text for hero words; bright stops on black for contrast. */
@Composable
fun GradientText(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.displaySmall.copy(
            brush = if (LocalIsDark.current) DiveGradient.signatureBright
            else DiveGradient.signature,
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

/**
 * Big, easy-to-hit back control for sub-screens (Phase 11): 56dp glass
 * circle + label, pinned by the caller outside the scrolling area so it
 * never scrolls away or clips under the status bar.
 */
@Composable
fun BackChip(label: String = "Back", onBack: () -> Unit, modifier: Modifier = Modifier) {
    val dark = LocalIsDark.current
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(glassFill(dark), RoundedCornerShape(50))
            .border(1.dp, glassBorder(dark), RoundedCornerShape(50))
            .clickable(role = Role.Button) { onBack() }
            .padding(start = 8.dp, end = 20.dp, top = 6.dp, bottom = 6.dp)
            .semantics { contentDescription = if (label == "Back") "Back" else "Back to $label" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.size(44.dp).clip(CircleShape)
                .background(
                    MaterialTheme.colorScheme.surfaceContainerHighest,
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text("←", color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold)
        }
        Text(
            label,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 200.dp),
        )
    }
}

/**
 * Destructive action button (Phase 13): solid, high-contrast red so
 * Delete is always clearly visible and tappable in light and dark —
 * never faded glass. Callers confirm before deleting.
 */
@Composable
fun DangerButton(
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
            .background(
                when {
                    enabled -> Color(0xFFDC2626)
                    // Disabled: solid muted red tint, never white text on
                    // translucent red (2.1:1 on a light background).
                    dark -> Color(0xFF4A1512)
                    else -> Color(0xFFF9DEDC)
                },
                shape,
            )
            .border(1.dp, Color(0xFFFCA5A5).copy(alpha = 0.7f), shape)
            .clickable(enabled = enabled, role = Role.Button) { onClick() }
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .padding(horizontal = 18.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = when {
                enabled -> Color.White
                dark -> Color(0xFFFCA5A5)
                else -> DiveColors.Red
            },
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
