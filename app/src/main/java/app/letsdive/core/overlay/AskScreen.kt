package app.letsdive.core.overlay

import app.letsdive.core.automation.NodeBounds
import app.letsdive.core.automation.ScreenSnapshot

/**
 * v2 ask-about-screen region model (clean-room mechanism).
 *
 * The owner marks a region of the screen and asks about it. The
 * mark is a read-only reference — never authorisation to tap what
 * is underneath. Nothing leaves the phone until the owner presses
 * send; password-like fields inside the region are suggested for
 * mosaic redaction by default.
 *
 * Coordinates are normalised 0..1 so the model survives rotation
 * and different capture sizes; conversion to pixels is exact and
 * clamped.
 */
data class NormRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val isUsable: Boolean get() = right > left && bottom > top

    fun clamped(): NormRect {
        val l = left.coerceIn(0f, 1f)
        val t = top.coerceIn(0f, 1f)
        val r = right.coerceIn(0f, 1f)
        val b = bottom.coerceIn(0f, 1f)
        return NormRect(minOf(l, r), minOf(t, b), maxOf(l, r), maxOf(t, b))
    }

    fun toPixels(screenWidth: Int, screenHeight: Int): NodeBounds {
        val c = clamped()
        return NodeBounds(
            (c.left * screenWidth).toInt().coerceIn(0, screenWidth),
            (c.top * screenHeight).toInt().coerceIn(0, screenHeight),
            (c.right * screenWidth).toInt().coerceIn(0, screenWidth),
            (c.bottom * screenHeight).toInt().coerceIn(0, screenHeight),
        )
    }

    companion object {
        fun fromPixels(
            bounds: NodeBounds,
            screenWidth: Int,
            screenHeight: Int,
        ): NormRect {
            if (screenWidth <= 0 || screenHeight <= 0) {
                return NormRect(0f, 0f, 0f, 0f)
            }
            return NormRect(
                bounds.left.toFloat() / screenWidth,
                bounds.top.toFloat() / screenHeight,
                bounds.right.toFloat() / screenWidth,
                bounds.bottom.toFloat() / screenHeight,
            ).clamped()
        }

        /** Drag from (x1,y1) to (x2,y2) in pixels, any direction. */
        fun fromDrag(
            x1: Int, y1: Int, x2: Int, y2: Int,
            screenWidth: Int, screenHeight: Int,
        ): NormRect = fromPixels(
            NodeBounds(
                minOf(x1, x2), minOf(y1, y2),
                maxOf(x1, x2), maxOf(y1, y2),
            ),
            screenWidth, screenHeight,
        )
    }
}

enum class AnnotationKind { BOX, CIRCLE, ARROW, TEXT, MOSAIC }

data class ScreenAnnotation(
    val kind: AnnotationKind,
    val rect: NormRect,
    val text: String = "",
    /** True when LETSDIVE suggested it (redaction), owner can remove. */
    val suggested: Boolean = false,
)

enum class AskScreenState { MARKING, READY_TO_SEND, SENT, CANCELLED }

/**
 * One ask-about-screen draft. Send is an explicit owner action;
 * cancelling discards the region and annotations entirely.
 */
class AskScreenDraft(
    val region: NormRect,
    val question: String = "",
) {
    var state: AskScreenState = AskScreenState.MARKING
        private set
    private val annotations = mutableListOf<ScreenAnnotation>()

    fun annotations(): List<ScreenAnnotation> = annotations.toList()

    fun addAnnotation(annotation: ScreenAnnotation): Boolean {
        if (state != AskScreenState.MARKING) return false
        if (!annotation.rect.clamped().isUsable) return false
        annotations += annotation.copy(rect = annotation.rect.clamped())
        return true
    }

    fun removeAnnotation(index: Int): Boolean {
        if (state != AskScreenState.MARKING) return false
        if (index !in annotations.indices) return false
        annotations.removeAt(index)
        return true
    }

    /** Ready only with a usable region and a question. */
    fun markReady(question: String): Boolean {
        if (state != AskScreenState.MARKING) return false
        if (!region.clamped().isUsable || question.isBlank()) return false
        state = AskScreenState.READY_TO_SEND
        return true
    }

    /** The only transition that may hand data to a provider. */
    fun send(): Boolean {
        if (state != AskScreenState.READY_TO_SEND) return false
        state = AskScreenState.SENT
        return true
    }

    fun cancel() {
        if (state != AskScreenState.SENT) {
            state = AskScreenState.CANCELLED
            annotations.clear()
        }
    }

    companion object {
        /**
         * Mosaic suggestions for password/sensitive fields that
         * intersect the region. Suggestion only — the owner sees
         * and can remove each one before sending.
         */
        fun redactionSuggestions(
            snapshot: ScreenSnapshot,
            region: NormRect,
        ): List<ScreenAnnotation> {
            val regionPx = region.toPixels(
                snapshot.screenWidth, snapshot.screenHeight,
            )
            return snapshot.nodes
                .filter { node ->
                    node.visible && node.bounds.overlaps(regionPx) &&
                        (node.password || looksSensitive(node.label))
                }
                .map { node ->
                    ScreenAnnotation(
                        kind = AnnotationKind.MOSAIC,
                        rect = NormRect.fromPixels(
                            node.bounds,
                            snapshot.screenWidth, snapshot.screenHeight,
                        ),
                        suggested = true,
                    )
                }
        }

        private fun looksSensitive(label: String): Boolean {
            val l = label.lowercase()
            return listOf(
                "password", "otp", "pin", "cvv", "card number",
                "पासवर्ड", "ओटीपी",
            ).any { l.contains(it) }
        }
    }
}
