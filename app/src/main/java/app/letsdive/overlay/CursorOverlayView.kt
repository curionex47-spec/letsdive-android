package app.letsdive.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import app.letsdive.core.overlay.CaptionState
import app.letsdive.core.overlay.CursorPrimitive
import app.letsdive.core.overlay.CursorTravel
import app.letsdive.core.overlay.DemoSequence
import app.letsdive.core.overlay.DemoStep
import app.letsdive.core.overlay.Easing
import app.letsdive.core.overlay.Freehand
import app.letsdive.core.overlay.Pt
import app.letsdive.core.ui.BubbleSide
import app.letsdive.core.ui.placeBubble
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Non-touchable cursor / annotation / caption layer (spec §2.9F; owner
 * device feedback + reference-video targets, LETSDIVE identity).
 *
 * A white pointer (dark outline, soft shadow) travels with easing to each
 * target, hovers, press-dips on tap, and sits over the ripple centre.
 * Annotations draw on with glow, arrow head and label chip. Freehand
 * paths are smoothed, tapered, drawn at natural speed, cursor on the pen
 * tip. A caption bubble narrates the current step visually (never speech;
 * toggleable). Demo primitives carry a DEMO tag and touch nothing.
 * GONE when idle; invalidates only while animating.
 */
class CursorOverlayView(context: Context) : View(context) {

