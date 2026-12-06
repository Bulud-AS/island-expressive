package jp.bulud.island

import org.junit.Assert.*
import org.junit.Test

class PlaybackMathTest {
    @Test fun tenSecondSeekKeepsBounds() {
        assertEquals(25000L, PlaybackMath.seekBy(15000, 10000, 60000))
        assertEquals(5000L, PlaybackMath.seekBy(15000, -10000, 60000))
        assertEquals(0L, PlaybackMath.seekBy(3000, -10000, 60000))
        assertEquals(60000L, PlaybackMath.seekBy(57000, 10000, 60000))
    }
    @Test fun onlyTheSourceAppSuppressesTheIsland() {
        assertTrue(PlaybackMath.hideForSource("music.app", "music.app"))
        assertFalse(PlaybackMath.hideForSource("music.app", "launcher.app"))
        assertFalse(PlaybackMath.hideForSource("", ""))
    }
    @Test fun pausingClearsOldBarsAndRejectsLateAudioFrames() {
        val original = IslandBus.state.value
        try {
            IslandBus.update { it.copy(playing = true, levels = List(9) { 0.8f }) }
            IslandBus.update { it.copy(playing = false) }
            assertTrue(IslandBus.state.value.levels.all { it == 0f })
            IslandBus.update { it.copy(levels = List(9) { 0.7f }) }
            assertTrue(IslandBus.state.value.levels.all { it == 0f })
        } finally { IslandBus.state.value = original }
    }
}
