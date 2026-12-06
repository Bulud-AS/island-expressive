package jp.bulud.island

import androidx.compose.runtime.*
import kotlin.math.*

internal class SpectrumAnimator {
    val values = FloatArray(9)
    var tick by mutableLongStateOf(0L)
}

/** Draw-phase spectrum animator: updates values in-place without triggering Compose recomposition. */
@Composable internal fun spectrumMotionState(levels: List<Float>, active: Boolean, reduced: Boolean): SpectrumAnimator {
    val target by rememberUpdatedState(levels)
    val animator = remember { SpectrumAnimator() }
    LaunchedEffect(active, reduced) {
        if (!active) {
            var changed = false
            for (i in 0..8) if (animator.values[i] != 0f) { animator.values[i] = 0f; changed = true }
            if (changed) animator.tick++
        } else if (!reduced) {
            var last = 0L
            do {
                withFrameNanos { now ->
                    val dt = if (last == 0L) 1.0 / 60 else ((now - last) / 1e9).coerceIn(0.001, 0.05)
                    last = now
                    var changed = false
                    for (i in 0..8) {
                        val goal = target.getOrElse(i) { 0f }
                        val before = animator.values[i]
                        val tau = if (goal > before) 0.008 else 0.028
                        val value = before + (goal - before) * (1 - exp(-dt / tau)).toFloat()
                        val next = if (abs(value - goal) < 0.001f) goal else value
                        if (next != before) { animator.values[i] = next; changed = true }
                    }
                    if (changed) animator.tick++
                }
            } while (active || animator.values.any { it > 0.001f })
        }
    }
    if (active && reduced) {
        SideEffect {
            var changed = false
            for (i in 0..8) {
                val goal = levels.getOrElse(i) { 0f }
                if (animator.values[i] != goal) { animator.values[i] = goal; changed = true }
            }
            if (changed) animator.tick++
        }
    }
    return animator
}

/** Display-paced interpolation follows measured audio levels; it generates no audio values. */
@Composable internal fun spectrumMotion(levels: List<Float>, active: Boolean, reduced: Boolean): List<Float> {
    val target by rememberUpdatedState(levels)
    var shown by remember { mutableStateOf(List(9) { 0f }) }
    LaunchedEffect(active, reduced) {
        if (!reduced) {
            var last = 0L
            do {
                withFrameNanos { now ->
                    val dt = if (last == 0L) 1.0 / 60 else ((now - last) / 1e9).coerceIn(0.001, 0.05)
                    last = now
                    val next = List(9) { i ->
                        val goal = target.getOrElse(i) { 0f }
                        val before = shown[i]
                        val tau = if (goal > before) 0.008 else 0.028
                        val value = before + (goal - before) * (1 - exp(-dt / tau)).toFloat()
                        if (abs(value - goal) < 0.001f) goal else value
                    }
                    if (shown != next) shown = next
                }
            } while (active || shown.any { it > 0.001f })
        }
    }
    return if (!active) IslandBus.zeroLevels else if (reduced) levels else shown
}
