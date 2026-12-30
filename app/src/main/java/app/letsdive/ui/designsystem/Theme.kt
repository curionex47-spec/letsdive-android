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
 * LETSDIVE design tokens. Black-gradient slice: dark is the default look —
 * true black fading to charcoal, dark-glass cards, white text, and one
 * restrained teal -> violet accent used sparingly (primary actions, hero
 * words, selection). Light theme stays clean white/neutral grey with the
 * same accents darkened for contrast. Clean-room tokens; no copied assets.
 * Semantic status colors always paired with text.
 */
object DiveColors {
    val Ink = Color(0xFF111318)         // light-theme text
    val InkSoft = Color(0xFF262A32)
    val Paper = Color(0xFFF6F7F9)       // light-theme background
    val PaperSurface = Color(0xFFFFFFFF)
    val Black = Color(0xFF000000)       // dark gradient, top (true black)
    val Charcoal = Color(0xFF171A20)    // dark gradient, bottom
    val CharcoalSoft = Color(0xFF1E2129)
    val CardDark = Color(0xFF16181E)    // dark-glass card fill base
    val Teal = Color(0xFF0F766E)        // signature accent (light; white text ~5.5:1)
    val TealBright = Color(0xFF2DD4BF)  // signature accent (dark; ~11.3:1 on black)
    val Violet = Color(0xFF6D28D9)      // secondary accent (light)
    val VioletBright = Color(0xFFA78BFA) // secondary accent (dark)
    val Amber = Color(0xFFB45309)       // warning, used sparingly
    val Green = Color(0xFF1E7A46)       // success
    val Red = Color(0xFFB3261E)         // danger
    val Blue = Color(0xFF1D5FBF)        // information
}

private val LightScheme: ColorScheme = lightColorScheme(
    primary = DiveColors.Teal,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCCFBF1),
    onPrimaryContainer = Color(0xFF04211C),
    secondary = DiveColors.Violet,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEDE9FE),
    onSecondaryContainer = Color(0xFF2E1065),
    tertiary = DiveColors.Violet,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFEDE9FE),
    onTertiaryContainer = Color(0xFF2E1065),
    background = DiveColors.Paper,
    onBackground = DiveColors.Ink,
    surface = Color(0xFFFFFFFF),
    onSurface = DiveColors.Ink,
    surfaceVariant = Color(0xFFECEEF2),
    onSurfaceVariant = Color(0xFF454B57),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF0F1F4),
    surfaceContainer = Color(0xFFECEEF2),
    surfaceContainerHigh = Color(0xFFE4E7EC),
    surfaceContainerHighest = Color(0xFFDCE0E7),
    outline = Color(0xFF7C828E),
    outlineVariant = Color(0xFFD3D7DF),
    error = DiveColors.Red,
    onError = Color.White,
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
    inverseSurface = Color(0xFF16181E),
    inverseOnSurface = Color(0xFFF5F6F8),
    inversePrimary = DiveColors.TealBright,
    scrim = Color(0xFF000000),
)

private val DarkScheme: ColorScheme = darkColorScheme(
    primary = DiveColors.TealBright,
    onPrimary = Color(0xFF04211C),
    primaryContainer = Color(0xFF0B2E2A),
    onPrimaryContainer = Color(0xFF99F6E4),
    secondary = DiveColors.VioletBright,
    onSecondary = Color(0xFF1E1033),
    secondaryContainer = Color(0xFF2A1B4A),
    onSecondaryContainer = Color(0xFFDDD6FE),
    tertiary = DiveColors.VioletBright,
    onTertiary = Color(0xFF1E1033),
    tertiaryContainer = Color(0xFF2A1B4A),
    onTertiaryContainer = Color(0xFFDDD6FE),
    background = DiveColors.Black,
    onBackground = Color(0xFFFFFFFF),
    surface = Color(0xFF121418),
    onSurface = Color(0xFFF5F6F8),
    surfaceVariant = Color(0xFF1E2129),
    onSurfaceVariant = Color(0xFFB8BCC6),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF101216),
    surfaceContainer = Color(0xFF16181E),
    surfaceContainerHigh = Color(0xFF1C1F26),
    surfaceContainerHighest = Color(0xFF232730),
    outline = Color(0xFF565D6A),
    outlineVariant = Color(0xFF2B2F38),
    error = Color(0xFFFCA5A5),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF4A1512),
    onErrorContainer = Color(0xFFFEE2E2),
    inverseSurface = Color(0xFFF5F6F8),
    inverseOnSurface = Color(0xFF111318),
    inversePrimary = DiveColors.Teal,
    scrim = Color(0xFF000000),
)

/** Type scale (§2.5): hierarchy by weight/spacing, not size inflation. */
private val DiveTypography = Typography(
    displaySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 32.sp, lineHeight = 38.sp),
    headlineSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 30.sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 12.5.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 18.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 15.sp),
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
