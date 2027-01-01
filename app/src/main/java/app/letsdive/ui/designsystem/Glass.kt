package app.letsdive.ui.designsystem

import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.delay

/**
 * LETSDIVE v2 frosted glass.
 *
 * How the frost is made, honestly:
 *  - In-app: the backdrop is a STATIC, pre-blurred colour mesh (soft
 *    radial blobs drawn once into a Canvas — zero per-frame cost).
 *    Surfaces above it are translucent with a top sheen, a gradient
 *    hairline edge and tonal depth, so they read as frosted glass
 *    over the mesh without any live blur pass. Compose's own blur
 *    blurs a layer's own content, not what is behind it, so a live
 *    in-app backdrop blur would mean re-rendering the screen behind
 *    every card each frame — exactly the jank this design avoids.
 *  - Overlay (pill / composer / review / capsule arc): real
 *    cross-window blur behind the window on Android 12+ where the
 *    device allows it (see FloatingAssistantService), because there
 *    the thing behind the glass is another app.
 *  - Static fallback ([GlassQuality.STATIC], low-RAM devices): fills
 *    go near-opaque, sheen stays, nothing animates continuously.
 *    Same layout, same contrast, cheaper frames.
 *
 * Contrast is designed, not hoped for: dark glass over the darkest
 * mesh point still gives >12:1 for primary text and >7:1 for
 * secondary text; light glass over the lightest mesh point gives
 * >11:1 / >6:1. Status is always a dot plus a word.
 */
object DiveGradient {
    val Indigo = Color(0xFF0F766E)
    val Violet = Color(0xFF115E59)
    val Teal = Color(0xFF0F766E)   // white text on this ~5.5:1
    val Cyan = Color(0xFF59E6CF)
    val TealBright = Color(0xFF3EE6C4)
    val VioletBright = Color(0xFF00D9B5) // legacy name: Qwen teal graft, no purple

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

/** Full frost, or the cheaper static fallback for low-end devices. */
enum class GlassQuality { FULL, STATIC }

val LocalGlassQuality = staticCompositionLocalOf { GlassQuality.FULL }

/**
 * Pre-blurred mesh backdrop. Drawn once; no animation, no blur pass,
 * no recomposition. The soft blobs are what the translucent glass
 * surfaces frost over — colour depth without a single extra frame.
 */
@Composable
fun GradientBackground(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val dark = LocalIsDark.current
    val quality = LocalGlassQuality.current
    Box(modifier = modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(color = if (dark) DiveColors.Black else DiveColors.Paper)
            val w = size.width
            val h = size.height
            fun blob(cx: Float, cy: Float, r: Float, color: Color) {
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(color, Color.Transparent),
                        center = Offset(cx, cy), radius = r,
                    ),
                    radius = r, center = Offset(cx, cy),
                )
            }
            if (dark) {
                // Deep teal light top-left, steel-slate top-right,
                // a faint teal floor glow. All far below text contrast
                // danger: the brightest mesh point stays near-black.
                blob(w * 0.12f, h * 0.02f, w * 0.85f,
                    DiveGradient.TealBright.copy(alpha = 0.15f))
                blob(w * 0.95f, h * 0.16f, w * 0.75f,
                    Color(0xFF3E6B84).copy(alpha = 0.20f))
                blob(w * 0.55f, h * 1.02f, w * 0.9f,
                    DiveGradient.Teal.copy(alpha = 0.16f))
                if (quality == GlassQuality.FULL) {
                    blob(w * 0.82f, h * 0.62f, w * 0.55f,
                        Color(0xFF2A4A5E).copy(alpha = 0.14f))
                }
            } else {
                blob(w * 0.10f, h * 0.0f, w * 0.85f,
                    Color(0xFF99F6E4).copy(alpha = 0.45f))
                blob(w * 0.98f, h * 0.18f, w * 0.75f,
                    Color(0xFFBAE6FD).copy(alpha = 0.40f))
                blob(w * 0.5f, h * 1.04f, w * 0.9f,
                    Color(0xFFCCFBF1).copy(alpha = 0.50f))
            }
            // Gentle top light so the hero area feels lit, lists calm.
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        (if (dark) Color.White else Color.White)
                            .copy(alpha = if (dark) 0.045f else 0.35f),
                        Color.Transparent,
                    ),
                    startY = 0f, endY = h * 0.42f,
                ),
                size = Size(w, h * 0.42f),
            )
        }
        content()
    }
}

