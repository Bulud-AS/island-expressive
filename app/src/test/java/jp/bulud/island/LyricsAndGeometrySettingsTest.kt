package jp.bulud.island

import java.io.DataOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LyricsAndGeometrySettingsTest {
    @Test fun entranceFitsVisiblePartOfCutoutAndTarget() {
        assertEquals(96, entranceDiameter(96, 112, 120, 400))
        assertEquals(72, entranceDiameter(96, 72, 120, 400))
        assertEquals(50, entranceDiameter(96, 112, 50, 400))
        assertEquals(1, entranceDiameter(96, -1, 50, 400))
    }

    @Test fun newMotionAndShapeOptionsAreOptIn() {
        assertFalse(IslandMotionOptions().hasAnyOverride)
        assertTrue(IslandMotionOptions(separateHeight = true).hasAnyOverride)
        assertTrue(IslandMotionOptions(perspective = true).hasAnyOverride)
        assertFalse(resolveIslandRoundness(75f, null, null).continuous)
        assertEquals(130f, islandPanelRadius(1000f, 600f, 130f, 100f), 0f)
        assertEquals(65f, islandPanelRadius(1000f, 600f, 130f, 50f), 0f)
    }

    @get:Rule val folder = TemporaryFolder()

    @Test fun lineModeUsesIndependentLineTimestampsAndNeverSchedulesWords() {
        val words = SyncedLyrics(listOf(LrcLine(1200, "One two", 4000,
            listOf(LyricWord(1200, 1500, 0, 3), LyricWord(1900, 2300, 4, 7)))))
        val lines = SyncedLyrics(listOf(LrcLine(1100, "One two"), LrcLine(4100, "Next")))
        val state = TrackLyricsState(lyrics = words, lineLyrics = lines)
        assertSame(lines, state.forMode(LyricSyncMode.Line))
        assertSame(words, state.forMode(LyricSyncMode.Word))
        assertEquals(4100L, lines.nextCueAfter(1200, highlightWords = false))
        assertEquals(1500L, words.nextCueAfter(1200, highlightWords = true))
        assertEquals(4000L, words.nextCueAfter(1200, highlightWords = false))
        assertTrue(words.frameAt(1200, highlightWords = false)!!.activeWords.isEmpty())
        assertEquals("word", LyricSyncMode.Word.key)
        assertEquals(LyricSyncMode.Line, LyricSyncMode.fromKey(null))
        assertEquals(LyricSyncMode.Line, LyricSyncMode.fromKey("unknown"))
    }

    @Test fun bothTimelinesSurviveCacheRestart() {
        val words = SyncedLyrics(listOf(LrcLine(1600, "Test", 2000, listOf(LyricWord(1600, 1975, 0, 4)))))
        val lines = SyncedLyrics(listOf(LrcLine(1450, "Test")))
        val dir = folder.newFolder()
        val value = CachedLyrics(words, "Title", lines)
        assertTrue(LyricDiskCache(dir).write("key", value))
        assertEquals(value, LyricDiskCache(dir).read("key"))
    }

    @Test fun legacyCacheRemainsReadableWithoutInventingSecondTimeline() {
        val dir = folder.newFolder()
        val now = 12_000_000L
        val cache = LyricDiskCache(dir, { now })
        val lines = SyncedLyrics(listOf(LrcLine(1450, "Test")))
        assertTrue(cache.write("key", CachedLyrics(lines, "Title")))
        DataOutputStream(dir.listFiles()!!.single().outputStream()).use {
            it.writeInt(0x494C5901)
            it.writeLong(now)
            it.writeUTF("Title")
            it.writeInt(1)
            it.writeLong(1450)
            it.writeLong(-1)
            it.writeUTF("Test")
            it.writeInt(0)
        }
        assertEquals(CachedLyrics(lines, "Title", needsModeRefresh = true), cache.read("key"))
    }

    @Test fun roundnessMigratesAndInterpolatesWithoutCouplingTheStates() {
        assertEquals(IslandRoundness(64f, 64f), resolveIslandRoundness(64f, null, null))
        val compactOnly = resolveIslandRoundness(64f, 10f, null)
        assertEquals(10f, compactOnly.compact, 0.001f)
        assertEquals(64f, compactOnly.expanded, 0.001f)
        val both = resolveIslandRoundness(64f, 10f, 110f)
        assertEquals(10f, both.atExpansion(0f), 0.001f)
        assertEquals(60f, both.atExpansion(.5f), 0.001f)
        assertEquals(110f, both.atExpansion(1f), 0.001f)
    }
}
