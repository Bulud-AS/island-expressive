package jp.bulud.island

import org.junit.Assert.*
import org.junit.Test

class IslandPreviewTest {
    @Test fun coverLayoutRequiresOptInAndArtworkOrDemo() {
        val default = AlbumFrameOptions()
        assertFalse(default.useCover(hasArtwork = true, demo = false))
        assertFalse(default.useCover(hasArtwork = false, demo = true))
        val enabled = default.copy(coverBackground = true)
        assertFalse(enabled.useCover(hasArtwork = false, demo = false))
        assertTrue(enabled.useCover(hasArtwork = true, demo = false))
        assertTrue(enabled.useCover(hasArtwork = false, demo = true))
    }

    @Test fun previewsProjectTheOverlayWithoutReplacingLiveState() {
        val live = IslandState(
            playing = true,
            sourcePackage = "example.music",
            batteryLevel = 65,
            navigation = NavigationState(active = true, packageName = "example.maps"),
        )
        val charge = live.copy(preview = IslandPreview(charging = ChargingBanner(watts = 18.4))).forDisplay()
        assertNotNull(charge.chargingBanner)
        assertEquals("78%", charge.chargingBanner!!.text(charge.batteryLevel))
        assertEquals(78, charge.batteryLevel)
        assertFalse(charge.navigation.active)
        assertFalse(charge.playing)
        assertTrue(live.playing)
        assertTrue(live.navigation.active)
        assertEquals(65, live.batteryLevel)
        assertSame(live, live.forDisplay())
    }

    @Test fun supportsEveryNonemptyCombinationOfPreviewElements() {
        val live = IslandState(playing = true, chargingBanner = ChargingBanner(), sourcePackage = "example.music")
        val navigation = NavigationState(active = true, demo = true)
        val charging = ChargingBanner(watts = 18.4)
        val music = IslandPreview.Music()
        for (selection in 1..7) {
            val showMap = selection and 1 != 0
            val showMusic = selection and 2 != 0
            val showCharge = selection and 4 != 0
            val sample = IslandPreview(
                navigation = navigation.takeIf { showMap },
                music = music.takeIf { showMusic },
                charging = charging.takeIf { showCharge },
            )
            val displayed = live.copy(preview = sample).forDisplay()
            assertEquals(showMap, displayed.navigation.active)
            assertEquals(showMusic, displayed.playing)
            assertEquals(showCharge, displayed.chargingBanner != null)
        }
    }

    @Test fun chargingCanEndWithoutRemovingTheOtherPreviewElements() {
        val active = IslandPreview(
            navigation = NavigationState(active = true, demo = true),
            music = IslandPreview.Music(),
            charging = ChargingBanner(watts = 18.4),
        )
        val remaining = active.copy(charging = null).activeOrNull()
        assertEquals(active.music, remaining?.music)
        assertEquals(active.navigation, remaining?.navigation)
        assertNull(IslandPreview().activeOrNull())
    }

    @Test fun samplePlaybackTracksItsOwnPositionAndSpectrum() {
        val sample = IslandPreview.Music()
        val paused = IslandState(preview = IslandPreview(music = sample.toggle())).forDisplay()
        val playing = IslandState(preview = IslandPreview(music = sample.advance(100L))).forDisplay()
        assertFalse(paused.playing)
        assertEquals(IslandBus.zeroLevels, paused.levels)
        assertTrue(playing.playing)
        assertEquals(42_100L, playing.position)
        assertTrue(playing.levels.all { it in 0f..1f } && playing.levels.any { it > 0f })
        val ended = sample.seekTo(sample.duration).advance(100L)
        assertFalse(ended.playing)
        assertEquals(0L, ended.toggle().position)
    }

    @Test fun demoSkipsChangeTracksWithoutChangingPlaybackOrOutput() {
        val paused = IslandPreview.Music(playing = false, outputId = IslandPreview.Music.Headphones)
        val next = paused.skip(1)
        assertEquals("Signal", next.title)
        assertEquals(0L, next.position)
        assertFalse(next.playing)
        assertEquals(paused.outputId, next.outputId)
        assertEquals("Orbit", next.skip(-1).title)
        assertEquals("Afterglow", paused.skip(-1).title)
    }
}
