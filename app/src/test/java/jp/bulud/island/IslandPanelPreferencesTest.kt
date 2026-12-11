package jp.bulud.island

import org.junit.Assert.*
import org.junit.Test

class IslandPanelPreferencesTest {
    @Test
    fun cornerRadiusPreservesDefaultAndClampsToThePanelBounds() {
        assertEquals(18f, islandPanelRadius(200f, 40f, 18f, 100f), 0f)
        assertEquals(0f, islandPanelRadius(200f, 40f, 18f, 0f), 0f)
        assertEquals(20f, islandPanelRadius(200f, 40f, 18f, 150f), 0f)
        assertEquals(100f, clampIslandRoundness(Float.NaN), 0f)
        assertEquals(150f, clampIslandRoundness(900f), 0f)
    }

    @Test
    fun respectsPanelChoicesAndHidesUnavailableData() {
        val all = MusicAccessory.entries.toSet()
        assertEquals(setOf(MusicAccessory.Output, MusicAccessory.Queue), all)
        assertEquals(listOf(MusicAccessory.Output), visibleMusicAccessories(all, false))
        assertEquals(listOf(MusicAccessory.Output, MusicAccessory.Queue), visibleMusicAccessories(all, true))
        assertEquals(listOf(MusicAccessory.Queue), visibleMusicAccessories(setOf(MusicAccessory.Queue), true))
        assertTrue(visibleMusicAccessories(setOf(MusicAccessory.Queue), false).isEmpty())
        assertTrue(visibleMusicAccessories(emptySet(), true).isEmpty())
        assertEquals(224f, musicAccessoryHeight(328f, all.toList(), 1), 0f)
        assertEquals(356f, musicAccessoryHeight(180f, all.toList(), 1), 0f)
    }
}
