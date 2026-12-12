package jp.bulud.island

import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

internal fun AlbumFrameOptions.useCover(hasArtwork: Boolean, demo: Boolean) =
    coverBackground && (hasArtwork || demo)

@Composable
internal fun CoverBackground(art: Bitmap?, demoTrack: Int?, top: Dp, reduced: Boolean, playing: Boolean) {
    val zoom = animateFloatAsState(
        targetValue = if (playing && !reduced) 1.04f else 1f,
        animationSpec = if (reduced) snap() else tween(420),
        label = "coverPlaybackZoom",
    )
    Box(Modifier.fillMaxSize().drawWithCache {
        val h = size.height.coerceAtLeast(1f)
        val fadeEnd = (top.toPx() + 22.dp.toPx()).coerceAtMost(h)
        val mask = Brush.verticalGradient(
            0f to Color.Black,
            .60f to Color.Black.copy(alpha = .98f),
            1f to Color.Black.copy(alpha = .58f),
            endY = fadeEnd,
        )
        val shade = Brush.verticalGradient(
            0f to Color.Transparent, .55f to Color.Transparent, 1f to Color.Black.copy(alpha = .52f),
        )
        onDrawWithContent {
            drawContent()
            drawRect(mask)
            drawRect(shade)
        }
    }) {
        Crossfade(art to demoTrack, modifier = Modifier.fillMaxSize().graphicsLayer {
            scaleX = zoom.value
            scaleY = zoom.value
        }, animationSpec = if (reduced) snap() else tween(320), label = "musicCover") { (bitmap, track) ->
            if (bitmap != null && !bitmap.isRecycled) {
                Image(remember(bitmap) { bitmap.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else if (track != null) {
                DemoCover(track)
            }
        }
    }
}

// The built-in music demo has no media session or embedded artwork.
@Composable
internal fun DemoCover(track: Int) {
    val (sky, light) = when (track) {
        1 -> Color(0xFF004B65) to Color(0xFF96FFCF)
        2 -> Color(0xFF81275E) to Color(0xFFFFB451)
        else -> Color(0xFF49319C) to Color(0xFFFF9478)
    }
    Spacer(Modifier.fillMaxSize().drawWithCache {
        val w = size.width
        val h = size.height
        val sun = Offset(.68f * w, .43f * h)
        val horizon = Brush.linearGradient(listOf(sky, light), Offset.Zero, Offset(w, h))
        val disc = Brush.verticalGradient(listOf(Color.White, light), h * .1f, h * .7f)
        val paths = List(4) { layer ->
            Path().apply {
                moveTo(0f, h)
                for (i in 0..60) {
                    val x = i / 60f
                    val y = .54f + layer * .105f + .095f * sin(x * 7f + layer + track) + .035f * cos(x * 15f - layer)
                    lineTo(x * w, y * h)
                }
                lineTo(w, h)
                close()
            }
        }
        onDrawBehind {
            drawRect(horizon)
            drawCircle(disc, h * .29f, sun)
            drawCircle(Color.White.copy(alpha = .7f), h * .34f, sun, style = Stroke(1.dp.toPx()))
            paths.forEach { drawPath(it, sky.copy(alpha = .48f)) }
        }
    })
}