/** Translucent glass fill (frosts over the mesh). Near-opaque in STATIC. */
@Composable
fun glassFill(dark: Boolean): Color {
    val quality = LocalGlassQuality.current
    return if (dark) {
        Color(0xFF13211E).copy(alpha = if (quality == GlassQuality.FULL) 0.72f else 0.94f)
    } else {
        Color.White.copy(alpha = if (quality == GlassQuality.FULL) 0.62f else 0.94f)
    }
}

fun glassBorder(dark: Boolean): Color =
    if (dark) Color.White.copy(alpha = 0.14f)
    else DiveColors.Ink.copy(alpha = 0.12f)

/** Gradient edge: bright where light catches the top, quiet below. */
private fun glassEdgeBrush(dark: Boolean): Brush = Brush.verticalGradient(
    if (dark) {
        listOf(Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0.07f))
    } else {
        listOf(Color.White.copy(alpha = 0.95f), DiveColors.Ink.copy(alpha = 0.10f))
    },
)

/** Diagonal sheen across the top of the glass. */
private fun glassSheenBrush(dark: Boolean): Brush = Brush.linearGradient(
    colors = listOf(
        Color.White.copy(alpha = if (dark) 0.09f else 0.55f),
        Color.White.copy(alpha = 0f),
    ),
    start = Offset(0f, 0f),
    end = Offset(420f, 420f),
)

/**
 * The one glass surface recipe: translucent fill + sheen + gradient
 * edge. [floating] adds a soft shadow for layers that truly float
 * (nav pill, sheets); plain cards get depth from the edge and sheen
 * only — a shadow under a translucent card shows through as an inner
 * rectangle, the old Phase 10 glitch.
 */
@Composable
fun Modifier.glassSurface(
    shape: RoundedCornerShape = GlassShape,
    floating: Boolean = false,
): Modifier {
    val dark = LocalIsDark.current
    var result: Modifier = this
    if (floating) {
        result = result.shadow(
            elevation = 18.dp, shape = shape, clip = false,
            ambientColor = Color.Black.copy(alpha = 0.55f),
            spotColor = Color.Black.copy(alpha = 0.55f),
        )
    }
    return result
        .clip(shape)
        .background(glassFill(dark), shape)
        .background(glassSheenBrush(dark), shape)
        .border(1.dp, glassEdgeBrush(dark), shape)
}

/**
 * Theme-aware status hues. The bright variants read on black but wash
 * out on white, so light theme uses deepened equivalents.
 */
fun diveGreen(dark: Boolean): Color = if (dark) Color(0xFF34D399) else DiveColors.Green
fun diveAmber(dark: Boolean): Color = if (dark) Color(0xFFFBBF24) else DiveColors.Amber
fun diveRed(dark: Boolean): Color = if (dark) Color(0xFFF87171) else DiveColors.Red
fun diveIndigo(dark: Boolean): Color = if (dark) Color(0xFF93C5FD) else DiveColors.Blue
fun diveGrey(dark: Boolean): Color = if (dark) Color(0xFF9AA6B0) else Color(0xFF5B6472)

val GlassShape = RoundedCornerShape(20.dp)
val GlassShapeSmall = RoundedCornerShape(14.dp)

/** Frosted glass card. Clickable cards spring under the finger. */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = GlassShape,
    onClick: (() -> Unit)? = null,
    contentPadding: Dp = 16.dp,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .then(
                if (onClick != null) {
                    Modifier.pressScale(interaction, pressedScale = 0.985f)
                } else {
                    Modifier
                },
            )
            .glassSurface(shape)
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interaction,
                        indication = null,
                        role = Role.Button,
                    ) { onClick() }
                } else {
                    Modifier
                },
            )
            .padding(contentPadding),
    ) {
        Column { content() }
    }
}

