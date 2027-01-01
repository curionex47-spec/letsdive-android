package app.letsdive.ui.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.letsdive.data.ThemeChoice

/**
 * "Obsidian Glass" final tokens (v2.0.0): frontier comparison
 * winner (Sonnet) grafted with Kimi teal-glass/Hinglish plain
 * labels and Qwen token/motion audit tables. Near-black canvas,
 * hairline borders, white primary actions, and ONE teal accent whose
 * only job is live/agent state. No violet, no purple AI gradient.
 * Semantic status colors always paired with a word.
 */
object DiveColors {
    val Ink = Color(0xFF101417)         // light-theme text
    val InkSoft = Color(0xFF1E2328)
    val Paper = Color(0xFFF7F8F9)       // light-theme background
    val PaperSurface = Color(0xFFFFFFFF)
    val Black = Color(0xFF07090D)       // obsidian canvas (winner)
    val Charcoal = Color(0xFF07110F)    // teal-black canvas graft
    val CharcoalSoft = Color(0xFF171B1F)
    val CardDark = Color(0xFF0D1017)    // raised surface
    val Teal = Color(0xFF0F766E)        // signature accent (light; white text ~5.5:1)
    val TealBright = Color(0xFF3EE6C4)  // mint live accent (>10:1 on obsidian)
    val Violet = Color(0xFF4A545E)      // legacy name: neutral grey now
    val VioletBright = Color(0xFFA7B0B8) // legacy name: text/secondary
    val Amber = Color(0xFF92400E)       // warning, used sparingly
    val Green = Color(0xFF047857)       // success
    val Red = Color(0xFFB3261E)         // danger
    val Blue = Color(0xFF1D5FBF)        // information
}

private val LightScheme: ColorScheme = lightColorScheme(
    primary = DiveColors.Teal,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCCFBF1),
    onPrimaryContainer = Color(0xFF04211C),
    secondary = Color(0xFF4A545E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEEF1F3),
    onSecondaryContainer = Color(0xFF101417),
    tertiary = DiveColors.Teal,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFCCFBF1),
    onTertiaryContainer = Color(0xFF04211C),
    background = DiveColors.Paper,
    onBackground = DiveColors.Ink,
    surface = Color(0xFFFFFFFF),
    onSurface = DiveColors.Ink,
    surfaceVariant = Color(0xFFEEF1F3),
    onSurfaceVariant = Color(0xFF4A545E),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF7F8F9),
    surfaceContainer = Color(0xFFEEF1F3),
    surfaceContainerHigh = Color(0xFFE3E8EC),
    surfaceContainerHighest = Color(0xFFD8DEE3),
    outline = Color(0xFF8A949E),
    outlineVariant = Color(0xFFDDE3E8),
    error = DiveColors.Red,
    onError = Color.White,
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
    inverseSurface = Color(0xFF111417),
    inverseOnSurface = Color(0xFFF4F6F8),
    inversePrimary = DiveColors.TealBright,
    scrim = Color(0xFF000000),
)

private val DarkScheme: ColorScheme = darkColorScheme(
    primary = DiveColors.TealBright,
    onPrimary = Color(0xFF04211C),
    primaryContainer = Color(0xFF0B2E2A),
    onPrimaryContainer = Color(0xFF5EEAD4),
    secondary = Color(0xFFA7B0B8),
    onSecondary = Color(0xFF07090D),
    secondaryContainer = Color(0xFF1E2328),
    onSecondaryContainer = Color(0xFFF4F6F8),
    tertiary = Color(0xFF93C5FD),
    onTertiary = Color(0xFF07090D),
    tertiaryContainer = Color(0xFF17263B),
    onTertiaryContainer = Color(0xFF93C5FD),
    background = DiveColors.Black,
    onBackground = Color(0xFFF2F5F9),
    surface = Color(0xFF0D1017),
    onSurface = Color(0xFFF2F5F9),
    surfaceVariant = Color(0xFF171B1F),
    onSurfaceVariant = Color(0xFF9AA6B5),
    surfaceContainerLowest = Color(0xFF07090D),
    surfaceContainerLow = Color(0xFF0D1017),
    surfaceContainer = Color(0xFF13211E),
    surfaceContainerHigh = Color(0xFF171B1F),
    surfaceContainerHighest = Color(0xFF1E2328),
    outline = Color(0xFF3A424B),
    outlineVariant = Color(0xFF1E2A27),
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF4A1512),
    onErrorContainer = Color(0xFFFEE2E2),
    inverseSurface = Color(0xFFF4F6F8),
    inverseOnSurface = Color(0xFF101417),
    inversePrimary = DiveColors.Teal,
    scrim = Color(0xFF000000),
)

