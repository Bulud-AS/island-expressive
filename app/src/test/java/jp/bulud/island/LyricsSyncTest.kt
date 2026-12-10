package jp.bulud.island

import org.junit.Assert.*
import org.junit.Test

class LyricsSyncTest {
    @Test
    fun acceptsUpToSixSecondsForAnOtherwiseMatchedTrack() {
        assertEquals(kanaSample, LyricsRepository.selectBestCandidate(listOf(kanaSample to 258L), "Sample", "Artist", 252L))
        assertNull(LyricsRepository.selectBestCandidate(listOf(kanaSample to 259L), "Sample", "Artist", 252L))
    }

    @Test
    fun artistScriptFallbackRequiresAnExactTransliterationAndCloseTrackDuration() {
        val kana = "\u30DF\u30CA\u30C8"
        val romanize: (String) -> String? = { if (it == kana) "minato" else null }
        assertTrue(LyricsRepository.artistMatches(kana, "MINATO", true, romanize))
        assertTrue(LyricsRepository.artistMatches("MINATO", kana, true, romanize))
        assertFalse(LyricsRepository.artistMatches(kana, "MINATO", false, romanize))
        assertFalse(LyricsRepository.artistMatches(kana, "MINATO Band", true, romanize))
        assertTrue(LyricsRepository.artistMatches("Aimer", "\u30A8\u30E1", false))
        assertFalse(LyricsRepository.matchesSearchResult("Different Track", "\u30A8\u30E1", listOf("Expected Track"), "Aimer", true))
    }

    private val kanaSample = LrcParser.parse("[00:01.00] \u30AB\u30CA\u306E\u30C6\u30B9\u30C8")!!
    private val latinSample = LrcParser.parse("[00:01.00] Romanized sample")!!

    @Test
    fun looksUpOriginalKokoroOdoruTitleBeforeAcceptingRomanizedMetadata() {
        val queries = mutableListOf<String>()
        val found = LyricsRepository.findPreferredLyrics(
            "Kokoro Odoru", "nobodyknows+", 252,
            exact = { error("The matching Japanese result should end the search") },
            search = { query, _ -> queries += query; listOf(kanaSample to 252L) },
        )
        assertEquals(listOf("\u30B3\u30B3\u30ED\u30AA\u30C9\u30EB"), queries)
        assertEquals(kanaSample, found)
        assertFalse(LyricsRepository.matchesSearchResult("Kokoro Odoru", "Cover Artist", queries + "Kokoro Odoru", "nobodyknows+"))
        assertEquals(listOf("Kokoro Odoru"), LyricsRepository.lyricSearchTitles("Kokoro Odoru", "Cover Artist"))
    }

    @Test
    fun latinExactHitStillSearchesForJapaneseAndFiltersDuration() {
        val chosen = LyricsRepository.findPreferredLyrics(
            "Romanized Track", "Artist", 252,
            exact = { latinSample to 252L },
            search = { _, _ -> listOf(kanaSample to 251L) },
        )
        assertEquals(kanaSample, chosen)
        val differentVersion = LyricsRepository.findPreferredLyrics(
            "Romanized Track", "Artist", 252,
            exact = { latinSample to 252L },
            search = { _, _ -> listOf(kanaSample to 200L) },
        )
        assertEquals(latinSample, differentVersion)
    }

    @Test
    fun knownJapaneseTrackDoesNotShowLatinOnlyLyricsWhenJapaneseIsMissing() {
        val chosen = LyricsRepository.findPreferredLyrics(
            "Kokoro Odoru", "nobodyknows+", 252,
            exact = { latinSample to 252L },
            search = { _, _ -> emptyList() },
        )
        assertNull(chosen)
    }

    @Test
    fun appleMusicTitlePrefersNativeSpellingWithoutGuessingOtherSongs() {
        val japaneseTitle = "\u30B3\u30B3\u30ED\u30AA\u30C9\u30EB"
        assertEquals(japaneseTitle, LyricsRepository.appleMusicDisplayTitle("Kokoro Odoru", "", "nobodyknows+"))
        assertEquals(japaneseTitle, LyricsRepository.appleMusicDisplayTitle("Romanization", japaneseTitle, "Artist"))
        assertEquals(japaneseTitle, LyricsRepository.appleMusicDisplayTitle(japaneseTitle, "Kokoro Odoru", "nobodyknows+"))
        assertEquals("Kokoro Odoru", LyricsRepository.appleMusicDisplayTitle("Kokoro Odoru", "", "Cover Artist"))
        assertEquals("English Title", LyricsRepository.appleMusicDisplayTitle("English Title", "", "Artist"))
    }

    @Test
    fun parsesSyncedLrcAndResolvesLinesByPosition() {
        val raw = """
            [ti:Sample]
            [00:10.50] First line
            [00:15.250] Second line
            [00:20.00]
            [00:25.00] Third line
        """.trimIndent()
        val parsed = LrcParser.parse(raw)
        assertNotNull(parsed)
        assertNull(parsed!!.lineAt(5_000L))
        assertEquals("First line", parsed.lineAt(10_500L))
        assertEquals("First line", parsed.lineAt(14_999L))
        assertEquals("Second line", parsed.lineAt(15_250L))
        assertNull(parsed.lineAt(21_000L))
        assertEquals("Third line", parsed.lineAt(26_000L))
    }

    @Test
    fun normalizesCommonTitleNoiseForSearch() {
        assertEquals("Midnight City", LyricsRepository.normalizeTrackTitle("Midnight City (Official Video)"))
        assertEquals("Orbit", LyricsRepository.normalizeTrackTitle("Orbit - 2024 Remastered"))
        assertEquals("Signal", LyricsRepository.normalizeTrackTitle("Signal [MV]"))
    }

    @Test
    fun prefersKanaLyricsAndRejectsRomajiOnlyForJapaneseTracks() {
        val romaji = LrcParser.parse("[00:10.00] Yoru ni kakeru")!!
        val japanese = LrcParser.parse("[00:10.00] 夜に駆ける")!!

        val selected = LyricsRepository.selectBestCandidate(
            candidates = listOf(romaji to 260L, japanese to 261L),
            title = "夜に駆ける",
            artist = "YOASOBI",
            durationSec = 260L,
        )
        assertEquals(japanese, selected)

        val rejected = LyricsRepository.selectBestCandidate(
            candidates = listOf(romaji to 260L),
            title = "夜に駆ける",
            artist = "YOASOBI",
            durationSec = 260L,
        )
        assertNull(rejected)
    }
}
