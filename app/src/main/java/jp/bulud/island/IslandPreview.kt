package jp.bulud.island

import kotlin.math.sin

data class IslandPreview(
    val charging: ChargingBanner? = null,
    val navigation: NavigationState? = null,
    val navigationSimulation: NavigationSimulation? = null,
    val music: Music? = null,
    val clocks: List<ClockActivity> = emptyList(),
    val call: CallActivity? = null,
) {
    internal fun activeOrNull(): IslandPreview? =
        takeIf { charging != null || navigation != null || music != null || clocks.isNotEmpty() || call != null }

    data class Music(
        val position: Long = 42_000L,
        val playing: Boolean = true,
        val trackIndex: Int = 0,
        val outputId: String = Speaker,
    ) {
        internal val title get() = Tracks[trackIndex].first
        internal val duration get() = Tracks[trackIndex].second
        fun seekTo(position: Long) = copy(position = position.coerceIn(0L, duration))

        fun toggle() = if (playing) copy(playing = false) else {
            copy(position = if (position == duration) 0L else position, playing = true)
        }

        internal fun skip(offset: Int) = copy(trackIndex = (trackIndex + offset).mod(Tracks.size), position = 0L)

        internal fun advance(elapsed: Long): Music {
            val next = seekTo(position + elapsed)
            return next.copy(playing = next.position < duration)
        }

        companion object {
            internal const val Speaker = "demo:speaker"
            internal const val Headphones = "demo:headphones"
            private val Tracks = listOf("Orbit" to 180_000L, "Signal" to 204_000L, "Afterglow" to 156_000L)
        }
    }
}

private val NoNavigation = NavigationState()

internal fun IslandState.forDisplay(): IslandState {
    val sample = preview ?: return this
    val music = sample.music
    val displayed = copy(
        chargingBanner = sample.charging.takeUnless { sample.call?.phase == CallPhase.Ringing },
        batteryLevel = if (sample.charging != null) 78 else batteryLevel,
        navigation = sample.navigation ?: NoNavigation,
        clocks = sample.clocks,
        call = sample.call,
    )
    if (music != null) {
        return displayed.copy(
            artwork = null,
            title = music.title,
            artist = "Sample audio",
            composer = "",
            playing = music.playing,
            local = false,
            sourcePackage = "",
            canSeek = true,
            canSkipPrevious = true,
            canSkipNext = true,
            position = music.position,
            duration = music.duration,
            levels = if (music.playing) List(9) { band ->
                val time = music.position / 1_000.0
                val pulse = 0.53 + 0.23 * sin(time * 8.0 + band * 0.9) +
                    0.18 * sin(time * 17.0 - band * 1.7)
                (pulse * (1.0 - band * 0.054)).toFloat()
            } else IslandBus.zeroLevels,
        )
    }
    return displayed.copy(playing = false, local = false, sourcePackage = "", artwork = null, levels = IslandBus.zeroLevels)
}
