package app.letsdive.ui.designsystem

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/**
 * The LETSDIVE mark, drawn from the same geometry as the vector launcher
 * icon (docs/brand/): a route that travels, bends and dives to a target
 * ring. One continuous path + start dot + target ring; legible at 24 dp
 * because the stroke is ~10% of the mark size and there is no fine detail.
 */
@Composable
fun BrandMark(
    modifier: Modifier = Modifier,
    routeColor: Color,
    targetColor: Color = routeColor,
    contentDescription: String? = "LETSDIVE logo",
) {
    val semanticsModifier = if (contentDescription != null) {
        Modifier.semantics { this.contentDescription = contentDescription }
    } else {
        Modifier
    }
    Canvas(modifier = modifier.then(semanticsModifier)) {
        val w = size.width
        val h = size.height
        val stroke = w * 0.105f
        // Route: start top-left, travel right, curve down (the dive).
        val path = Path().apply {
            moveTo(w * 0.22f, h * 0.24f)
            lineTo(w * 0.52f, h * 0.24f)
            cubicTo(
                w * 0.72f, h * 0.24f,
                w * 0.72f, h * 0.44f,
                w * 0.72f, h * 0.60f,
            )
        }
        drawPath(path, routeColor, style = Stroke(width = stroke, cap = StrokeCap.Round))
        // Start dot (intent).
        drawCircle(routeColor, radius = stroke * 0.62f, center = Offset(w * 0.22f, h * 0.24f))
        // Target ring (completion), centred where the dive lands.
        drawCircle(
            targetColor,
            radius = w * 0.115f,
            center = Offset(w * 0.72f, h * 0.76f),
            style = Stroke(width = stroke * 0.92f),
        )
    }
}
