package jp.bulud.island

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LyricFollowAndCacheTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun anOverlappingWordIsStillActiveAfterTheShorterWordEnds() {
        val a = LyricWord(1000, 1600, 0, 2)
        val b = LyricWord(1200, 1300, 3, 5)
        val lines = SyncedLyrics(listOf(LrcLine(1000, "Ah Oh", 1650, listOf(a,b))))
        assertEquals(listOf(a,b), lines.frameAt(1200)?.activeWords)
        assertEquals(1300L, lines.nextCueAfter(1200))
        assertEquals(listOf(a), lines.frameAt(1300)?.activeWords)
        assertEquals(1600L, lines.nextCueAfter(1300))
        assertTrue(lines.frameAt(1600)!!.activeWords.isEmpty())
    }

    @Test fun overlappingRowsAlignTheirOwnWordsAndKeepTheTailOfTheLongerRow() {
        val a = LyricWord(1000, 1600, 0, 2)
        val b = LyricWord(1200, 1350, 0, 2)
        val lines = SyncedLyrics(listOf(LrcLine(1000, "Ah", 1650, listOf(a)), LrcLine(1200, "Oh", 1350, listOf(b))))
        assertEquals("Ah\nOh", lines.lineAt(1250))
        assertEquals(listOf(0,3), lines.frameAt(1250)?.activeWords?.map { it.startChar })
        assertEquals(1350L, lines.nextCueAfter(1250))
        assertEquals("Ah", lines.lineAt(1350))
        assertEquals(listOf(a), lines.frameAt(1350)?.activeWords)
    }

    @Test fun lrcOffsetMovesLineAndWordTogether() {
        val lrc = LrcParser.parse("[offset:+50]\n[00:10.00]<00:10.00>One <00:10.25>two")!!
        assertNull(lrc.lineAt(9949))
        assertEquals(9950L, lrc.frameAt(9950)?.activeWord?.startMs)
        assertEquals(10200L, lrc.nextCueAfter(9950))
    }

    @Test fun ignoresThePreviousTrackPositionWhileWaitingForNewPlaybackState() {
        val timeline = PlayerLyricTimeline<String>()
        val old = PlayerLyricSample(45_000, 5000, 1f, 180_000)
        assertEquals(45_000L, timeline.update("old", old, 5000)?.position)
        assertNull(timeline.update("new", old.copy(duration = 210_000), 5100))
        assertNull(timeline.update("new", old.copy(duration = 210_001), 5200))
        assertEquals(100L, timeline.update("new", PlayerLyricSample(50, 5200, 1f, 210_000), 5250)?.positionAt(5250))
    }

    @Test fun resumeAndSeekFollowThePlayerWithoutExtrapolatingStaleTimestamps() {
        val timeline = PlayerLyricTimeline<String>()
        val paused = PlayerLyricSample(4000, 1000, 0f, 180_000)
        assertEquals(4000L, timeline.update("track", paused, 6000)?.positionAt(8000))
        val resumed = timeline.update("track", paused.copy(speed = 1f), 8000)!!
        assertEquals(4100L, resumed.positionAt(8100))
        assertEquals(12_100L, timeline.update("track", PlayerLyricSample(12_000, 9000, 1f, 180_000), 9100)?.positionAt(9100))
    }

    @Test fun diskCacheSurvivesANewInstanceWithExactWordAndGapData() {
        val dir = folder.newFolder()
        val value = CachedLyrics(SyncedLyrics(listOf(
            LrcLine(1001, "Hello", 2000, listOf(LyricWord(1051, 1407, 0, 5))),
            LrcLine(2200, "", 2310),
        )), "Display title")
        assertTrue(LyricDiskCache(dir).write("provider/track/version", value))
        val reopened = LyricDiskCache(dir)
        assertEquals(value, reopened.read("provider/track/version"))
        assertNull(reopened.read("provider/track/different"))
        assertFalse(dir.listFiles()!!.single().name.contains("provider"))
    }

    @Test fun diskCacheEvictsOldEntriesAndDiscardsInvalidOrExpiredData() {
        val dir = folder.newFolder()
        var now = 10_000_000L
        val value = CachedLyrics(SyncedLyrics(listOf(LrcLine(1000, "Line"))), "")
        val cache = LyricDiskCache(dir, { now }, entryLimit = 1)
        assertTrue(cache.write("first", value))
        now += 1_000L
        assertTrue(cache.write("second", value))
        assertNull(cache.read("first"))
        assertEquals(value, cache.read("second"))
        dir.listFiles()!!.single().writeText("partial")
        assertNull(cache.read("second"))
        assertTrue(cache.write("third", value))
        now += 15L * 24 * 60 * 60 * 1000
        assertNull(cache.read("third"))
        assertTrue(dir.listFiles()!!.isEmpty())
    }
}
