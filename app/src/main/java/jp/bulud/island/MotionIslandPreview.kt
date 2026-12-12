package jp.bulud.island

import android.content.SharedPreferences
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.sin

private val PreviewAccent = Color(0xFFFFC2AB)

@Composable
internal fun MotionIslandPreview(
    prefs: SharedPreferences,
    slot: IslandMotionSlot,
    reduced: Boolean,
    progress: () -> Float,
    otherProgress: () -> Float,
    editingHeight: Boolean,
) {
    val frame by AlbumFramePreferences.options.collectAsState()
    val corners by IslandPanelPreferences.roundness.collectAsState()
    val width = remember(prefs) { prefs.getFloat("width", 208f).coerceIn(84f, 260f) }
    val height = remember(prefs) { prefs.getFloat("height", DefaultIslandHeightDp).coerceIn(16f, 80f) }
    val expanded = remember(prefs) { prefs.getFloat("expanded_height", DefaultIslandExpandedHeightDp).coerceIn(158f, 340f) }
    val switch = slot == IslandMotionSlot.ActivityTransition
    val controls = slot == IslandMotionSlot.ControlsAndShapes
    BoxWithConstraints(Modifier.fillMaxWidth().clearAndSetSemantics {}, contentAlignment = Alignment.TopCenter) {
        // Scale the entire phone coordinate space, keeping the graph stationary during playback.
        val scale = maxWidth.value / 384f
        if (scale <= 0f) return@BoxWithConstraints
        val density = LocalDensity.current.density * scale
        CompositionLocalProvider(LocalDensity provides Density(density, 1f)) {
            val p = progress()
            val x = if (controls) 1f else if (editingHeight) otherProgress() else p
            val y = if (controls) 1f else if (editingHeight) p else otherProgress()
            val morph = if (switch) 0f else x.coerceIn(0f, 1f)
            val timer = if (switch) p.coerceIn(0f, 1f) else 0f
            val w = (width + ((if (switch) 154f else 360f) - width) * x).coerceIn(60f, 384f)
            val h = if (switch) height else (height + (expanded - height) * y).coerceIn(14f, expanded * 1.10f)
            val base = h * .5f * (1f - morph) + expanded * .12f * morph
            val radius = islandPanelRadius(w, h, base, corners.atExpansion(morph))
            val cover = frame.useCover(hasArtwork = false, demo = true)
            val sample = remember { IslandPreview.Music() }
            Box(Modifier.fillMaxWidth().height((if (switch) height + 16f else expanded * 1.10f + 4f).dp),
                contentAlignment = Alignment.TopCenter) {
                Box(Modifier.size(w.dp, h.dp).clip(islandShape(radius * density, corners.continuous))
                    .background(Color.Black)) {
                    val detail = ((morph - .09f) / .55f).coerceIn(0f, 1f)
                    if (detail > 0f) {
                        Box(Modifier.align(Alignment.TopCenter).wrapContentSize(Alignment.TopCenter, unbounded = true)
                            .requiredSize(360.dp, expanded.dp).graphicsLayer { alpha = detail }) {
                            if (cover) CoverBackground(null, 0, 14.dp, reduced, !controls || p > .5f)
                            else Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                                listOf(Color.Black, Color(0xFF362334)))))
                            PreviewPlayer(sample, cover, frame.skipFill, if (controls) p else 1f)
                        }
                    }
                    val icon = height * .66f
                    val artSize = icon + (54f - icon) * morph
                    val artTop = (height - icon) / 2f * (1f - morph) + 19f * morph
                    val artShape = rememberAlbumFrameShape(frame.shape) ?: RoundedCornerShape((50 - 38 * morph).toInt())
                    Box(Modifier.offset((9 + 11 * morph).dp, artTop.dp).size(artSize.dp)
                        .graphicsLayer {
                            alpha = (1f - timer) * (if (cover) 1f - detail else 1f)
                            translationX = -timer * 32.dp.toPx()
                            rotationZ = frame.rotation
                            scaleX = frame.scale
                            scaleY = frame.scale
                            shape = artShape
                            clip = true
                        }) { DemoCover(0) }
                    Canvas(Modifier.align(Alignment.TopEnd).offset((-9 - 11 * morph).dp,
                        ((height - icon) / 2f * (1 - morph) + 25f * morph).dp)
                        .size((icon * 1.35f + (52f - icon * 1.35f) * morph).dp, (icon + (29f - icon) * morph).dp)
                        .graphicsLayer { alpha = 1 - timer; translationX = -timer * 32.dp.toPx() }) {
                        val step = size.width / 10
                        repeat(9) { i ->
                            val level = .5f + .35f * sin(i * 1.78f + p * 7f)
                            val half = level * size.height / 2
                            drawLine(if (i < 4) PreviewAccent else Color.White,
                                Offset(step * (i + 1), center.y - half), Offset(step * (i + 1), center.y + half),
                                step * .58f, StrokeCap.Round)
                        }
                    }
                    if (switch) Row(Modifier.fillMaxSize().graphicsLayer {
                        alpha = timer
                        translationX = (1 - p) * 48.dp.toPx()
                    }.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(Symbols.PauseFilled, null, Modifier.size((height * .58f).dp), tint = PreviewAccent)
                        Text("04:18", color = PreviewAccent, fontSize = (height * .43f).coerceAtMost(21f).sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun BoxScope.PreviewPlayer(sample: IslandPreview.Music, cover: Boolean, fill: Boolean, play: Float) {
    val t = play.coerceIn(0f, 1f)
    Column(if (cover) Modifier.align(Alignment.BottomStart).padding(start = 20.dp, bottom = 61.dp)
        else Modifier.padding(start = 86.dp, top = 22.dp)) {
        Text(sample.title, fontSize = 21.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
        Text("Sample audio", fontSize = 13.sp, lineHeight = 17.sp, color = Color.White.copy(alpha = .72f))
    }
    @Composable fun Play() {
        Box(Modifier.size(if (cover) 56.dp else 66.dp, if (cover) 44.dp else 50.dp)
            .graphicsLayer { scaleX = 1 + .09f * (play - t); scaleY = scaleX }
            .background(PreviewAccent, RoundedCornerShape((26f - 16f * t).dp)), contentAlignment = Alignment.Center) {
            Icon(if (t > .5f) Symbols.PauseFilled else Symbols.PlayArrow, null, Modifier.size(29.dp), tint = Color.Black)
        }
    }
    @Composable fun Seek(modifier: Modifier) {
        Box(modifier.fillMaxWidth().height(4.dp).background(Color.White.copy(alpha = .3f), CircleShape)) {
            Box(Modifier.fillMaxWidth(sample.position.toFloat() / sample.duration).fillMaxHeight()
                .background(Color.White, CircleShape))
        }
    }
    if (cover) Box(Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 62.dp)) { Play() }
    else Seek(Modifier.align(Alignment.BottomCenter).padding(horizontal = 22.dp, vertical = 0.dp).offset(y = (-72).dp))
    Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically) {
        @Composable fun Control(icon: androidx.compose.ui.graphics.vector.ImageVector, small: Boolean) {
            Box(Modifier.size(if (small) 30.dp else 39.dp)
                .background(if (fill) Color.White.copy(alpha = .18f) else Color.Transparent, CircleShape),
                contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(if (small) 19.dp else 26.dp), tint = Color.White)
            }
        }
        Control(Symbols.Replay10, true)
        Control(Symbols.SkipPrevious, false)
        if (cover) Seek(Modifier.weight(1f)) else Play()
        Control(Symbols.SkipNext, false)
        Control(Symbols.Forward10, true)
    }
}
