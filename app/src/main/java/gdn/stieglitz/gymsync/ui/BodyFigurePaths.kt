package gdn.stieglitz.gymsync.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import gdn.stieglitz.gymsync.data.BodyPart
import kotlin.math.hypot

/*
 * The drawing behind BodyFigure. One unit is a hundredth of the height of the head; x counts from the
 * middle of the body, y from the top of the head. Only the right half of the picture is defined, the
 * other one is its mirror image. Neighbours share their border: the gap is cut when drawing, so it is
 * equally wide everywhere and at every size.
 */

internal const val FIGURE_WIDTH = 344f
internal const val FIGURE_HEIGHT = 766f

/** Space above the head */
internal const val FIGURE_TOP = 8f

/** A start point followed by cubic Bezier curves: two control points and the end of each. */
internal class Outline(val points: List<Offset>) {
    constructor(vararg xy: Float) : this(xy.asList().chunked(2) { (x, y) -> Offset(x, y) })

    fun mirrored() = Outline(points.map { Offset(-it.x, it.y) })

    /** Joins a right half, drawn from the middle to the middle, with its mirror image. */
    fun closedBySymmetry() = Outline(points + mirrored().points.asReversed().drop(1))

    /** In pixels, for a figure that is [scale] pixels per unit and has its middle at [centerX]. */
    fun toPath(scale: Float, centerX: Float) = Path().apply {
        val p = points.map { Offset(centerX + it.x * scale, (it.y + FIGURE_TOP) * scale) }
        moveTo(p[0].x, p[0].y)
        for (i in 1 until p.size step 3) cubicTo(p[i].x, p[i].y, p[i + 1].x, p[i + 1].y, p[i + 2].x, p[i + 2].y)
        close()
    }

    private val polygon by lazy {
        (0 until points.size - 1 step 3).flatMap { i -> (0 until CURVE_STEPS).map { bezier(i, it / CURVE_STEPS.toFloat()) } }
    }

    private fun bezier(i: Int, t: Float): Offset {
        val u = 1 - t
        return points[i] * (u * u * u) + points[i + 1] * (3 * u * u * t) + points[i + 2] * (3 * u * t * t) + points[i + 3] * (t * t * t)
    }

    /** How far [p] is from the shape, 0 inside. */
    fun distanceTo(p: Offset): Float {
        var inside = false
        var nearest = Float.MAX_VALUE
        var a = polygon.last()
        for (b in polygon) {
            if ((a.y > p.y) != (b.y > p.y) && p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x) inside = !inside
            val ab = b - a
            val length = ab.getDistanceSquared()
            val t = if (length == 0f) 0f else (((p.x - a.x) * ab.x + (p.y - a.y) * ab.y) / length).coerceIn(0f, 1f)
            nearest = minOf(nearest, hypot(p.x - a.x - t * ab.x, p.y - a.y - t * ab.y))
            a = b
        }
        return if (inside) 0f else nearest
    }

    private companion object {
        const val CURVE_STEPS = 12
    }
}

private val HEAD = Outline(
    0f, 0f,
    23f, 0f, 36.5f, 17f, 36.5f, 43f, 36.5f, 64f, 33.5f, 77f, 26.5f, 86f, 24f, 89.5f, 23f, 94f, 23f, 99f,
    23f, 107f, 23f, 112f, 25.5f, 117f, 27.5f, 121f, 26.5f, 123.5f, 22f, 125.5f, 15f, 129.5f, 7f, 131f, 0f, 131f,
).closedBySymmetry()

private val TRUNK = Outline(
    0f, 131f,
    7f, 131f, 15f, 129.5f, 22f, 125.5f, 26f, 123.5f, 28.5f, 123.5f, 32f, 125.5f, 41f, 130.5f, 52f, 133f, 62f, 136.5f,
    66.5f, 138f, 68.5f, 140f, 68f, 144f, 66f, 160f, 69f, 186f, 72f, 207f, 75f, 232f, 68.5f, 264f, 68.5f, 292f,
    68.5f, 312f, 70f, 328f, 71f, 343f, 71.5f, 350f, 69f, 353f, 64f, 355.5f, 46f, 364f, 30f, 384f, 0f, 384f,
).closedBySymmetry()