/** Primary call-to-action: white acts (dark) / ink acts (light). */
@Composable
fun GradientButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val shape = RoundedCornerShape(50)
    val dark = LocalIsDark.current
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .pressScale(interaction, enabled = enabled)
            .shadow(
                elevation = if (enabled) 10.dp else 0.dp, shape = shape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = 0.45f),
                spotColor = Color.Black.copy(alpha = 0.45f),
            )
            .clip(shape)
            .background(
                brush = when {
                    !enabled -> Brush.linearGradient(
                        listOf(
                            MaterialTheme.colorScheme.surfaceVariant
                                .copy(alpha = 0.75f),
                            MaterialTheme.colorScheme.surfaceVariant
                                .copy(alpha = 0.75f),
                        ),
                    )
                    dark -> Brush.linearGradient(
                        listOf(Color(0xFFFFFFFF), Color(0xFFE8EEF1)),
                    )
                    else -> Brush.linearGradient(
                        listOf(Color(0xFF1B2127), Color(0xFF07090D)),
                    )
                },
                shape = shape,
            )
            .border(
                1.dp,
                if (dark) Color.White.copy(alpha = 0.65f)
                else Color.White.copy(alpha = 0.18f),
                shape,
            )
            .clickable(
                interactionSource = interaction, indication = null,
                enabled = enabled, role = Role.Button,
            ) { onClick() }
            .defaultMinSize(minWidth = 48.dp, minHeight = 52.dp)
            .padding(horizontal = 22.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = when {
                !enabled -> MaterialTheme.colorScheme.onSurfaceVariant
                dark -> Color(0xFF07090D)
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
    val shape = RoundedCornerShape(50)
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .pressScale(interaction, enabled = enabled)
            .glassSurface(shape)
            .clickable(
                interactionSource = interaction, indication = null,
                enabled = enabled, role = Role.Button,
            ) { onClick() }
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .padding(horizontal = 18.dp, vertical = 12.dp),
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

/**
 * Small status chip: dot + short human label. [live] makes the dot
 * breathe — the AI-working state — read in the layer phase only.
 */
@Composable
fun StatusChip(
    text: String,
    dotColor: Color,
    modifier: Modifier = Modifier,
    live: Boolean = false,
) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier = modifier
            .widthIn(max = 220.dp)
            .glassSurface(shape)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        BreathingDot(dotColor, active = live)
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Status dot that gently breathes while work is live. */
@Composable
fun BreathingDot(color: Color, active: Boolean, modifier: Modifier = Modifier) {
    val reduced = rememberReducedMotion()
    val scale = if (active && !reduced) {
        val transition = rememberInfiniteTransition(label = "breathingDot")
        transition.animateFloat(
            initialValue = 0.78f, targetValue = 1.18f,
            animationSpec = infiniteRepeatable(
                animation = tween(820, easing = DiveMotion.standardEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "breathingDotScale",
        )
    } else {
        null
    }
    Box(
        modifier.size(9.dp).graphicsLayer {
            val s = scale?.value ?: 1f
            scaleX = s
            scaleY = s
            alpha = if (active) 1f else 0.92f
        }.clip(CircleShape).background(color),
    )
}

/**
 * Three-dot working indicator. Phase is read inside the Canvas draw
 * lambda, so the loop never recomposes anything. Static dots under
 * reduced motion.
 */
@Composable
fun WorkingDots(modifier: Modifier = Modifier, color: Color = DiveGradient.TealBright) {
    val reduced = rememberReducedMotion()
    val phase = if (reduced) {
        null
    } else {
        val transition = rememberInfiniteTransition(label = "workingDots")
        transition.animateFloat(
            initialValue = 0f, targetValue = (2 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(1050, easing = LinearEasing),
            ),
            label = "workingDotsPhase",
        )
    }
    Canvas(modifier.width(34.dp).height(12.dp)) {
        val p = phase?.value ?: 0f
        val r = 3.2.dp.toPx()
        for (i in 0..2) {
            val lift = if (phase == null) 0f
            else sin(p - i * 0.9f).coerceAtLeast(0f) * 3.4.dp.toPx()
            val a = if (phase == null) 0.85f
            else 0.45f + 0.55f * sin(p - i * 0.9f).coerceAtLeast(0f)
            drawCircle(
                color = color.copy(alpha = a),
                radius = r,
                center = Offset(
                    x = r + i * (size.width - 2 * r) / 2f,
                    y = size.height / 2f - lift,
                ),
            )
        }
    }
}

/**
 * Five listening bars (voice state). Draw-phase reads only; flat
 * bars under reduced motion.
 */
@Composable
fun ListeningBars(modifier: Modifier = Modifier, color: Color = DiveGradient.TealBright) {
    val reduced = rememberReducedMotion()
    val phase = if (reduced) {
        null
    } else {
        val transition = rememberInfiniteTransition(label = "listeningBars")
        transition.animateFloat(
            initialValue = 0f, targetValue = (2 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(900, easing = LinearEasing),
            ),
            label = "listeningBarsPhase",
        )
    }
    Canvas(modifier.width(30.dp).height(18.dp)) {
        val p = phase?.value ?: 0f
        val barW = 3.4.dp.toPx()
        val gap = (size.width - barW * 5) / 4f
        for (i in 0..4) {
            val wave = if (phase == null) 0.45f
            else 0.25f + 0.75f * kotlin.math.abs(sin(p + i * 0.85f))
            val barH = size.height * wave
            drawRoundRect(
                color = color,
                topLeft = Offset(i * (barW + gap), (size.height - barH) / 2f),
                size = Size(barW, barH),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f),
            )
        }
    }
}

@Composable
fun GlassSectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier.padding(top = 24.dp, bottom = 10.dp),
    )
}

/**
 * Staggered spring entrance: fade + rise + a whisper of scale.
 * Collapses to instant under reduced motion. The animated value is
 * read in the layer phase, so entrances never recompose content.
 * Use on screen sections, never inside lazy-list items (it would
 * replay on scroll) — lists use animateItem instead.
 */
@Composable
fun Entrance(index: Int = 0, content: @Composable () -> Unit) {
    val reduced = rememberReducedMotion()
    var shown by remember { mutableStateOf(reduced) }
    LaunchedEffect(Unit) {
        if (!reduced && index > 0) delay(index.coerceAtMost(6) * 28L)
        shown = true
    }
    val progress = animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = DiveMotion.spatial(reduced),
        label = "entrance",
    )
    Box(
        Modifier.graphicsLayer {
            val p = progress.value
            alpha = p.coerceIn(0f, 1f)
            translationY = (1f - p) * 22f
            val s = 0.985f + 0.015f * p
            scaleX = s
            scaleY = s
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
 * Big, easy-to-hit back control for sub-screens: glass pill, pinned
 * by the caller outside the scrolling area so it never scrolls away.
 * Whole pill is one >=48dp target.
 */
@Composable
fun BackChip(label: String = "Back", onBack: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .pressScale(interaction)
            .glassSurface(RoundedCornerShape(50), floating = true)
            .clickable(
                interactionSource = interaction, indication = null,
                role = Role.Button,
            ) { onBack() }
            .defaultMinSize(minHeight = 52.dp)
            .padding(start = 7.dp, end = 20.dp, top = 6.dp, bottom = 6.dp)
            .semantics { contentDescription = if (label == "Back") "Back" else "Back to $label" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape)
                .background(
                    MaterialTheme.colorScheme.surfaceContainerHighest
                        .copy(alpha = 0.85f),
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
 * Destructive action button: solid, high-contrast red so Delete is
 * always clearly visible and tappable in light and dark — never
 * faded glass. Callers confirm before deleting.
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
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .pressScale(interaction, enabled = enabled)
            .clip(shape)
            .background(
                brush = when {
                    enabled -> Brush.linearGradient(
                        listOf(Color(0xFFE0342B), Color(0xFFB91C1C)),
                    )
                    dark -> Brush.linearGradient(
                        listOf(Color(0xFF4A1512), Color(0xFF4A1512)),
                    )
                    else -> Brush.linearGradient(
                        listOf(Color(0xFFF9DEDC), Color(0xFFF9DEDC)),
                    )
                },
                shape = shape,
            )
            .border(1.dp, Color(0xFFFCA5A5).copy(alpha = 0.7f), shape)
            .clickable(
                interactionSource = interaction, indication = null,
                enabled = enabled, role = Role.Button,
            ) { onClick() }
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .padding(horizontal = 18.dp, vertical = 12.dp),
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
