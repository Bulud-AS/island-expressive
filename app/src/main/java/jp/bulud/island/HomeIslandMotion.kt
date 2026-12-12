@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package jp.bulud.island

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.toShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

internal enum class HomeIslandCue(val label: String, val labelRes: Int = 0) {
    Live("ライブ", R.string.live_island), Idle(""), Music("音楽", R.string.music), Navigation("マップ", R.string.maps), Charging("充電", R.string.charging), Timer("タイマー", R.string.timer),
    Stopwatch("ストップウォッチ", R.string.stopwatch), Call("通話", R.string.call), Payment("決済", R.string.payment), Bluetooth("Bluetooth", R.string.bluetooth);

    companion object {
        fun from(display: IslandState, visible: Boolean): HomeIslandCue {
            if (!visible) return Idle
            if (display.nfc != null) return Payment
            if (display.bluetoothNotice != null) return Bluetooth
            return when (display.activeFeatures().primary(null)) {
                IslandFeature.Live -> Live
                IslandFeature.Music -> Music
                IslandFeature.Navigation -> Navigation
                IslandFeature.Charging -> Charging
                IslandFeature.Timer -> Timer
                IslandFeature.Stopwatch -> Stopwatch
                IslandFeature.Call -> Call
                null -> Idle
            }
        }
    }
}

@Composable
internal fun HomeIslandMotion(cue: HomeIslandCue, display: IslandState, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val reduced = LocalReducedMotion.current
    val movingMusic = cue == HomeIslandCue.Music && display.playing && !reduced
    val direction = display.navigation.maneuver
    val enter = remember(cue, reduced, direction.takeIf { cue == HomeIslandCue.Navigation }) {
        Animatable(if (reduced || cue == HomeIslandCue.Idle) 1f else 0f)
    }
    LaunchedEffect(enter) {
        if (!reduced && cue != HomeIslandCue.Idle) {
            enter.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow))
        }
    }
    val musicBeat = if (movingMusic) {
        rememberInfiniteTransition(label = "homeMusic").animateFloat(
            initialValue = 0f, targetValue = (2 * PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(1450, easing = LinearEasing)),
            label = "homeMusicPhase",
        )
    } else null

    val shape = when (cue) {
        HomeIslandCue.Music -> MaterialShapes.Flower.toShape()
        HomeIslandCue.Navigation -> MaterialShapes.Gem.toShape()
        HomeIslandCue.Charging -> MaterialShapes.Sunny.toShape()
        HomeIslandCue.Timer, HomeIslandCue.Stopwatch -> MaterialShapes.Cookie9Sided.toShape()
        else -> RoundedCornerShape(22.dp)
    }
    val icon = when (cue) {
        HomeIslandCue.Music -> Symbols.MusicNote
        HomeIslandCue.Navigation -> Symbols.Layers
        HomeIslandCue.Charging, HomeIslandCue.Timer -> Symbols.Bolt
        HomeIslandCue.Stopwatch -> Symbols.GraphicEq
        HomeIslandCue.Call -> Symbols.Call
        HomeIslandCue.Payment -> Symbols.CheckCircle
        HomeIslandCue.Bluetooth -> Symbols.Bluetooth
        HomeIslandCue.Live, HomeIslandCue.Idle -> Symbols.Layers
    }
    BoxWithConstraints(modifier.height(88.dp).clearAndSetSemantics {}) {
        val unit = minOf(maxWidth * 0.58f, 68.dp)
        Box(
            Modifier.align(Alignment.CenterEnd).offset(x = (-4).dp, y = 7.dp)
                .size(unit * 0.95f, unit * 0.77f)
                .graphicsLayer {
                    rotationZ = 15f - (1f - enter.value) * 21f
                    translationX = (1f - enter.value) * 9.dp.toPx()
                }
                .background(scheme.tertiary.copy(alpha = 0.36f), RoundedCornerShape(18.dp)),
        )
        Box(
            Modifier.align(Alignment.CenterStart).offset(y = if (cue == HomeIslandCue.Music) (-4).dp else 0.dp)
                .size(unit)
                .graphicsLayer {
                    val bounce = enter.value
                    scaleX = 0.73f + 0.27f * bounce
                    scaleY = scaleX
                    rotationZ = -10f - 24f * (1f - bounce)
                }
                .background(if (cue == HomeIslandCue.Idle) scheme.surfaceContainerHighest else scheme.primary, shape),
            contentAlignment = Alignment.Center,
        ) {
            val tint = if (cue == HomeIslandCue.Idle) scheme.onSurfaceVariant else scheme.onPrimary
            if (cue == HomeIslandCue.Navigation && direction.directionLabel != null) {
                NavigationDirectionIcon(direction, tint, Modifier.size(unit * 0.46f))
            } else {
                Icon(icon, null, Modifier.size(unit * 0.45f), tint = tint)
            }
        }
        if (cue == HomeIslandCue.Music) {
            val levelColor = scheme.onSecondaryContainer
            val liveLevels by IslandBus.levels.collectAsState()
            val levels = if (!movingMusic) emptyList() else if (display.preview?.music != null) display.levels else liveLevels
            Canvas(
                Modifier.align(Alignment.BottomEnd).widthIn(max = 66.dp).fillMaxWidth(0.56f).height(33.dp)
                    .background(scheme.secondaryContainer, RoundedCornerShape(20.dp)),
            ) {
                val usable = size.width * 0.67f
                for (i in 0..4) {
                    val x = size.width * 0.165f + i * (usable / 4f)
                    val fallback = if (musicBeat != null) 0.37f + 0.16f * sin(musicBeat.value + i * 0.91f) else
                        listOf(0.36f, 0.60f, 0.28f, 0.54f, 0.39f)[i]
                    val sample = levels.getOrNull(i + 2)?.coerceIn(0f, 1f) ?: 0f
                    val half = size.height * 0.34f * maxOf(sample, fallback)
                    drawLine(levelColor, Offset(x, center.y - half), Offset(x, center.y + half), 2.5.dp.toPx(), StrokeCap.Round)
                }
            }
        }
    }
}
