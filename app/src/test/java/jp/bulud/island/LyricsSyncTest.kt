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
    fun matchesNearDurationCollaborationsAndReorderedCreditsWithoutAcceptingCovers() {
        val careless = listOf("Careless Whisper")
        assertTrue(LyricsRepository.matchesSearchResult(
            "Careless Whisper", "Wham And George Michael", careless, "George Michael", true,
        ))
        assertFalse(LyricsRepository.matchesSearchResult(
            "Careless Whisper", "Wham And George Michael", careless, "George Michael", false,
        ))
        assertFalse(LyricsRepository.matchesSearchResult(
            "Careless Whisper", "Seether", careless, "George Michael", true,
        ))
        assertTrue(LyricsRepository.artistMatches("Mariya Takeuchi", "Takeuchi Mariya", true))
        assertFalse(LyricsRepository.artistMatches("Group A & Artist", "Group B & Artist", true))
        assertEquals("Single Again", LyricsRepository.normalizeTrackTitle("Single Again (2022 Remaster)"))
        assertEquals("Nome", LyricsRepository.normalizeTrackTitle("Nome [2019 Remastered]"))
    }

    @Test
    fun triesAppleMusicAlternateMetadataBeforeOriginalLatinFallback() {
        val title = "\u30B5\u30F3\u30D7\u30EB"
        val queries = mutableListOf<String>()
        val found = LyricsRepository.findPreferredLyrics(
            "Sample", "Artist", 200L,
            exact = { error("The alternate title must be tried first") },
            search = { query, accepted ->
                queries += query
                assertTrue(LyricsRepository.matchesSearchResult(title, "Artist", accepted, "Artist", true))
                listOf(kanaSample to 201L)
            },
            alternateTitle = title,
        )
        assertEquals(listOf(title), queries)
        assertEquals(kanaSample, found)
    }

    @Test
    fun matchesMixedScriptBandCreditOnlyForTheSameTrackAndCloseDuration() {
        val artist = "S.O.S.\u30D0\u30F3\u30C9"
        val other = "ABC\u30D0\u30F3\u30C9"
        val titles = listOf("The Finest")
        assertEquals("S.O.S. Band", LyricsRepository.mixedArtistSearchName(artist))
        assertTrue(LyricsRepository.matchesSearchResult("The Finest", "The S.O.S. Band", titles, artist, true))
        assertFalse(LyricsRepository.matchesSearchResult("The Finest", "The S.O.S. Band", titles, artist, false))
        assertFalse(LyricsRepository.matchesSearchResult("Different Title", "The S.O.S. Band", titles, artist, true))
        assertFalse(LyricsRepository.matchesSearchResult("The Finest", "The S.O.S. Band", titles, other, true))
        assertEquals("ABC Orchestra", LyricsRepository.mixedArtistSearchName("ABC\u30AA\u30FC\u30B1\u30B9\u30C8\u30E9"))
    }

    @Test
    fun cuesSwitchOnAdjacentHundredthsWithoutOverlayPolling() {
        val lyrics = LrcParser.parse("[00:10.01] First\n[00:10.02] Second")!!
        val clock = LyricClock(position = 10_000L, sampledAt = 5_000L, speed = 1f)
        assertNull(lyrics.lineAt(clock.positionAt(5_009L)))
        assertEquals("First", lyrics.lineAt(clock.positionAt(5_010L)))
        assertEquals("Second", lyrics.lineAt(clock.positionAt(5_020L)))
        assertEquals(10_020L, lyrics.nextCueAfter(10_010L))
        assertEquals(10L, clock.waitUntil(10_020L, 5_010L))
        assertNull(clock.copy(speed = 0f).waitUntil(10_020L, 5_010L))
        assertEquals(5L, clock.copy(speed = 2f).waitUntil(10_020L, 5_005L))
    }

    @Test
    fun readsOfficialWordSyncedYamlEvenWithoutAnLrcBody() {
        val lyrics = LyricsfileParser.parse("""
            version: '1.0'
            lines:
            - text: 'Go now'
              start_ms: 4450
              end_ms: 6900
              words:
              - text: 'Go '
                start_ms: 4450
                end_ms: 4719
              - text: 'now'
                start_ms: 4800
        """.trimIndent())!!
        assertTrue(lyrics.hasWordTiming())
        assertEquals("Go now", lyrics.lineAt(4450))
        assertEquals(LyricWord(4450, 4719, 0, 2), lyrics.frameAt(4450)?.activeWord)
        assertNull(lyrics.frameAt(4719)?.activeWord)
        assertEquals(4800L, lyrics.nextCueAfter(4719))
        assertEquals("now", lyrics.frameAt(4800)?.let { it.text.substring(it.activeWord!!.startChar, it.activeWord.endChar) })
        assertEquals("Go now", lyrics.lineAt(6900))
        assertNull(lyrics.frameAt(6900)?.activeWord)
        assertEquals("Go now", lyrics.lineAt(15_000L))
        assertNull(LyricsfileParser.parse("version: '1.0'\nplain: only"))
    }

    @Test
    fun keepsPreviousTextUnlessAnExplicitTimedBlankIsActive() {
        val timed = LyricsfileParser.parse("""
            version: '1.0'
            lines:
            - text: 'Before the break'
              start_ms: 1000
              end_ms: 2000
            - text: ''
              start_ms: 6500
              end_ms: 8100
            - start_ms: 8500
            - text: 'After the break'
              start_ms: 9000
        """.trimIndent())!!
        assertNull(timed.lineAt(999))
        assertEquals("Before the break", timed.lineAt(2000))
        assertEquals("Before the break", timed.lineAt(6499))
        assertNull(timed.lineAt(6500))
        assertEquals(8100L, timed.nextCueAfter(6500))
        assertEquals("Before the break", timed.lineAt(8100))
        assertEquals("Before the break", timed.lineAt(8500))
        assertEquals("After the break", timed.lineAt(9000))
    }

    @Test
    fun handlesEnhancedLrcWithoutDisplayingTimingMarkup() {
        val lyrics = LrcParser.parse("[00:10.01]<00:10.01>One <00:10.03>two")!!
        assertEquals("One two", lyrics.lineAt(10_010))
        assertEquals(10_030L, lyrics.nextCueAfter(10_010))
        assertEquals(4, lyrics.frameAt(10_030)?.activeWord?.startChar)
        assertTrue(LrcParser.parse("<00:01.00>Hello")!!.hasWordTiming())
    }

    @Test
    fun ranksMatchingEditAndRejectsUnrelatedPerformersAndRecordings() {
        val sos = LyricTrackRequest("Just Be Good to Me", "S.O.S.\u30D0\u30F3\u30C9", 515_001, "", "On the Rise")
        val same = LyricsRepository.candidatePoints(sos, "Just Be Good to Me", "The S.O.S. Band", "On the Rise", 515.0)
        val variant = LyricsRepository.candidatePoints(sos, "Just Be Good To Me", "S.O.S. Band", "", 521.0)
        assertNotNull(variant)
        assertTrue(same!! > variant!!)
        assertNull(LyricsRepository.candidatePoints(sos, "Just Be Good to Me", "Different Artist", "On the Rise", 515.0))
        assertNull(LyricsRepository.candidatePoints(sos, "Just Be Good to Me (Live)", "The S.O.S. Band", "", 515.0))
        assertNull(LyricsRepository.candidatePoints(sos, "Just Be Good to Me", "The S.O.S. Band", "", 280.0))
        val okGo = LyricTrackRequest("Obsession", "\u30AA\u30FC\u30B1\u30FC\u30FB\u30B4\u30FC", 188_000, "")
        assertNotNull(LyricsRepository.candidatePoints(okGo, "Obsession", "OK Go", "", 187.0))
        assertNull(LyricsRepository.candidatePoints(okGo, "Obsession", "OK Go", "", 226.0))

        val localized = LyricTrackRequest(
            "\u30A4\u30FC\u30F4\u30F3\u30FB\u30DB\u30A8\u30F3\u30FB\u30E6\u30FC\u30FB\u30B9\u30EA\u30FC\u30D7",
            "S.O.S.\u30D0\u30F3\u30C9", 248_759, "",
            "\u30B5\u30F3\u30BA\u30FB\u30AA\u30D6\u30FB\u30BF\u30A4\u30E0+4",
        )
        assertNotNull(LyricsRepository.candidatePoints(localized, "Even When You Sleep", "The S.O.S. Band", "Sands of Time", 249.0))
        assertNull(LyricsRepository.candidatePoints(localized, "Even When You Sleep", "The S.O.S. Band", "Live In Amsterdam", 286.9))
    }

    @Test
    fun matchesBilingualTitleAndMeaningfulPartialCreditsWithoutChoosingTheWrongVersion() {
        val track = LyricTrackRequest("Honmayade Nandeyanen Shirankedo", "MONAKI", 211_952, "")
        val bilingual = "\u307B\u3093\u307E\u3084\u3067\u2606\u306A\u3093\u3067\u3084\u306D\u3093\u2606\u3057\u3089\u3093\u3051\u3069 - Honmayade Nandeyanen Shirankedo"
        val exact = LyricsRepository.candidatePoints(track, bilingual, "MONAKI", "", 212.0)
        val shortTitle = LyricsRepository.candidatePoints(track.copy(title = "Honmayade"), bilingual, "MONAKI", "", 212.0)
        assertNotNull(shortTitle)
        assertTrue(exact!! > shortTitle!!)
        assertNull(LyricsRepository.candidatePoints(track, bilingual, "MONAKI", "", 231.0))
        assertNull(LyricsRepository.candidatePoints(track, bilingual, "Other Artist", "", 212.0))
        assertNull(LyricsRepository.candidatePoints(track, "$bilingual (Medley)", "MONAKI", "", 212.0))
        val partialArtist = LyricTrackRequest("After the rain", "Example Band", 150_000, "")
        assertNotNull(LyricsRepository.candidatePoints(partialArtist, "After the rain", "The Example Band Collective", "", 150.0))
        assertNull(LyricsRepository.candidatePoints(partialArtist, "After the rain", "The Example Band Collective", "", 155.0))
        assertNull(LyricsRepository.candidatePoints(partialArtist, "After the rain", "The Other Band Collective", "", 150.0))
    }

    @Test
    fun findsSpacedRomajiAndPreservesArtistScopedJapaneseTitles() {
        assertEquals("genki wo dashite", LyricsRepository.romanTitleQueries("Genkiwodashite").first())
        assertTrue(LyricsRepository.romanTitleQueries("YoruNiKakeru").contains("Yoru Ni Kakeru"))
        assertEquals("元気を出して", LyricsRepository.appleMusicDisplayTitle("Genkiwodashite", "", "Mariya Takeuchi"))
        assertEquals("Genkiwodashite", LyricsRepository.appleMusicDisplayTitle("Genkiwodashite", "", "Other Artist"))
        val request = LyricTrackRequest("Genkiwodashite", "Mariya Takeuchi", 285_093, "", appleMusic = true)
        assertNotNull(LyricsRepository.candidatePoints(request, "Genki wo Dashite", "Mariya Takeuchi", "", 285.0))
        assertNull(LyricsRepository.candidatePoints(request, "Genki wo Dashite", "Other Artist", "", 285.0))
    }

    @Test
    fun matchesHiraganaReadingWithoutGuessingUnrelatedEnglishWords() {
        val transliterate = { value: String -> if (value == "とうきょう") "tōkyō" else null }
        assertTrue(LyricsRepository.kanaTitleRomanMatch("Toukyou", "とうきょう", transliterate))
        assertFalse(LyricsRepository.kanaTitleRomanMatch("Take me home", "とうきょう", transliterate))
    }

    @Test
    fun publicCatalogIdDoesNotTrustUnknownHostsOrAlbumIdentifiers() {
        assertEquals("123456789", LyricsRepository.appleCatalogSongId("123456789"))
        assertEquals("123456789", LyricsRepository.appleCatalogSongId("", "https://music.apple.com/jp/album/name/987654321?i=123456789"))
        assertNull(LyricsRepository.appleCatalogSongId("", "https://music.apple.com/jp/album/name/987654321"))
        assertNull(LyricsRepository.appleCatalogSongId("", "https://music.apple.com.example.jp/jp/song/name/123456789"))
        assertNull(LyricsRepository.appleCatalogSongId("private:123456789"))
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

    @Test
    fun quickHitRequiresAnEquivalentArtistTitleAndDuration() {
        val req = LyricTrackRequest("Honmayade Nandeyanen Shirankedo", "MONAKI", 211_952, "")
        assertTrue(LyricsRepository.isConfidentLyricHit(req, req.title, "Monaki", 212.0))
        assertFalse(LyricsRepository.isConfidentLyricHit(req, "Honmayade", "MONAKI", 212.0))
        assertFalse(LyricsRepository.isConfidentLyricHit(req, req.title, "Another artist", 212.0))
        assertFalse(LyricsRepository.isConfidentLyricHit(req, req.title, "MONAKI", 230.0))
        assertFalse(LyricsRepository.isConfidentLyricHit(req, req.title, "MONAKI", null))
    }

    @Test
    fun keepsStablePlaybackAnchorThroughSmallMetadataJitterButFollowsRealJumps() {
        val anchor = LyricClock(10_000L, 5_000L, 1f)
        val ahead = LyricClock(10_558L, 5_500L, 1f)
        val seek = LyricClock(12_000L, 5_600L, 1f)
        val paused = LyricClock(10_700L, 5_700L, 0f)
        assertEquals(anchor, anchor.reconcile(ahead, 5_550L))
        assertEquals(seek, anchor.reconcile(seek, 5_600L))
        assertEquals(paused, anchor.reconcile(paused, 5_700L))
        assertEquals(10L, anchor.waitUntil(10_560L, 5_550L))
    }

    @Test
    fun resumesWordTransitionsAfterAnExplicitBoundedBlank() {
        val word = LyricWord(10_020L, 10_090L, 0, 4)
        val cues = SyncedLyrics(listOf(LrcLine(10_000L, "Test", 10_110L, listOf(word)),
            LrcLine(10_010L, "", 10_015L)))
        assertNull(cues.frameAt(10_014L))
        assertEquals(10_015L, cues.nextCueAfter(10_014L))
        assertEquals(10_020L, cues.nextCueAfter(10_015L))
        assertEquals(word, cues.frameAt(10_020L)?.activeWord)
    }
}
