package jp.bulud.island

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.roundToInt

internal fun clippedTextEdges(starts: List<Float>, width: Float, viewport: Float): Pair<Boolean, Boolean> =
    starts.any { it < -1f && it + width > 1f } to starts.any { it < viewport - 1 && it + width > viewport + 1 }

@Composable internal fun OverflowText(value: String, style: TextStyle, color: Color, reduced: Boolean, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val layout = remember(value, style, color) {
        measurer.measure(value, style = style.copy(color = color), softWrap = false, maxLines = 1)
    }
    var availablePx by remember { mutableFloatStateOf(0f) }
    val overflow = availablePx > 0f && layout.size.width > availablePx + 1f
    val offset = remember(value) { Animatable(0f) }
    val gap = with(density) { 28.dp.toPx() }
    val period = layout.size.width + gap

    LaunchedEffect(value, overflow, reduced, period) {
        offset.snapTo(0f)
        if (!overflow || reduced) return@LaunchedEffect
        while (isActive) {
            delay(1300)
            offset.animateTo(-period, tween((period / density.density / 28f * 1000).roundToInt(), easing = LinearEasing))
            offset.snapTo(0f)
        }
    }

    val heightDp = with(density) { layout.size.height.toDp() }
    Canvas(
        modifier
            .fillMaxWidth()
            .height(heightDp)
            .onSizeChanged { availablePx = it.width.toFloat() }
            .clipToBounds()
            .semantics { text = AnnotatedString(value) }
            .graphicsLayer {
                if (overflow && !reduced) compositingStrategy = CompositingStrategy.Offscreen
            }
            .drawWithContent {
                drawContent()
                if (overflow && !reduced && size.width > 0f) {
                    val starts = listOf(offset.value, offset.value + period)
                    val (cutLeft, cutRight) = clippedTextEdges(starts, layout.size.width.toFloat(), size.width)
                    val fade = 12.dp.toPx().coerceAtMost(size.width / 3f)
                    if (cutLeft) drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), 0f, fade), blendMode = BlendMode.DstIn)
                    if (cutRight) drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), size.width - fade, size.width), blendMode = BlendMode.DstIn)
                }
            },
    ) {
        if (!overflow || reduced) {
            drawText(layout, topLeft = Offset.Zero)
        } else {
            drawText(layout, topLeft = Offset(offset.value, 0f))
            drawText(layout, topLeft = Offset(offset.value + period, 0f))
        }
    }
}
