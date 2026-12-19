package app.letsdive.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import app.letsdive.core.overlay.CursorPrimitive
import app.letsdive.core.overlay.CursorVisibility
import kotlin.math.min

/**
 * Separate, non-touchable cursor/annotation layer (spec §2.9F).
 *
 * Phase 2 truthfulness: no automation engine exists yet, so these
 * primitives are driven only by the explicitly labelled in-app demo.
 * The view draws a small "DEMO" tag with every primitive so it can never
 * be mistaken for a real tap/action. It is GONE whenever idle.
 */
class CursorOverlayView(context: Context) : View(context) {

    private var primitive: CursorPrimitive? = null
    private var startedAt: Long = 0L
    private var reducedMotion: Boolean = false

    private val density = resources.displayMetrics.density
    private val reusablePath = Path()
    private val reusableRect = RectF()
    private val teal = Color.rgb(0x0E, 0x7C, 0x86)
    private val ink = Color.rgb(0x10, 0x22, 0x2B)

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = teal
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = teal
    }
    private val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ink
        textSize = 11f * density
        isFakeBoldText = true
    }

    init {
        visibility = GONE
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun play(next: CursorPrimitive, reducedMotion: Boolean) {
        primitive = next
        this.reducedMotion = reducedMotion
        startedAt = SystemClock.uptimeMillis()
        visibility = VISIBLE
        postInvalidateOnAnimation()
    }

    fun stop() {
        primitive = null
        visibility = GONE
    }

    override fun onDraw(canvas: Canvas) {
        val current = primitive ?: return
        val now = SystemClock.uptimeMillis()
        val progress = CursorVisibility.progress(current, startedAt, now, reducedMotion)
        if (progress >= 1f) {
            post { stop() }
            return
        }
        // Fade out over the last 30% so nothing lingers on screen.
        val alpha = if (progress > 0.7f) ((1f - progress) / 0.3f) else 1f
        val a = (alpha * 255).toInt().coerceIn(0, 255)
        strokePaint.alpha = a
        fillPaint.alpha = a
        tagPaint.alpha = a

        val cx = width * 0.5f
        val cy = height * 0.42f
        val unit = min(width, height).toFloat()
        // Reduced motion: static cue at fixed size, no travel/growth.
        val t = if (reducedMotion) 0.5f else progress

        when (current) {
            CursorPrimitive.TAP_PULSE -> {
                strokePaint.strokeWidth = 3f * density
                canvas.drawCircle(cx, cy, unit * (0.02f + 0.05f * t), strokePaint)
                canvas.drawCircle(cx, cy, 5f * density, fillPaint)
            }
            CursorPrimitive.SWIPE_TRAIL -> {
                val startX = width * 0.25f
                val endX = width * 0.75f
                val headX = startX + (endX - startX) * t
                val tailX = startX + (endX - startX) * (t - 0.35f).coerceAtLeast(0f)
                strokePaint.strokeWidth = 4f * density
                reusablePath.reset()
                reusablePath.moveTo(tailX, cy + unit * 0.06f)
                reusablePath.quadTo((tailX + headX) / 2f, cy - unit * 0.05f, headX, cy)
                canvas.drawPath(reusablePath, strokePaint)
                canvas.drawCircle(headX, cy, 6f * density, fillPaint)
            }
            CursorPrimitive.LONG_PRESS_RING -> {
                strokePaint.strokeWidth = 3.5f * density
                val r = unit * 0.055f
                reusableRect.set(cx - r, cy - r, cx + r, cy + r)
                canvas.drawArc(reusableRect, -90f, 360f * t, false, strokePaint)
                canvas.drawCircle(cx, cy, 5f * density, fillPaint)
            }
            CursorPrimitive.TARGET_HIGHLIGHT -> {
                strokePaint.strokeWidth = 2.5f * density
                val w = unit * 0.42f
                val h = 52f * density
                reusableRect.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
                canvas.drawRoundRect(reusableRect, 12f * density, 12f * density, strokePaint)
            }
            CursorPrimitive.ANNOTATION -> {
                strokePaint.strokeWidth = 3f * density
                canvas.drawCircle(cx, cy, unit * 0.09f, strokePaint)
                // Underline + arrow to the circled region.
                val y = cy + unit * 0.13f
                canvas.drawLine(cx - unit * 0.12f, y, cx + unit * 0.12f, y, strokePaint)
                canvas.drawLine(cx + unit * 0.12f, y, cx + unit * 0.05f, cy + unit * 0.07f, strokePaint)
            }
        }
        canvas.drawText("DEMO", cx + 14f * density, cy - 14f * density, tagPaint)
        postInvalidateOnAnimation()
    }
}