private val ARM = Outline(
    68f, 144f,
    68.5f, 139.5f, 71f, 138f, 76f, 139.5f, 96f, 144f, 107f, 161f, 111f, 188f, 115.5f, 222f, 124f, 246f, 129.5f, 276f,
    134f, 301f, 141.5f, 330f, 146f, 362f, 147f, 368f, 145f, 371f, 140f, 372f, 135.5f, 373f, 132f, 374f, 128f, 375f,
    123f, 376f, 121.5f, 373f, 120.5f, 368f, 115.5f, 342f, 104.5f, 322f, 98f, 288f, 93f, 261f, 76.5f, 238f, 72f, 207f,
    69f, 186f, 66f, 160f, 68f, 144f,
)

private val HAND = Outline(
    127f, 376f,
    132f, 375f, 137f, 374f, 142f, 372.5f, 146f, 371.5f, 148f, 373f, 149f, 377f, 152f, 390f, 158f, 402f, 158f, 418f,
    158f, 433f, 154f, 446f, 146f, 446f, 138f, 446f, 134.5f, 440f, 132.5f, 430f, 131.5f, 424.5f, 128f, 422f, 125f, 417f,
    120.5f, 409f, 121.5f, 402f, 122.5f, 390f, 123f, 383f, 122.5f, 377f, 127f, 376f,
)

private val LEG = Outline(
    64f, 355.5f,
    70f, 353f, 73f, 355f, 74f, 362f, 79f, 406f, 59f, 472f, 59f, 532f, 59f, 555f, 62.5f, 568f, 62.5f, 592f,
    62.5f, 630f, 51.5f, 660f, 51f, 692f, 51f, 698f, 49f, 700f, 45f, 700f, 41f, 700f, 37f, 700f, 33f, 700f,
    29f, 700f, 27f, 698f, 27f, 692f, 26.5f, 660f, 14f, 632f, 14f, 596f, 14f, 572f, 18.5f, 558f, 18.5f, 534f,
    18.5f, 478f, 0.5f, 440f, 0f, 396f, 0f, 388f, 2f, 384f, 9f, 384f, 33f, 382f, 47f, 363.5f, 64f, 355.5f,
)

private val FOOT = Outline(
    33f, 701f,
    37f, 701f, 41f, 701f, 45f, 701f, 49f, 701f, 51f, 703f, 52f, 708f, 54.5f, 722f, 68f, 729f, 68f, 740f,
    68f, 747f, 63f, 750f, 56f, 750.5f, 48f, 751f, 40f, 751f, 32f, 750.5f, 25f, 750f, 21f, 746f, 22f, 738f,
    23.5f, 726f, 27f, 718f, 27f, 708f, 27f, 703f, 29f, 701f, 33f, 701f,
)

/** Head, hands and feet: nothing is measured there. */
internal val neutralOutlines = listOf(HEAD, HAND, HAND.mirrored(), FOOT, FOOT.mirrored())

/** Seen from the front: the left side of the person is the right one of the picture. */
internal val partOutlines = mapOf(
    BodyPart.TRUNK to TRUNK,
    BodyPart.LEFT_ARM to ARM, BodyPart.RIGHT_ARM to ARM.mirrored(),
    BodyPart.LEFT_LEG to LEG, BodyPart.RIGHT_LEG to LEG.mirrored(),
)

/** The region at [p] or the nearest one within [reach], all in units of the drawing. */
internal fun partAt(p: Offset, reach: Float): BodyPart? =
    partOutlines.mapValues { it.value.distanceTo(p) }.minBy { it.value }.takeIf { it.value <= reach }?.key
