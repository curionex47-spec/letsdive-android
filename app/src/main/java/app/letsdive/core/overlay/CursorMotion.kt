package app.letsdive.core.overlay

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Pure cursor motion, freehand geometry, caption and control-pill logic
 * (owner device feedback + reference-video design targets, clean-room in
 * LETSDIVE's own identity). No Android imports: JVM unit-tested; the
 * overlay view only renders these decisions.
 */

data class Pt(val x: Float, val y: Float) {
    fun distanceTo(other: Pt): Float = hypot(x - other.x, y - other.y)
    fun lerp(other: Pt, t: Float): Pt =
        Pt(x + (other.x - x) * t, y + (other.y - y) * t)
}

object Easing {
    /** Smooth travel: slow start, fast middle, gentle settle. */
    fun easeInOutCubic(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        return if (c < 0.5f) 4f * c * c * c
        else 1f - (-2f * c + 2f).pow(3) / 2f
    }

    fun easeOutCubic(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        return 1f - (1f - c).pow(3)
    }
}

object CursorTravel {
    /**
     * Position along a slightly arced path from [from] to [to] at raw
     * progress [t] (easing applied inside). The arc bows perpendicular to
     * travel so movement reads as a hand moving a pointer, not a slide.
     * Reduced motion: the cursor is simply at the target.
     */
    fun positionAt(from: Pt, to: Pt, t: Float, reducedMotion: Boolean): Pt {
        if (reducedMotion) return to
        val e = Easing.easeInOutCubic(t)
        val base = from.lerp(to, e)
        val dx = to.x - from.x
        val dy = to.y - from.y
        val len = hypot(dx, dy)
        if (len < 1f) return base
        val bow = min(len * 0.08f, 48f) * kotlin.math.sin(e * Math.PI).toFloat()
        return Pt(base.x + (-dy / len) * bow, base.y + (dx / len) * bow)
    }

    /** Travel time scaled by distance, bounded so it never drags or snaps. */
    fun travelMillis(from: Pt, to: Pt): Long =
        (220f + from.distanceTo(to) * 0.35f).toLong().coerceIn(220L, 750L)

    /**
     * Press dip: cursor scale dips to 0.88 at the moment of the tap and
     * recovers. [t] is progress through the press phase.
     */
    fun pressScale(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        return 1f - 0.12f * kotlin.math.sin(c * Math.PI).toFloat()
    }
}

/** Freehand drawing geometry: smoothing, resampling, taper, draw-on. */
object Freehand {
    /**
     * Catmull-Rom smoothing through the control points. Endpoints are
     * preserved exactly; output is dense enough to draw as a polyline.
     */
    fun smooth(points: List<Pt>, samplesPerSegment: Int = 12): List<Pt> {
        if (points.size < 3) return points
        val out = ArrayList<Pt>((points.size - 1) * samplesPerSegment + 1)
        for (i in 0 until points.size - 1) {
            val p0 = points[max(0, i - 1)]
            val p1 = points[i]
            val p2 = points[i + 1]
            val p3 = points[min(points.size - 1, i + 2)]
            for (s in 0 until samplesPerSegment) {
                out += catmullRom(p0, p1, p2, p3, s.toFloat() / samplesPerSegment)
            }
        }
        out += points.last()
        return out
    }

    private fun catmullRom(p0: Pt, p1: Pt, p2: Pt, p3: Pt, t: Float): Pt {
        val t2 = t * t
        val t3 = t2 * t
        fun axis(a: Float, b: Float, c: Float, d: Float): Float =
            0.5f * ((2f * b) + (-a + c) * t +
                (2f * a - 5f * b + 4f * c - d) * t2 +
                (-a + 3f * b - 3f * c + d) * t3)
        return Pt(axis(p0.x, p1.x, p2.x, p3.x), axis(p0.y, p1.y, p2.y, p3.y))
    }

    fun pathLength(points: List<Pt>): Float {
        var total = 0f
        for (i in 1 until points.size) total += points[i].distanceTo(points[i - 1])
        return total
    }

    /** Evenly spaced points along the path (arc-length resampling). */
    fun resample(points: List<Pt>, spacing: Float): List<Pt> {
        if (points.size < 2 || spacing <= 0f) return points
        val out = mutableListOf(points.first())
        var carry = 0f
        for (i in 1 until points.size) {
            var segmentStart = points[i - 1]
            var remaining = segmentStart.distanceTo(points[i])
            while (carry + remaining >= spacing) {
                val need = spacing - carry
                val t = if (remaining == 0f) 0f else need / remaining
                val next = segmentStart.lerp(points[i], t)
                out += next
                segmentStart = next
                remaining = segmentStart.distanceTo(points[i])
                carry = 0f
            }
            carry += remaining
        }
        if (out.last() != points.last()) out += points.last()
        return out
    }

    /** Points visible at draw-on progress [t] (by arc length, eased). */
    fun visibleUpTo(points: List<Pt>, t: Float): List<Pt> {
        if (points.size < 2) return points
        val target = pathLength(points) * Easing.easeInOutCubic(t)
        val out = mutableListOf(points.first())
        var acc = 0f
        for (i in 1 until points.size) {
            val seg = points[i].distanceTo(points[i - 1])
            if (acc + seg >= target) {
                val frac = if (seg == 0f) 0f else (target - acc) / seg
                out += points[i - 1].lerp(points[i], frac)
                return out
            }
            acc += seg
            out += points[i]
        }
        return out
    }

    /** Pen width tapering at both ends, like a real stroke. */
    fun taperWidth(progress: Float, baseWidth: Float): Float {
        val c = progress.coerceIn(0f, 1f)
        val edge = min(c, 1f - c)
        val factor = (edge / 0.12f).coerceIn(0.25f, 1f)
        return baseWidth * factor
    }

    /** Natural draw duration from path length, bounded. */
    fun drawMillis(points: List<Pt>): Long =
        (pathLength(points) * 1.1f).toLong().coerceIn(450L, 2_400L)
}

/** Caption/narration bubble state (visual narration, never speech). */
data class CaptionState(
    val text: String? = null,
    val enabled: Boolean = true,
) {
    val visible: Boolean get() = enabled && !text.isNullOrBlank()
    fun show(text: String): CaptionState = copy(text = text)
    fun clear(): CaptionState = copy(text = null)
    fun toggled(): CaptionState = copy(enabled = !enabled)
}

/** Bottom control-pill state while the agent surface is active. */
data class PillState(
    val visible: Boolean = false,
    /** Mic is opt-in only; silent mode is the default and fully functional. */
    val micOptedIn: Boolean = false,
    val paused: Boolean = false,
) {
    fun show(): PillState = copy(visible = true)
    fun hide(): PillState = copy(visible = false)
    fun toggleMic(): PillState = copy(micOptedIn = !micOptedIn)
    fun togglePause(): PillState = copy(paused = !paused)
}

/** One step of the truthful local demo sequence (labelled DEMO on screen). */
data class DemoStep(
    val caption: String,
    val primitive: CursorPrimitive,
    /** Target as fractions of screen width/height. */
    val targetXFraction: Float,
    val targetYFraction: Float,
)

object DemoSequence {
    val STEPS: List<DemoStep> = listOf(
        DemoStep("Demo — cursor travelling to a target", CursorPrimitive.TARGET_HIGHLIGHT, 0.30f, 0.30f),
        DemoStep("Demo — tapping the highlighted target", CursorPrimitive.TAP_PULSE, 0.30f, 0.30f),
        DemoStep("Demo — long-press", CursorPrimitive.LONG_PRESS_RING, 0.70f, 0.45f),
        DemoStep("Demo — annotating what matters", CursorPrimitive.ANNOTATION, 0.55f, 0.62f),
        DemoStep("Demo — freehand drawing", CursorPrimitive.FREEHAND_DRAW, 0.50f, 0.78f),
        DemoStep("Demo complete — nothing was touched in other apps", CursorPrimitive.TAP_PULSE, 0.50f, 0.50f),
    )
}
