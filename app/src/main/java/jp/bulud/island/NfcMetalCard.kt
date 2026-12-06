package jp.bulud.island

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// Beveled contours sampled from MOTION/LAB's CC0 GLB Primitives 6 / card.glb.
private val cardEdge = cardContour(listOf(
    Offset(0.87804f, 0.63447f), Offset(0.92460f, 0.62518f), Offset(0.96423f, 0.59870f),
    Offset(0.99071f, 0.55907f), Offset(1f, 0.51250f),
))
private val cardFace = cardContour(listOf(
    Offset(0.87786f, 0.62390f), Offset(0.92056f, 0.61541f), Offset(0.95675f, 0.59122f),
    Offset(0.98094f, 0.55503f), Offset(0.98943f, 0.51233f),
))
private const val CardEdgeDepth = 0.01468f
private const val CardFaceDepth = 0.02525f

private fun cardContour(corner: List<Offset>): List<Offset> = buildList {
    corner.forEach { add(Offset(it.x, -it.y)) }
    corner.asReversed().forEach { add(it) }
    corner.forEach { add(Offset(-it.x, it.y)) }
    corner.asReversed().forEach { add(Offset(-it.x, -it.y)) }
}

internal const val NfcCardSpinMillis = 800f

internal fun nfcCardArrival(time: Float): Float = (time / NfcCardSpinMillis).coerceIn(0f, 1f)

internal fun nfcCardTurnsRemaining(time: Float): Float {
    val remaining = 1f - nfcCardArrival(time)
    // Integral of a smoothstep velocity from 10 turns/s down to zero over 0.8 seconds.
    return 8f * remaining * remaining * remaining * (1f - 0.5f * remaining)
}

@Composable
internal fun NfcMetalCard(
    time: State<Float>,
    modifier: Modifier = Modifier.size(112.dp, 91.dp),
) {
    val path = remember { Path() }
    Canvas(modifier.graphicsLayer {
        val arrival = nfcCardArrival(time.value)
        val remaining = 1f - arrival
        alpha = 1f - remaining * remaining * remaining
    }) {
        val yaw = -2f * PI.toFloat() * nfcCardTurnsRemaining(time.value)
        val cy = cos(yaw)
        val sy = sin(yaw)
        val unit = size.width * 0.435f

        fun project(x: Float, y: Float, z: Float): Offset {
            val horizontal = x * cy + z * sy
            val depth = z * cy - x * sy
            val perspective = 3.8f / (3.8f - depth)
            return center + Offset(horizontal, y) * (unit * perspective)
        }
        fun ring(points: List<Offset>, depth: Float) = points.map { project(it.x, it.y, depth) }
        fun outline(points: List<Offset>) {
            path.rewind()
            path.moveTo(points.first().x, points.first().y)
            points.drop(1).forEach { path.lineTo(it.x, it.y) }
            path.close()
        }
        fun cross(from: Offset, to: Offset): Float = from.x * to.y - from.y * to.x

        val back = ring(cardFace, -CardFaceDepth)
        val backEdge = ring(cardEdge, -CardEdgeDepth)
        val frontEdge = ring(cardEdge, CardEdgeDepth)
        val front = ring(cardFace, CardFaceDepth)
        fun drawBand(far: List<Offset>, near: List<Offset>, sheen: Float) {
            for (i in far.indices) {
                val j = (i + 1) % far.size
                val a = far[i]
                val b = far[j]
                val c = near[j]
                val d = near[i]
                if (cross(b - a, d - a) <= 0f) continue
                val lit = (0.50f + 0.23f * cos(yaw + i * 0.31f) + sheen).coerceIn(0.34f, 0.95f)
                outline(listOf(a, b, c, d))
                drawPath(path, Color(lit * 0.91f, lit * 0.96f, lit))
            }
        }
        drawBand(back, backEdge, 0.12f)
        drawBand(backEdge, frontEdge, -0.07f)
        drawBand(frontEdge, front, 0.19f)

        val faceUp = cy >= 0f
        val face = if (faceUp) front else back
        val faceDepth = if (faceUp) CardFaceDepth else -CardFaceDepth
        val reflection = 0.48f + 0.19f * sin(yaw - 0.32f)
        outline(face)
        drawPath(path, Brush.linearGradient(
            0f to Color(0xFF737B90),
            reflection - 0.22f to Color(0xFFABB4C8),
            reflection - 0.075f to Color(0xFFE1E8F5),
            reflection to Color(0xFFFDFEFF),
            reflection + 0.055f to Color(0xFFCED6E7),
            reflection + 0.17f to Color(0xFF8B94A8),
            1f to Color(0xFFD5D9E5),
            start = center + Offset(-unit, -0.64f * unit),
            end = center + Offset(unit, 0.64f * unit),
        ))
        drawPath(path, Color.White.copy(alpha = 0.65f), style = Stroke(0.55.dp.toPx()))

        if (faceUp) {
            val chip = listOf(Offset(-0.65f, -0.17f), Offset(-0.32f, -0.17f),
                Offset(-0.32f, 0.12f), Offset(-0.65f, 0.12f))
            outline(ring(chip, faceDepth))
            drawPath(path, Brush.linearGradient(listOf(Color(0xFFE4DCCB), Color(0xFFB2A99C))))
            drawPath(path, Color(0xFF786E65), style = Stroke(0.65.dp.toPx()))
            for (y in listOf(-0.077f, 0.023f)) {
                drawLine(Color(0xFF8B8070), project(-0.64f, y, faceDepth),
                    project(-0.33f, y, faceDepth), 0.55.dp.toPx(), StrokeCap.Round)
            }
        } else {
            outline(ring(listOf(Offset(-0.91f, -0.31f), Offset(0.91f, -0.31f),
                Offset(0.91f, -0.14f), Offset(-0.91f, -0.14f)), faceDepth))
            drawPath(path, Color(0xFF555A68).copy(alpha = 0.66f))
        }
    }
}
