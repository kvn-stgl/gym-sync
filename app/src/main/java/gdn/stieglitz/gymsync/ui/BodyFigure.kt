package gdn.stieglitz.gymsync.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import gdn.stieglitz.gymsync.data.BodyPart

/** Width to height of the figure. */
const val FIGURE_RATIO = FIGURE_WIDTH / FIGURE_HEIGHT

/** Between two regions */
private val GAP = 2.dp
private val HAIRLINE = 1.dp
private val SELECTED_LINE = 3.dp

/** Of the edge around a region: soft, so the figure does not turn into a line drawing */
private const val EDGE_ALPHA = 0.7f

/** How far next to a region a tap still counts */
private val TAP_REACH = 24.dp

/**
 * A neutral body from the front with five regions.
 *
 * Seen from the front, so the left arm of the person is on the right of the picture.
 *
 * @param colors fill per region; one that is missing was not measured, only gets a dashed outline and
 *   cannot be selected
 */
@Composable
fun BodyFigure(
    colors: Map<BodyPart, Color>,
    selected: BodyPart?,
    description: String,
    modifier: Modifier = Modifier,
    onSelect: (BodyPart) -> Unit,
) {
    val scheme by rememberUpdatedState(MaterialTheme.colorScheme)
    // Read only when drawing or tapped, so a new selection does not calculate the shapes again
    val fills by rememberUpdatedState(colors)
    val marked by rememberUpdatedState(selected)
    val select by rememberUpdatedState(onSelect)
    val reveal = rememberReveal(Unit)
    val frame = remember { Animatable(0f) }
    LaunchedEffect(selected) { frame.snapTo(0f); frame.animateTo(1f, tween(Motion.SHORT)) }
    Spacer(
        modifier.aspectRatio(FIGURE_RATIO).revealWhenSeen(reveal).semantics { contentDescription = description }
            .pointerInput(Unit) {
                detectTapGestures { p ->
                    val scale = size.width / FIGURE_WIDTH
                    val at = Offset((p.x - size.width / 2f) / scale, p.y / scale - FIGURE_TOP)
                    // A tap on a region without a value must not end up in its neighbour
                    partAt(at, TAP_REACH.toPx() / scale)?.takeIf { it in fills }?.let { select(it) }
                }
            }
            .drawWithCache {
                val scale = size.width / FIGURE_WIDTH
                val gap = GAP.toPx()
                val hairline = HAIRLINE.toPx()
                fun Outline.inset(by: Float) = toPath(scale, size.width / 2).inset(by)
                val neutral = neutralOutlines.map { it.inset(gap / 2) }
                // The line lies on the edge, half of it outside
                val parts = partOutlines.mapValues { it.value.inset((gap + hairline) / 2) }
                // In the gap and around the outside, so a thin arm keeps its colour
                val frames = partOutlines.mapValues { it.value.toPath(scale, size.width / 2) }
                val line = Stroke(hairline, join = StrokeJoin.Round)
                val dashes = Stroke(hairline, cap = StrokeCap.Round, join = StrokeJoin.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())))
                val thick = Stroke(SELECTED_LINE.toPx(), join = StrokeJoin.Round)
                onDrawBehind {
                    neutral.forEach { drawPath(it, scheme.surfaceContainerHighest) }
                    parts.forEach { (part, path) ->
                        val fill = fills[part]
                        if (fill == null) {
                            drawPath(path, scheme.outline, style = dashes)
                        } else {
                            drawPath(path, lerp(scheme.surfaceContainerHighest, fill, reveal.value))
                            // Gives a faint fill an edge, and is not visible around a strong one
                            if (part != marked) drawPath(path, fill.copy(alpha = maxOf(EDGE_ALPHA, fill.alpha)), style = line)
                        }
                    }
                    marked?.let { drawPath(frames.getValue(it), scheme.onSurface, alpha = frame.value, style = thick) }
                }
            },
    )
}

/** This shape, smaller by [by] pixels on every side. */
private fun Path.inset(by: Float): Path {
    val edge = Path()
    android.graphics.Paint().apply {
        style = android.graphics.Paint.Style.STROKE
        strokeJoin = android.graphics.Paint.Join.ROUND
        strokeWidth = by * 2
    }.getFillPath(asAndroidPath(), edge.asAndroidPath())
    val smaller = Path()
    // Without a result the shape stays as it is: only the gap would be missing
    return if (smaller.op(this, edge, PathOperation.Difference)) smaller else this
}