    private var primitive: CursorPrimitive? = null
    private var startedAt: Long = 0L
    private var reducedMotion: Boolean = false
    private var target: Pt? = null
    private var label: String? = null
    private var freehandPoints: List<Pt> = emptyList()
    private var cursorFrom: Pt? = null
    private var lastCursor: Pt? = null
    private var caption = CaptionState()
    private var bubbleAnchor: Pt? = null
    /** Smoothed bubble anchor: the bubble springs after the cursor
     *  instead of snapping to it every frame. */
    private var bubbleShown: Pt? = null
    private var captionShownAt: Long = 0L
    private var lastCaptionText: String? = null
    private var demoMode: Boolean = true
    /** No-Cursor mode: ripple/ink at target, no travelling cursor. */
    private var seamless: Boolean = false
    private var demoSteps: List<DemoStep>? = null
    private var demoIndex: Int = 0
    var onDemoFinished: (() -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val path = Path()
    private val measure = PathMeasure()
    private val segmentPath = Path()
    private val rect = RectF()
    private val teal = Color.rgb(0x14, 0xB8, 0xA6)
    private val tealBright = Color.rgb(0x3E, 0xE6, 0xC4)
    private val ink = Color.rgb(0x07, 0x09, 0x0D)

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = tealBright
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = tealBright
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = tealBright
    }
    private val cursorFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
        setShadowLayer(6f * density, 1.5f * density, 3f * density, Color.argb(110, 0, 0, 0))
    }
    private val cursorOutline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        color = ink
        strokeWidth = 1.8f * density
    }
    private val chipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(242, 0x17, 0x1B, 0x1F) // surface/3 bubble
    }
    private val chipText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
        textSize = 13f * resources.displayMetrics.scaledDensity
    }
    private val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ink
        textSize = 11f * resources.displayMetrics.scaledDensity
        isFakeBoldText = true
    }

    init {
        visibility = GONE
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    fun play(
        next: CursorPrimitive,
        reducedMotion: Boolean,
        targetPx: Pt? = null,
        label: String? = null,
        demo: Boolean = true,
        seamless: Boolean = false,
    ) {
        demoSteps = null
        this.seamless = seamless
        startPrimitive(next, reducedMotion, targetPx, label, demo)
    }

    /** Bubble without a cursor (No-Cursor mode between actions). */
    fun setSeamlessCaptionMode(value: Boolean) {
        seamless = value
        invalidate()
    }

    /** Freehand API: draw an arbitrary smooth path; cursor follows pen tip. */
    fun drawPath(
        pointsPx: List<Pt>,
        reducedMotion: Boolean,
        label: String? = null,
        demo: Boolean = true,
    ) {
        demoSteps = null
        freehandPoints = Freehand.smooth(pointsPx)
        startPrimitive(
            CursorPrimitive.FREEHAND_DRAW, reducedMotion,
            freehandPoints.getOrNull(freehandPoints.size / 2), label, demo,
            keepFreehand = true,
        )
    }

    fun playDemoSequence(reducedMotion: Boolean) {
        demoSteps = DemoSequence.STEPS
        demoIndex = 0
        this.reducedMotion = reducedMotion
        startDemoStep()
    }

    fun setCaption(text: String?) {
        caption = if (text == null) caption.clear() else caption.show(text)
        if (text != null && text != lastCaptionText) {
            captionShownAt = SystemClock.uptimeMillis()
            lastCaptionText = text
        }
        if (text == null) lastCaptionText = null
        updateVisibility()
        // Keep frames coming while the bubble springs into place.
        if (caption.visible) postInvalidateOnAnimation() else invalidate()
    }

    fun toggleCaption() {
        caption = caption.toggled()
        updateVisibility()
        invalidate()
    }

    val captionEnabled: Boolean get() = caption.enabled

    fun stop() {
        primitive = null
        demoSteps = null
        caption = caption.clear()
        visibility = GONE
    }

    private fun startDemoStep() {
        val steps = demoSteps ?: return
        if (demoIndex >= steps.size) {
            demoSteps = null
            primitive = null
            caption = caption.clear()
            visibility = GONE
            onDemoFinished?.invoke()
            return
        }
        val step = steps[demoIndex]
        val targetPx = if (width > 0 && height > 0) {
            Pt(width * step.targetXFraction, height * step.targetYFraction)
        } else {
            null
        }
        caption = caption.show(step.caption)
        if (step.primitive == CursorPrimitive.FREEHAND_DRAW && width > 0 && targetPx != null) {
            val u = min(width, height) * 0.16f
            freehandPoints = Freehand.smooth(
                listOf(
                    Pt(targetPx.x - u, targetPx.y),
                    Pt(targetPx.x - u * 0.35f, targetPx.y + u * 0.65f),
                    Pt(targetPx.x + u * 0.15f, targetPx.y + u * 0.1f),
                    Pt(targetPx.x + u, targetPx.y - u * 0.8f),
                ),
            )
            startPrimitive(step.primitive, reducedMotion, targetPx, "route",
                demo = true, keepFreehand = true)
        } else {
            startPrimitive(
                step.primitive, reducedMotion, targetPx,
                if (step.primitive == CursorPrimitive.ANNOTATION) "this one" else null,
                demo = true,
            )
        }
    }

    private fun startPrimitive(
        next: CursorPrimitive,
        reducedMotion: Boolean,
        targetPx: Pt?,
        label: String?,
        demo: Boolean,
        keepFreehand: Boolean = false,
    ) {
        primitive = next
        this.reducedMotion = reducedMotion
        target = targetPx
        this.label = label
        demoMode = demo
        if (!keepFreehand && next == CursorPrimitive.FREEHAND_DRAW && width > 0) {
            val u = min(width, height) * 0.18f
            freehandPoints = Freehand.smooth(starPoints(width * 0.5f, height * 0.45f, u))
        }
        cursorFrom = lastCursor
        startedAt = SystemClock.uptimeMillis()
        visibility = VISIBLE
        postInvalidateOnAnimation()
    }

    private fun starPoints(cx: Float, cy: Float, r: Float): List<Pt> =
        (0..5).map { i ->
            val angle = -Math.PI / 2 + i * 4 * Math.PI / 5
            Pt(cx + (r * cos(angle)).toFloat(), cy + (r * sin(angle)).toFloat())
        }

    private fun updateVisibility() {
        visibility = if (primitive != null || caption.visible) VISIBLE else GONE
    }

    override fun onDraw(canvas: Canvas) {
        val current = primitive
        if (current == null) {
            // Talking bubble rides the cursor even between actions
            // (conversational replies: "hey" -> cursor + "Hi there!").
            val anchor = bubbleAnchor ?: Pt(width * 0.72f, height * 0.30f)
            if (caption.visible && !seamless) {
                drawCursor(canvas, anchor, 1f, 255)
            }
            drawCaption(canvas, 1f)
            // Continue frames until the bubble spring settles.
            val shown = bubbleShown
            val entering = SystemClock.uptimeMillis() - captionShownAt < 320
            if (caption.visible && (entering || shown == null ||
                    kotlin.math.abs(shown.x - anchor.x) > 1.5f ||
                    kotlin.math.abs(shown.y - anchor.y) > 1.5f)
            ) {
                postInvalidateOnAnimation()
            }
            return
        }
        val duration = current.durationMillis(reducedMotion)
        val progress = ((SystemClock.uptimeMillis() - startedAt).toFloat() / duration)
            .coerceIn(0f, 1f)
        if (progress >= 1f) {
            if (demoSteps != null) {
                demoIndex++
                startDemoStep()
            } else {
                post { stop() }
            }
            return
        }
        val fade = if (progress > 0.85f) (1f - progress) / 0.15f else 1f
        val alpha = (fade * 255).toInt().coerceIn(0, 255)
        val cx = target?.x ?: width * 0.5f
        val cy = target?.y ?: height * 0.42f
        val unit = min(width, height).toFloat()
        // Seamless: no travel phase; the ripple/ink starts at once.
        val travelT = if (reducedMotion || seamless) 1f
            else (progress / 0.35f).coerceIn(0f, 1f)
        val actionT = when {
            reducedMotion -> 0.6f
            seamless -> progress.coerceIn(0f, 1f)
            else -> ((progress - 0.35f) / 0.65f).coerceIn(0f, 1f)
        }
        val from = cursorFrom ?: Pt(cx - unit * 0.28f, cy + unit * 0.22f)
        var cursorPos = CursorTravel.positionAt(from, Pt(cx, cy), travelT, reducedMotion)
        var pressScale = 1f

        when (current) {
            CursorPrimitive.TAP_PULSE -> if (actionT > 0f) {
                pressScale = CursorTravel.pressScale((actionT / 0.45f).coerceIn(0f, 1f))
                // Tiny single ripple (Phase 11): quiet confirmation only.
                val rt = (actionT / 0.7f).coerceIn(0f, 1f)
                if (rt > 0f) {
                    // Two soft rings, the second trailing — a quiet
                    // confirmation, never a flash.
                    for (ring in 0..1) {
                        val ringT = ((rt - ring * 0.22f) / 0.78f)
                            .coerceIn(0f, 1f)
                        if (ringT <= 0f) continue
                        strokePaint.alpha =
                            (alpha * (1f - ringT) * (1f - ring * 0.45f)).toInt()
                        strokePaint.strokeWidth = 2.5f * density
                        canvas.drawCircle(
                            cx, cy,
                            unit * (0.010f + 0.034f * Easing.easeOutCubic(ringT)),
                            strokePaint,
                        )
                    }
                }
                fillPaint.alpha = alpha
                fillPaint.color = tealBright
                canvas.drawCircle(cx, cy, 4f * density, fillPaint)
            }
            CursorPrimitive.SWIPE_TRAIL -> {
                val startX = cx - unit * 0.22f
                val endX = cx + unit * 0.22f
                val headX = startX + (endX - startX) * Easing.easeInOutCubic(actionT)
                val tailX = startX + (endX - startX) *
                    Easing.easeInOutCubic((actionT - 0.3f).coerceAtLeast(0f))
                strokePaint.alpha = alpha
                strokePaint.strokeWidth = 4f * density
                path.reset()
                path.moveTo(tailX, cy + unit * 0.05f)
                path.quadTo((tailX + headX) / 2f, cy - unit * 0.04f, headX, cy)
                canvas.drawPath(path, strokePaint)
                cursorPos = Pt(headX, cy)
            }
            CursorPrimitive.LONG_PRESS_RING -> if (actionT > 0f) {
                pressScale = 1f - 0.08f * Easing.easeOutCubic(actionT)
                val r = unit * 0.055f
                rect.set(cx - r, cy - r, cx + r, cy + r)
                glowPaint.alpha = (alpha * 0.35f).toInt()
                glowPaint.strokeWidth = 9f * density
                canvas.drawArc(rect, -90f, 360f * actionT, false, glowPaint)
                strokePaint.alpha = alpha
                strokePaint.strokeWidth = 3.5f * density
                canvas.drawArc(rect, -90f, 360f * actionT, false, strokePaint)
            }
            CursorPrimitive.TARGET_HIGHLIGHT -> {
                val w = min(unit * 0.52f, width - 16f * density)
                val h = 64f * density
                val left = (cx - w / 2).coerceIn(
                    8f * density, (width - w - 8f * density).coerceAtLeast(8f * density),
                )
                val top = (cy - h / 2).coerceIn(
                    8f * density, (height - h - 8f * density).coerceAtLeast(8f * density),
                )
                rect.set(left, top, left + w, top + h)
                path.reset()
                path.addRoundRect(rect, 14f * density, 14f * density, Path.Direction.CW)
                drawPathFraction(
                    canvas, path,
                    Easing.easeInOutCubic((actionT / 0.7f).coerceIn(0f, 1f)), alpha,
                )
            }
            CursorPrimitive.ANNOTATION -> drawAnnotation(canvas, cx, cy, unit, actionT, alpha)
            CursorPrimitive.FREEHAND_DRAW -> {
                val visible = Freehand.visibleUpTo(freehandPoints, actionT)
                drawFreehand(canvas, visible, alpha)
                visible.lastOrNull()?.let { cursorPos = it }
            }
        }

        if (!seamless) drawCursor(canvas, cursorPos, pressScale, alpha)
        lastCursor = cursorPos
        bubbleAnchor = if (seamless) Pt(cx, cy) else cursorPos
        if (demoMode) drawDemoTag(canvas, cursorPos, alpha)
        drawCaption(canvas, fade)
        postInvalidateOnAnimation()
    }

    private fun drawDemoTag(canvas: Canvas, cursorPos: Pt, alpha: Int) {
        val tag = "DEMO"
        val tw = tagPaint.measureText(tag)
        val tagW = tw + 12f * density
        val tagH = 22f * density
        val left = (cursorPos.x + 16f * density)
            .coerceIn(4f * density, (width - tagW - 4f * density).coerceAtLeast(4f * density))
        val top = (cursorPos.y - 30f * density)
            .coerceIn(4f * density, (height - tagH - 4f * density).coerceAtLeast(4f * density))
        rect.set(left, top, left + tagW, top + tagH)
        fillPaint.alpha = (alpha * 0.92f).toInt()
        fillPaint.color = Color.WHITE
        canvas.drawRoundRect(rect, 8f * density, 8f * density, fillPaint)
        tagPaint.alpha = alpha
        canvas.drawText(tag, rect.left + 6f * density, rect.bottom - 6f * density, tagPaint)
    }

    private fun drawPathFraction(canvas: Canvas, source: Path, fraction: Float, alpha: Int) {
        if (fraction <= 0f) return
        measure.setPath(source, false)
        segmentPath.reset()
        measure.getSegment(0f, measure.length * fraction, segmentPath, true)
        val segment = segmentPath
        glowPaint.alpha = (alpha * 0.30f).toInt()
        glowPaint.strokeWidth = 10f * density
        canvas.drawPath(segment, glowPaint)
        strokePaint.alpha = alpha
        strokePaint.strokeWidth = 3f * density
        canvas.drawPath(segment, strokePaint)
    }

    private fun drawAnnotation(
        canvas: Canvas, cx: Float, cy: Float, unit: Float, actionT: Float, alpha: Int,
    ) {
        val r = unit * 0.10f
        path.reset()
        path.addCircle(cx, cy, r, Path.Direction.CW)
        drawPathFraction(
            canvas, path,
            Easing.easeInOutCubic((actionT / 0.45f).coerceIn(0f, 1f)), alpha,
        )
        val arrowT = ((actionT - 0.35f) / 0.35f).coerceIn(0f, 1f)
        if (arrowT <= 0f) return
        val startX = cx - unit * 0.26f
        val startY = cy + unit * 0.20f
        val endX = cx - r * 0.72f
        val endY = cy + r * 0.72f
        path.reset()
        path.moveTo(startX, startY)
        path.quadTo(cx - unit * 0.24f, cy + unit * 0.02f, endX, endY)
        drawPathFraction(canvas, path, Easing.easeOutCubic(arrowT), alpha)
        if (arrowT > 0.85f) {
            strokePaint.alpha = alpha
            strokePaint.strokeWidth = 3f * density
            val hs = 11f * density
            canvas.drawLine(endX, endY, endX - hs, endY - hs * 0.15f, strokePaint)
            canvas.drawLine(endX, endY, endX - hs * 0.15f, endY + hs, strokePaint)
        }
        val chipT = ((actionT - 0.55f) / 0.3f).coerceIn(0f, 1f)
        if (chipT > 0f) {
            val settle = Easing.easeOutCubic(chipT)
            var text = label ?: "here"
            val maxChipW = width - 16f * density
            while (text.length > 4 &&
                chipText.measureText(text + "…") + 24f * density > maxChipW
            ) {
                text = text.dropLast(2).trimEnd() + "…"
            }
            val chipW = chipText.measureText(text) + 24f * density
            val chipH = 30f * density
            val left = (startX - chipW / 2)
                .coerceIn(8f * density, (width - chipW - 8f * density).coerceAtLeast(8f * density))
            val top = (startY + 10f * density + (1f - settle) * 8f * density)
                .coerceIn(8f * density, (height - chipH - 8f * density).coerceAtLeast(8f * density))
            rect.set(left, top, left + chipW, top + chipH)
            chipPaint.color = Color.argb(235, 0x16, 0x18, 0x1E)
            chipPaint.alpha = (alpha * settle).toInt()
            canvas.drawRoundRect(rect, chipH / 2, chipH / 2, chipPaint)
            chipText.alpha = (alpha * settle).toInt()
            canvas.drawText(
                text, left + 12f * density,
                top + chipH / 2 + chipText.textSize * 0.36f, chipText,
            )
        }
    }

    private fun drawFreehand(canvas: Canvas, points: List<Pt>, alpha: Int) {
        if (points.size < 2) return
        val total = Freehand.pathLength(freehandPoints).coerceAtLeast(1f)
        glowPaint.alpha = (alpha * 0.25f).toInt()
        glowPaint.strokeWidth = 11f * density
        path.reset()
        path.moveTo(points[0].x, points[0].y)
        for (i in 1 until points.size) path.lineTo(points[i].x, points[i].y)
        canvas.drawPath(path, glowPaint)
        strokePaint.color = teal
        var acc = 0f
        for (i in 1 until points.size) {
            acc += points[i].distanceTo(points[i - 1])
            strokePaint.alpha = alpha
            strokePaint.strokeWidth = Freehand.taperWidth(acc / total, 4.5f * density)
            canvas.drawLine(
                points[i - 1].x, points[i - 1].y, points[i].x, points[i].y, strokePaint,
            )
        }
        strokePaint.color = tealBright
    }

    /** Classic pointer: white fill, dark outline, soft shadow, tip on target. */
    private fun drawCursor(canvas: Canvas, tip: Pt, scale: Float, alpha: Int) {
        val s = 26f * density * scale
        path.reset()
        path.moveTo(tip.x, tip.y)
        path.lineTo(tip.x, tip.y + s)
        path.lineTo(tip.x + s * 0.28f, tip.y + s * 0.74f)
        path.lineTo(tip.x + s * 0.46f, tip.y + s * 1.08f)
        path.lineTo(tip.x + s * 0.62f, tip.y + s * 1.0f)
        path.lineTo(tip.x + s * 0.45f, tip.y + s * 0.68f)
        path.lineTo(tip.x + s * 0.72f, tip.y + s * 0.68f)
        path.close()
        cursorFill.alpha = alpha
        cursorOutline.alpha = alpha
        canvas.drawPath(path, cursorFill)
        canvas.drawPath(path, cursorOutline)
    }

    /**
     * Speech bubble BELOW the cursor (Phase 11; flips above only with no room):
     * moves with the pointer, flips side near edges, tail points at the
     * cursor tip. Wrapped text, frosted dark glass, bright top edge.
     */
    private fun drawCaption(canvas: Canvas, fade: Float) {
        if (!caption.visible || width == 0) return
        val text = caption.text ?: return
        val targetAnchor = bubbleAnchor ?: Pt(width * 0.72f, height * 0.30f)
        // Critically-damped chase: fast when far, gentle when close.
        // Frame-rate independent enough at display refresh; the
        // bubble glides after the cursor with a soft spring feel.
        val shown = bubbleShown
        val anchor = if (shown == null || reducedMotion) {
            targetAnchor
        } else {
            Pt(
                shown.x + (targetAnchor.x - shown.x) * 0.24f,
                shown.y + (targetAnchor.y - shown.y) * 0.24f,
            )
        }
        bubbleShown = anchor
        // Entrance: fade + rise over ~300ms with ease-out.
        val enterT = if (reducedMotion) 1f else
            ((SystemClock.uptimeMillis() - captionShownAt).toFloat() / 300f)
                .coerceIn(0f, 1f)
        val enter = Easing.easeOutCubic(enterT)
        val maxTextW = min(width * 0.62f, 280f * density)
        // Word-wrap to at most 3 lines. Handles newlines and single
        // words wider than the bubble; the ellipsis appears only when
        // text was actually dropped (an exact 3-line fit kept its tail).
        val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val lines = mutableListOf<String>()
        var line = ""
        var truncated = false
        for ((index, rawWord) in words.withIndex()) {
            var word = rawWord
            while (word.length > 4 && chipText.measureText(word) > maxTextW) {
                word = word.dropLast(2)
                truncated = true
            }
            if (word != rawWord) word = word.trimEnd() + "…"
            val candidate = if (line.isEmpty()) word else "$line $word"
            when {
                chipText.measureText(candidate) <= maxTextW -> line = candidate
                lines.size < 2 -> {
                    lines += line; line = word
                }
                else -> {
                    if (line.isNotEmpty()) lines += line
                    truncated = true
                    break
                }
            }
            if (index == words.lastIndex && line.isNotEmpty()) {
                lines += line; line = ""
            }
        }
        if (truncated && lines.isNotEmpty()) {
            var last = lines.last().removeSuffix("…")
            while (last.length > 4 &&
                chipText.measureText("$last…") > maxTextW
            ) {
                last = last.dropLast(2)
            }
            lines[lines.lastIndex] = last.trimEnd() + "…"
        }
        val textW = lines.maxOfOrNull { chipText.measureText(it) } ?: 0f
        val padX = 14f * density
        val padY = 10f * density
        val lineH = chipText.textSize * 1.35f
        val bubbleW = textW + padX * 2
        val bubbleH = lineH * lines.size + padY * 2
        val placed = placeBubble(
            cursorX = anchor.x, cursorY = anchor.y,
            bubbleWidth = bubbleW, bubbleHeight = bubbleH,
            screenWidth = width.toFloat(), screenHeight = height.toFloat(),
            gap = 22f * density, margin = 10f * density,
        )
        val rise = (1f - enter) * 10f * density
        rect.set(
            placed.x, placed.y + rise,
            placed.x + bubbleW, placed.y + rise + bubbleH,
        )
        val radius = 18f * density
        // Tail: small triangle from bubble corner toward cursor tip.
        val tailBaseX = when (placed.side) {
            BubbleSide.ABOVE_RIGHT, BubbleSide.BELOW_RIGHT -> placed.x + 14f * density
            BubbleSide.ABOVE_LEFT, BubbleSide.BELOW_LEFT -> placed.x + bubbleW - 14f * density
        }
        val tailBaseY = when (placed.side) {
            BubbleSide.ABOVE_RIGHT, BubbleSide.ABOVE_LEFT ->
                placed.y + rise + bubbleH
            BubbleSide.BELOW_RIGHT, BubbleSide.BELOW_LEFT -> placed.y + rise
        }
        path.reset()
        path.moveTo(tailBaseX - 7f * density, tailBaseY)
        path.lineTo(anchor.x, anchor.y)
        path.lineTo(tailBaseX + 7f * density, tailBaseY)
        path.close()
        // Frosted dark glass: translucent fill, soft shadow, bright
        // top edge where light catches, quiet hairline elsewhere.
        chipPaint.color = Color.argb(228, 0x14, 0x1A, 0x20)
        chipPaint.alpha = (228 * fade * enter).toInt()
        chipPaint.setShadowLayer(
            14f * density, 0f, 6f * density, Color.argb(120, 0, 0, 0),
        )
        canvas.drawPath(path, chipPaint)
        canvas.drawRoundRect(rect, radius, radius, chipPaint)
        chipPaint.clearShadowLayer()
        strokePaint.color = Color.argb(70, 255, 255, 255)
        strokePaint.alpha = (190 * fade * enter).toInt()
        strokePaint.strokeWidth = 1.2f * density
        canvas.drawRoundRect(rect, radius, radius, strokePaint)
        // Top sheen line.
        strokePaint.color = Color.argb(90, 255, 255, 255)
        strokePaint.alpha = (150 * fade * enter).toInt()
        canvas.drawLine(
            rect.left + radius, rect.top + 1f * density,
            rect.right - radius, rect.top + 1f * density, strokePaint,
        )
        strokePaint.color = tealBright
        chipText.alpha = (255 * fade * enter).toInt()
        lines.forEachIndexed { i, l ->
            canvas.drawText(
                l, placed.x + padX,
                placed.y + rise + padY + chipText.textSize + i * lineH -
                    2f * density,
                chipText,
            )
        }
    }
}
