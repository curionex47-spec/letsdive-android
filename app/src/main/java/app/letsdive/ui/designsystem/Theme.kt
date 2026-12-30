package app.letsdive.ui.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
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
 * LETSDIVE design tokens. Phase 10 (owner directive): one aurora signature
 * gradient (indigo -> violet -> teal) over deep navy / soft periwinkle,
 * frosted-glass surfaces, fluid motion. See Glass.kt + docs/UI_PHASE10.md.
 * Semantic status colors always paired with text.
 */
object DiveColors {
    val Ink = Color(0xFF10222B)
    val InkSoft = Color(0xFF1B323E)
    val Paper = Color(0xFFF7F5F0)
    val PaperSurface = Color(0xFFFFFFFF)
    val Teal = Color(0xFF0E7C86)        // signature accent (light)
    val TealBright = Color(0xFF35B6C2)  // signature accent (dark)
    val Amber = Color(0xFFB45309)       // warning, used sparingly
    val Green = Color(0xFF1E7A46)       // success
    val Red = Color(0xFFB3261E)         // danger
    val Blue = Color(0xFF1D5FBF)        // information
}

private val LightScheme: ColorScheme = lightColorScheme(
    primary = DiveGradient.Indigo,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE0E7FF),
    onPrimaryContainer = Color(0xFF312E81),
    secondary = Color(0xFF4A6572),
    onSecondary = Color.White,
    background = Color(0xFFF1F4FF),
    onBackground = Color(0xFF141433),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF141433),
    surfaceVariant = Color(0xFFE6E9FA),
    onSurfaceVariant = Color(0xFF4B4E6D),
    outline = Color(0xFF9AA0C7),
    outlineVariant = Color(0xFFD6DAF2),
    error = DiveColors.Red,
    onError = Color.White,
)

private val DarkScheme: ColorScheme = darkColorScheme(
    primary = Color(0xFFA5B4FC),
    onPrimary = Color(0xFF1E1B4B),
    primaryContainer = Color(0xFF312E81),
    onPrimaryContainer = Color(0xFFE0E7FF),
    secondary = Color(0xFFC4B5FD),
    onSecondary = Color(0xFF2E1065),
    background = Color(0xFF070B1E),
    onBackground = Color(0xFFF1F2FF),
    surface = Color(0xFF121736),
    onSurface = Color(0xFFF1F2FF),
    surfaceVariant = Color(0xFF1D2350),
    onSurfaceVariant = Color(0xFFB9BEE6),
    outline = Color(0xFF6B72B8),
    outlineVariant = Color(0xFF2A3170),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
)

/** Type scale (§2.5): hierarchy by weight/spacing, not size inflation. */
private val DiveTypography = Typography(
    displaySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 32.sp, lineHeight = 38.sp),
    headlineSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 30.sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 12.5.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 18.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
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
)

val LocalMotionTokens = staticCompositionLocalOf {
    MotionTokens(fastMillis = 120, standardMillis = 200, emphasizedMillis = 280, settleMillis = 240)
}

@Composable
fun LetsdiveTheme(
    themeChoice: ThemeChoice = ThemeChoice.SYSTEM,
    reducedMotion: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark = when (themeChoice) {
        ThemeChoice.SYSTEM -> isSystemInDarkTheme()
        ThemeChoice.LIGHT -> false
        ThemeChoice.DARK -> true
    }
    val motion = if (reducedMotion) {
        MotionTokens(0, 0, 0, 0)
    } else {
        MotionTokens(fastMillis = 120, standardMillis = 200, emphasizedMillis = 280, settleMillis = 240)
    }
    CompositionLocalProvider(LocalMotionTokens provides motion, LocalIsDark provides dark) {
        MaterialTheme(
            colorScheme = if (dark) DarkScheme else LightScheme,
            typography = DiveTypography,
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