/** Type scale (§2.5): hierarchy by weight/spacing, not size inflation. */
private val DiveTypography = Typography(
    displaySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 32.sp, lineHeight = 38.sp),
    headlineSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 30.sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 18.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.4.sp),
)

/** Spacing rhythm: 4 dp base (§2.6). Touch targets stay >= 48 dp. */
object DiveSpacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
    val screenMargin = 20.dp
    val minTouchTarget = 48.dp
}

/**
 * Motion tokens (§3.2). When reduced motion is on, durations collapse to 0
 * so state changes are instant and no information rides on animation.
 */
data class MotionTokens(
    val fastMillis: Int,
    val standardMillis: Int,
    val emphasizedMillis: Int,
    val settleMillis: Int,
    val reducedMotion: Boolean = false,
)

val LocalMotionTokens = staticCompositionLocalOf {
    MotionTokens(fastMillis = 120, standardMillis = 200, emphasizedMillis = 280, settleMillis = 240)
}

@Composable
fun LetsdiveTheme(
    themeChoice: ThemeChoice = ThemeChoice.DARK, // dark is the default look
    reducedMotion: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark = when (themeChoice) {
        ThemeChoice.SYSTEM -> isSystemInDarkTheme()
        ThemeChoice.LIGHT -> false
        ThemeChoice.DARK -> true
    }
    val motion = if (reducedMotion) {
        MotionTokens(0, 0, 0, 0, reducedMotion = true)
    } else {
        MotionTokens(fastMillis = 120, standardMillis = 200, emphasizedMillis = 280, settleMillis = 240)
    }
    // Frost quality: low-RAM devices get the static fallback (near-
    // opaque glass, no continuous animation) so frames stay smooth;
    // everyone else gets full translucent frost over the mesh.
    val context = androidx.compose.ui.platform.LocalContext.current
    val glassQuality = androidx.compose.runtime.remember(context) {
        val activityManager = context.getSystemService(
            android.app.ActivityManager::class.java,
        )
        if (activityManager?.isLowRamDevice == true) {
            GlassQuality.STATIC
        } else {
            GlassQuality.FULL
        }
    }
    CompositionLocalProvider(
        LocalMotionTokens provides motion,
        LocalIsDark provides dark,
        LocalGlassQuality provides glassQuality,
    ) {
        MaterialTheme(
            colorScheme = if (dark) DarkScheme else LightScheme,
            typography = DiveTypography,
            // One radius family: 8 / 12 / 16 / 24 / full-pill buttons.
            // One soft radius family (v2 glass): 10 / 14 / 20 / 28 / 32,
            // full-pill buttons. Radius grows with surface size.
            shapes = Shapes(
                extraSmall = RoundedCornerShape(12.dp),
                small = RoundedCornerShape(16.dp),
                medium = RoundedCornerShape(20.dp),
                large = RoundedCornerShape(28.dp),
                extraLarge = RoundedCornerShape(32.dp),
            ),
        ) {
            // Root Surface: correct background + content color in both
            // themes on every screen (fixes dark-on-dark onboarding).
            Surface(
                color = MaterialTheme.colorScheme.background,
                contentColor = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.fillMaxSize(),
            ) {
                GradientBackground(content = content)
            }
        }
    }
}
