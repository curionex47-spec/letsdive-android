package app.letsdive.ui.designsystem

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer

/**
 * LETSDIVE v2 motion system — one physics language for every movement.
 *
 * Spatial movement (position, size, scale, shape) uses springs: they
 * start fast, settle soft, and can be interrupted mid-flight without a
 * visible jump, which is what makes the pill, bubble, nav and cards
 * feel alive instead of stepped. Effects (opacity, colour) stay
 * critically damped tweens so text never bounces.
 *
 * Performance rule: animated values are read inside `graphicsLayer` /
 * draw lambdas (deferred reads), never in composition, so a running
 * animation invalidates only the layer — no recomposition storm, and
 * scrolling lists stay at display refresh rate.
 *
 * Reduced motion: every spec collapses to an instant tween, so the
 * final state is always correct and nothing is communicated by
 * movement alone.
 */
object DiveMotion {
    /** Emphasised ease for entrances that are not springs. */
    val emphasizedEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    /** Standard ease for exits / small state changes. */
    val standardEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    /** Pill / bubble arrival (winner spec): 420 stiffness, .78 damping. */
    fun <T> spatial(reducedMotion: Boolean): FiniteAnimationSpec<T> =
        if (reducedMotion) tween(0)
        else spring(dampingRatio = 0.78f, stiffness = 420f)

    /** Bottom navigation indicator: 380 / .92, calm, no bounce. */
    fun <T> nav(reducedMotion: Boolean): FiniteAnimationSpec<T> =
        if (reducedMotion) tween(0)
        else spring(dampingRatio = 0.92f, stiffness = 380f)

    /** Sheets / dialogs / call popup: 320 / .86. */
    fun <T> sheet(reducedMotion: Boolean): FiniteAnimationSpec<T> =
        if (reducedMotion) tween(0)
        else spring(dampingRatio = 0.86f, stiffness = 320f)

    /** Card / list-item placement: no overshoot, calm. */
    fun <T> placement(reducedMotion: Boolean): FiniteAnimationSpec<T> =
        if (reducedMotion) tween(0)
        else spring(dampingRatio = 0.9f, stiffness = 320f)

    /** Press feedback: fast in, springy release. */
    fun press(reducedMotion: Boolean): FiniteAnimationSpec<Float> =
        if (reducedMotion) tween(0)
        else spring(dampingRatio = 0.82f, stiffness = 700f)

    /** Opacity / colour: critically damped, never overshoots. */
    fun <T> effects(reducedMotion: Boolean, millis: Int = 200): FiniteAnimationSpec<T> =
        tween(durationMillis = if (reducedMotion) 0 else millis, easing = standardEasing)
}

/** True when the owner turned reduced motion on (motion tokens are 0). */
@Composable
fun rememberReducedMotion(): Boolean = LocalMotionTokens.current.standardMillis == 0

/**
 * Tactile press scale for glass controls. The scale state is read in
 * the layer phase only, so pressing never recomposes the control's
 * content.
 */
@Composable
fun Modifier.pressScale(
    interactionSource: InteractionSource,
    enabled: Boolean = true,
    pressedScale: Float = 0.97f,
): Modifier {
    val reduced = rememberReducedMotion()
    val pressed by interactionSource.collectIsPressedAsState()
    val scale = animateFloatAsState(
        targetValue = if (pressed && enabled) pressedScale else 1f,
        animationSpec = DiveMotion.press(reduced),
        label = "pressScale",
    )
    return this.graphicsLayer {
        val s = scale.value
        scaleX = s
        scaleY = s
    }
}

/**
 * List-item movement: insert / remove / reorder spring into place
 * instead of snapping. Null specs under reduced motion = instant.
 * Keys are required on items for this to track identity.
 */
@Composable
fun androidx.compose.foundation.lazy.LazyItemScope.diveAnimateItem(): Modifier {
    val reduced = rememberReducedMotion()
    return Modifier.animateItem(
        fadeInSpec = if (reduced) null else DiveMotion.effects(false, 220),
        placementSpec = if (reduced) null else DiveMotion.placement(false),
        fadeOutSpec = if (reduced) null else DiveMotion.effects(false, 160),
    )
}
