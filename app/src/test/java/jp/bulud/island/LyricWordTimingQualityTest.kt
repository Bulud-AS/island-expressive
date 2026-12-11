package jp.bulud.island

import org.junit.Assert.*
import org.junit.Test

class LyricWordTimingQualityTest {
    private val phrase = "One two and three four five six now"

    private fun row(at: Long, steps: List<Int> = listOf(0, 20, 45, 67, 92, 120, 145, 155)): LrcLine {
        val words = Regex("\\S+").findAll(phrase).zip(steps.asSequence()).map { (text, start) ->
            LyricWord(at + start, null, text.range.first, text.range.last + 1)
        }.toList()
        return LrcLine(at, phrase, at + steps.last() + 90L, words)
    }

    @Test fun centurylikeCompressedBlocksUseAnIndependentLineGrid() {
        val wordRows = (0..29).map { i ->
            if (i in 23..27) row(i * 3000L)
            else row(i * 3000L, listOf(0, 131, 281, 431, 550, 648, 820, 971))
        }
        val original = SyncedLyrics(wordRows)
        val baseline = SyncedLyrics(wordRows.map { LrcLine(it.timeMs + 50L, it.text) })
        assertTrue(LyricWordTimingQuality.widespread(original))
        val selected = LyricWordTimingQuality.sanitize(original, baseline)
        assertFalse(selected.hasWordTiming())
        assertEquals(69050L, selected.lines[23].timeMs)
        assertEquals(phrase, selected.lineAt(69100L))
    }

    @Test fun oneBadLineDoesNotDisableAllWordSyncAndFastPhrasesArePreserved() {
        val intelligiblyFast = row(0, listOf(0, 70, 148, 212, 290, 367, 446, 523))
        val broken = row(3000)
        val synced = SyncedLyrics(listOf(intelligiblyFast, broken))
        val safe = LyricWordTimingQuality.sanitize(synced)
        assertEquals(intelligiblyFast.words, safe.lines[0].words)
        assertTrue(safe.lines[1].words.isEmpty())
        assertEquals(phrase, safe.lineAt(3100))
    }

    @Test fun unusableAlternateLrcDoesNotReplaceTheSongText() {
        val wordRows = (0..5).map { row(it * 3000L) }
        val incompatible = SyncedLyrics(wordRows.map { LrcLine(it.timeMs, "Unrelated line") })
        val safe = LyricWordTimingQuality.sanitize(SyncedLyrics(wordRows), incompatible)
        assertFalse(safe.hasWordTiming())
        assertEquals(phrase, safe.lineAt(3000))
    }
}
