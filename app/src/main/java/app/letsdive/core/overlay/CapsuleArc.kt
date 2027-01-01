package app.letsdive.core.overlay

import kotlin.math.cos
import kotlin.math.sin

/**
 * v2 capsule arc state + geometry (clean-room mechanism).
 *
 * The floating pill can open a small arc of shortcuts (progress,
 * ask about screen, talk, type, saved tasks, hide). Pure model:
 * the overlay service renders it; every rule — reorder/swap of
 * the middle shortcuts, edge mirroring, half-dock hitbox that
 * never blocks the app underneath, needs-you one-liner — is
 * decided and tested here. The fixed pill remains the fallback
 * when the arc is disabled in Settings.
 */
enum class CapsuleShortcut(val plainWords: String) {
    PROGRESS("See progress"),
    ASK_SCREEN("Ask about this screen"),
    TALK("Talk"),
    TYPE("Type"),
    SAVED_TASKS("Saved tasks"),
    HIDE("Hide"),
    NEW_TASK("New task"),
    OPEN_APP("Open app"),
}

enum class CapsuleState { DOCKED_HALF, PILL, ARC_OPEN, NEEDS_YOU, HIDDEN }

data class CapsuleConfig(
    /** Fixed ends + reorderable middle (owner's order persists). */
    val shortcuts: List<CapsuleShortcut> = DEFAULT_SHORTCUTS,
    val arcEnabled: Boolean = true,
) {
    /** Swap two middle shortcuts; fixed ends cannot move. */
    fun swapMiddle(a: Int, b: Int): CapsuleConfig {
        val middle = 1 until shortcuts.size - 1
        if (a !in middle || b !in middle || a == b) return this
        val next = shortcuts.toMutableList()
        val tmp = next[a]; next[a] = next[b]; next[b] = tmp
        return copy(shortcuts = next)
    }

    /** Replace a middle shortcut with another (no duplicates). */
    fun replaceMiddle(index: Int, with: CapsuleShortcut): CapsuleConfig {
        val middle = 1 until shortcuts.size - 1
        if (index !in middle) return this
        if (with in shortcuts) return this
        val next = shortcuts.toMutableList()
        next[index] = with
        return copy(shortcuts = next)
    }

    companion object {
        val DEFAULT_SHORTCUTS = listOf(
            CapsuleShortcut.PROGRESS,
            CapsuleShortcut.ASK_SCREEN,
            CapsuleShortcut.TALK,
            CapsuleShortcut.TYPE,
            CapsuleShortcut.SAVED_TASKS,
            CapsuleShortcut.HIDE,
        )

        /** Restore persisted names; unknown/duplicate entries drop,
         *  missing fixed ends are repaired, never crash. */
        fun restore(names: List<String>, arcEnabled: Boolean): CapsuleConfig {
            val parsed = names.mapNotNull { name ->
                CapsuleShortcut.entries.firstOrNull { it.name == name }
            }.distinct()
            val middle = parsed.filter {
                it != CapsuleShortcut.PROGRESS && it != CapsuleShortcut.HIDE
            }.take(4)
            val filled = (middle + DEFAULT_SHORTCUTS.filter {
                it != CapsuleShortcut.PROGRESS && it != CapsuleShortcut.HIDE &&
                    it !in middle
            }).take(4)
            return CapsuleConfig(
                shortcuts = listOf(CapsuleShortcut.PROGRESS) + filled +
                    CapsuleShortcut.HIDE,
                arcEnabled = arcEnabled,
            )
        }
    }
}

object CapsuleArcGeometry {
    data class ArcPoint(val x: Float, val y: Float)

    /**
     * Shortcut centres on an arc opening away from [edge].
     * Angles span -70..+70 degrees around the inward horizontal,
     * so the arc never runs off the top/bottom of the screen when
     * the capsule sits mid-edge; callers clamp y to the display.
     */
    fun points(
        count: Int,
        edge: DockEdge,
        radiusPx: Float,
    ): List<ArcPoint> {
        if (count <= 0) return emptyList()
        if (count == 1) {
            val dir = if (edge == DockEdge.LEFT) 1f else -1f
            return listOf(ArcPoint(dir * radiusPx, 0f))
        }
        val spanDeg = 140.0
        return (0 until count).map { i ->
            val angleDeg = -spanDeg / 2 + spanDeg * i / (count - 1)
            val rad = Math.toRadians(angleDeg)
            val dir = if (edge == DockEdge.LEFT) 1.0 else -1.0
            ArcPoint(
                x = (dir * radiusPx * cos(rad)).toFloat(),
                y = (radiusPx * sin(rad)).toFloat(),
            )
        }
    }

    /**
     * Half-dock hitbox: when docked idle, only the on-screen half
     * of the capsule is touchable, so it never blocks the app
     * control underneath the off-screen half.
     */
    fun dockedHitWidth(capsuleWidthPx: Int): Int =
        (capsuleWidthPx / 2).coerceAtLeast(1)

    fun clampArcY(
        centerY: Float,
        screenHeightPx: Int,
        itemRadiusPx: Float,
    ): Float = centerY.coerceIn(
        itemRadiusPx,
        (screenHeightPx - itemRadiusPx).coerceAtLeast(itemRadiusPx),
    )
}

/** Capsule state machine. Needs-you always wins over idle states
 *  and tapping it goes straight to the review card. */
object CapsuleStateMachine {
    fun onTap(state: CapsuleState, arcEnabled: Boolean): CapsuleState =
        when (state) {
            CapsuleState.DOCKED_HALF -> CapsuleState.PILL
            CapsuleState.PILL ->
                if (arcEnabled) CapsuleState.ARC_OPEN else CapsuleState.PILL
            CapsuleState.ARC_OPEN -> CapsuleState.PILL
            CapsuleState.NEEDS_YOU -> CapsuleState.NEEDS_YOU
            CapsuleState.HIDDEN -> CapsuleState.PILL
        }

    fun onIdleTimeout(state: CapsuleState): CapsuleState = when (state) {
        CapsuleState.ARC_OPEN, CapsuleState.PILL -> CapsuleState.DOCKED_HALF
        else -> state
    }

    fun onNeedsYou(state: CapsuleState): CapsuleState =
        if (state == CapsuleState.HIDDEN) state else CapsuleState.NEEDS_YOU

    fun onNeedsYouResolved(state: CapsuleState): CapsuleState =
        if (state == CapsuleState.NEEDS_YOU) CapsuleState.PILL else state

    fun onHide(state: CapsuleState): CapsuleState = CapsuleState.HIDDEN

    /** Blank-area tap closes the arc without reaching the app. */
    fun onBlankAreaTap(state: CapsuleState): CapsuleState =
        if (state == CapsuleState.ARC_OPEN) CapsuleState.PILL else state
}
