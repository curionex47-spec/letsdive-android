package app.letsdive.core.overlay

import kotlin.math.roundToInt

/**
 * Pure overlay geometry/state logic (Prompt Phase 2, spec §2.9E/F, §3.3).
 * No Android imports: every rule here is JVM unit-tested. The Android
 * window/service layer only applies these decisions.
 */

enum class DockEdge { LEFT, RIGHT }

data class OverlayPosition(val edge: DockEdge, val yFraction: Float) {
    companion object {
        val DEFAULT = OverlayPosition(DockEdge.RIGHT, 0.35f)
    }
}

object OverlayGeometry {
    const val MIN_ICON_DP = 40
    const val MAX_ICON_DP = 64
    const val DEFAULT_ICON_DP = 48
    const val MIN_OPACITY = 0.35f
    const val MAX_OPACITY = 1.0f
    const val DEFAULT_OPACITY = 0.95f

    fun clampIconDp(dp: Int): Int = dp.coerceIn(MIN_ICON_DP, MAX_ICON_DP)

    fun clampOpacity(opacity: Float): Float =
        if (opacity.isNaN()) DEFAULT_OPACITY else opacity.coerceIn(MIN_OPACITY, MAX_OPACITY)

    /** Keep a window fully on screen; degenerate screens pin to origin. */
    fun clampCoordinate(value: Int, screenSize: Int, windowSize: Int): Int {
        val max = screenSize - windowSize
        if (max <= 0) return 0
        return value.coerceIn(0, max)
    }

    /** Edge chosen by which half the icon centre was released in. */
    fun dockEdge(centerX: Float, screenWidth: Int): DockEdge =
        if (screenWidth <= 0 || centerX >= screenWidth / 2f) DockEdge.RIGHT else DockEdge.LEFT

    fun dockedX(edge: DockEdge, screenWidth: Int, windowWidth: Int, marginPx: Int): Int =
        when (edge) {
            DockEdge.LEFT -> clampCoordinate(marginPx, screenWidth, windowWidth)
            DockEdge.RIGHT -> clampCoordinate(screenWidth - windowWidth - marginPx, screenWidth, windowWidth)
        }

    /** Fraction (0..1) of the usable vertical travel, for rotation-safe restore. */
    fun yFraction(y: Int, screenHeight: Int, windowHeight: Int): Float {
        val travel = screenHeight - windowHeight
        if (travel <= 0) return 0f
        return (y.toFloat() / travel).coerceIn(0f, 1f)
    }

    fun yFromFraction(fraction: Float, screenHeight: Int, windowHeight: Int): Int {
        val travel = (screenHeight - windowHeight).coerceAtLeast(0)
        val f = if (fraction.isNaN()) OverlayPosition.DEFAULT.yFraction else fraction.coerceIn(0f, 1f)
        return (f * travel).roundToInt()
    }

    /** Sanitise a persisted position (corrupt/legacy values fall back safely). */
    fun restore(edgeName: String?, yFraction: Float?): OverlayPosition {
        val edge = runCatching { DockEdge.valueOf(edgeName ?: "") }.getOrDefault(DockEdge.RIGHT)
        val f = yFraction?.takeUnless { it.isNaN() }?.coerceIn(0f, 1f)
            ?: OverlayPosition.DEFAULT.yFraction
        return OverlayPosition(edge, f)
    }

    /** A press becomes a drag only past the touch slop; below it, it's a tap. */
    fun isDrag(dx: Float, dy: Float, touchSlopPx: Float): Boolean =
        dx * dx + dy * dy > touchSlopPx * touchSlopPx
}

/** Floating surface states. PAUSED keeps the icon visible but inert-marked. */
enum class OverlaySurface { HIDDEN, ICON, EXPANDED, PAUSED_ICON }

enum class OverlayEvent {
    SHOW, TAP_ICON, COLLAPSE, PAUSE, RESUME, STOP, PERMISSION_LOST, OPEN_APP,
}

object OverlayStateMachine {
    /**
     * Legal transitions only; anything else returns the current state
     * unchanged so a stray event can never corrupt the surface.
     * PERMISSION_LOST / STOP always hide (graceful revocation, §2.9E).
     */
    fun transition(state: OverlaySurface, event: OverlayEvent): OverlaySurface = when (event) {
        OverlayEvent.STOP, OverlayEvent.PERMISSION_LOST -> OverlaySurface.HIDDEN
        OverlayEvent.SHOW -> if (state == OverlaySurface.HIDDEN) OverlaySurface.ICON else state
        OverlayEvent.TAP_ICON -> when (state) {
            OverlaySurface.ICON, OverlaySurface.PAUSED_ICON -> OverlaySurface.EXPANDED
            OverlaySurface.EXPANDED -> OverlaySurface.ICON
            OverlaySurface.HIDDEN -> state
        }
        OverlayEvent.COLLAPSE, OverlayEvent.OPEN_APP ->
            if (state == OverlaySurface.EXPANDED) OverlaySurface.ICON else state
        OverlayEvent.PAUSE -> when (state) {
            OverlaySurface.ICON, OverlaySurface.EXPANDED -> OverlaySurface.PAUSED_ICON
            else -> state
        }
        OverlayEvent.RESUME ->
            if (state == OverlaySurface.PAUSED_ICON) OverlaySurface.ICON else state
    }

    fun isVisible(state: OverlaySurface): Boolean = state != OverlaySurface.HIDDEN
}

/** Cursor/annotation primitives (spec §2.9F). Demo-driven in Phase 2. */
enum class CursorPrimitive {
    TAP_PULSE, SWIPE_TRAIL, LONG_PRESS_RING, TARGET_HIGHLIGHT, ANNOTATION, FREEHAND_DRAW;

    /** Total visible lifetime; reduced motion shortens to a brief static cue. */
    fun durationMillis(reducedMotion: Boolean): Long = when {
        reducedMotion -> 350L
        this == TAP_PULSE -> 900L // travel + hover + press + ripple
        this == SWIPE_TRAIL -> 650L
        this == LONG_PRESS_RING -> 800L
        this == TARGET_HIGHLIGHT -> 900L
        this == FREEHAND_DRAW -> 1_600L
        else -> 1_600L // ANNOTATION: travel + draw-on + read, then gone
    }
}

object CursorVisibility {
    /**
     * The cursor exists only while a primitive is playing. It is never
     * shown idle, never when the user disabled it, and never while the
     * assistant is globally paused/stopped.
     */
    fun shouldShow(
        cursorEnabled: Boolean,
        surface: OverlaySurface,
        primitiveStartedAtMillis: Long?,
        primitive: CursorPrimitive?,
        nowMillis: Long,
        reducedMotion: Boolean,
    ): Boolean {
        if (!cursorEnabled || primitive == null || primitiveStartedAtMillis == null) return false
        if (surface == OverlaySurface.HIDDEN || surface == OverlaySurface.PAUSED_ICON) return false
        val elapsed = nowMillis - primitiveStartedAtMillis
        return elapsed in 0 until primitive.durationMillis(reducedMotion)
    }

    /** 0..1 progress through a primitive, clamped; 1 when finished. */
    fun progress(
        primitive: CursorPrimitive,
        startedAtMillis: Long,
        nowMillis: Long,
        reducedMotion: Boolean,
    ): Float {
        val duration = primitive.durationMillis(reducedMotion)
        if (duration <= 0) return 1f
        return ((nowMillis - startedAtMillis).toFloat() / duration).coerceIn(0f, 1f)
    }
}
