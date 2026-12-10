package jp.bulud.island

import android.content.Context
import android.content.SharedPreferences
import android.icu.text.Transliterator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.roundToLong

private val KanaRegex = Regex("""[\u3041-\u3096\u30A1-\u30FA\uFF66-\uFF9D]""")
private val HanRegex = Regex("""\p{IsHan}""")

internal data class LrcLine(
    val timeMs: Long,
    val text: String,
)

internal data class SyncedLyrics(
    val lines: List<LrcLine>,
) {
    fun containsKana(): Boolean = lines.any { KanaRegex.containsMatchIn(it.text) }

    fun containsJapaneseScript(): Boolean = containsKana() ||
        lines.any { HanRegex.containsMatchIn(it.text) }


    fun lineAt(positionMs: Long): String? {
        if (lines.isEmpty() || positionMs < lines.first().timeMs) return null
        var low = 0
        var high = lines.lastIndex
        var match = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (lines[mid].timeMs <= positionMs) {
                match = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        if (match < 0) return null
        return lines[match].text.takeIf { it.isNotBlank() }
    }
}

internal object LrcParser {
    private val TagRegex = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")

    fun parse(rawLrc: String?): SyncedLyrics? {
        if (rawLrc.isNullOrBlank()) return null
        val parsed = mutableListOf<LrcLine>()
        rawLrc.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach
            val matches = TagRegex.findAll(line).toList()
            if (matches.isEmpty()) return@forEach
            val lyric = line.substring(matches.last().range.last + 1).trim()
            for (m in matches) {
                val min = m.groupValues[1].toLongOrNull() ?: continue
                val sec = m.groupValues[2].toLongOrNull() ?: continue
                val fracRaw = m.groupValues[3]
                val ms = when (fracRaw.length) {
                    0 -> 0L
                    1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
                    2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
                    else -> fracRaw.take(3).toLongOrNull() ?: 0L
                }
                parsed += LrcLine(timeMs = (min * 60L + sec) * 1000L + ms, text = lyric)
            }
        }
        if (parsed.isEmpty()) return null
        return SyncedLyrics(parsed.sortedBy { it.timeMs })
    }
}

internal object LyricsPreferences {
    const val KEY_ENABLED = "lyrics_sync_enabled"
    private val mutable = MutableStateFlow(true)
    val enabled: StateFlow<Boolean> = mutable
    private var prefs: SharedPreferences? = null
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { shared, key ->
        if (key == null || key == KEY_ENABLED) {
            mutable.value = shared.getBoolean(KEY_ENABLED, true)
        }
    }

    fun bind(context: Context) {
        if (prefs != null) return
        val shared = context.applicationContext.getSharedPreferences("island", Context.MODE_PRIVATE)
        prefs = shared
        mutable.value = shared.getBoolean(KEY_ENABLED, true)
        shared.registerOnSharedPreferenceChangeListener(listener)
    }

    fun setEnabled(context: Context, value: Boolean) {
        context.applicationContext.getSharedPreferences("island", Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, value)
            .apply()
        mutable.value = value
    }
}

internal data class TrackLyricsState(
    val trackKey: String = "",
    val lyrics: SyncedLyrics? = null,
)

internal object LyricsRepository {
    private const val MaxCacheEntries = 48
    private const val TimeoutMs = 5_000
    private const val SameTrackDurationToleranceSec = 6L
    private const val TransliterationDurationToleranceSec = 4L
    private val cacheLock = Any()
    private val cache = object : LinkedHashMap<String, SyncedLyrics?>(MaxCacheEntries, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SyncedLyrics?>?): Boolean =
            size > MaxCacheEntries
    }

    private val currentMutable = MutableStateFlow(TrackLyricsState())
    val current: StateFlow<TrackLyricsState> = currentMutable

    // Verified title variants. Scope each alias to the artist to avoid matching covers.
    private val OriginalTitleAliases = mapOf(
        "nobodyknows" to mapOf("kokoroodoru" to "ココロオドル"),
    )

    private fun matchKey(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFKC).lowercase().filter(Char::isLetterOrDigit)

    private fun originalTitleAlias(title: String, artist: String): String? =
        OriginalTitleAliases[artistKey(artist)]?.get(matchKey(normalizeTrackTitle(title)))

    private val artistAliases = mapOf(
        "ノーバディノウズ" to "nobodyknows",
        "エメ" to "aimer",
    )
    private val latinName = Regex("""[\p{IsLatin}\p{M}0-9\p{Z}\p{Punct}]+""")
    private val kanaName = Regex("""[\u3041-\u3096\u30A1-\u30FA\u30FC\u30FB0-9\p{Z}\p{Punct}]+""")
    private var kanaToLatin: Transliterator? = null

    private fun artistKey(value: String): String {
        val key = matchKey(value)
        return artistAliases[key] ?: key
    }

    @Synchronized private fun romanizeKana(name: String): String? = runCatching {
        val engine = kanaToLatin ?: Transliterator.getInstance("Katakana-Latin").also { kanaToLatin = it }
        engine.transliterate(name)
    }.getOrNull()

    private fun latinKey(name: String): String =
        matchKey(Normalizer.normalize(name, Normalizer.Form.NFKD).replace(Regex("""\p{M}+"""), ""))

    internal fun artistMatches(
        expected: String,
        candidate: String,
        closeDuration: Boolean,
        romanize: (String) -> String? = ::romanizeKana,
    ): Boolean {
        val expectedKey = artistKey(expected)
        val candidateKey = artistKey(candidate)
        if (expectedKey.isEmpty() || candidateKey.isEmpty()) return false
        if (expectedKey == candidateKey) return true
        if (!closeDuration) return false
        val a = Normalizer.normalize(expected.trim(), Normalizer.Form.NFKC)
        val b = Normalizer.normalize(candidate.trim(), Normalizer.Form.NFKC)
        val (kana, latin) = when {
            kanaName.matches(a) && KanaRegex.containsMatchIn(a) && latinName.matches(b) -> a to b
            kanaName.matches(b) && KanaRegex.containsMatchIn(b) && latinName.matches(a) -> b to a
            else -> return false
        }
        val key = latinKey(latin)
        return key.length >= 4 && romanize(kana)?.let(::latinKey) == key
    }

    internal fun appleMusicDisplayTitle(title: String, alternateTitle: String, artist: String): String {
        if (KanaRegex.containsMatchIn(title) || HanRegex.containsMatchIn(title)) return title
        if (KanaRegex.containsMatchIn(alternateTitle) || HanRegex.containsMatchIn(alternateTitle)) return alternateTitle
        return originalTitleAlias(title, artist) ?: title
    }

    internal fun lyricSearchTitles(title: String, artist: String): List<String> {
        val normalized = normalizeTrackTitle(title)
        val alias = originalTitleAlias(normalized, artist)
        return listOfNotNull(alias, normalized).distinct()
    }

    internal fun matchesSearchResult(
        trackName: String,
        artistName: String,
        titles: List<String>,
        artist: String,
        closeDuration: Boolean = false,
    ): Boolean {
        val trackKey = matchKey(normalizeTrackTitle(trackName))
        return trackKey.isNotEmpty() && artistMatches(artist, artistName, closeDuration) &&
            titles.any { matchKey(it) == trackKey }
    }

    private fun expectsJapanese(title: String, artist: String): Boolean =
        KanaRegex.containsMatchIn(artist) || lyricSearchTitles(title, artist).any(KanaRegex::containsMatchIn)
    private val NoiseSuffixRegex = Regex(
        """\s*[\(\[【](?:official\s*(?:music\s*)?video|mv|lyric\s*video|audio|live|remaster(?:ed)?(?:\s*\d{4})?|feat\.?[^)\]】]*)[\)\]】]""",
        RegexOption.IGNORE_CASE,
    )
    private val DashRemasterRegex = Regex(
        """\s*-\s*(?:\d{4}\s*)?remaster(?:ed)?\b.*$""",
        RegexOption.IGNORE_CASE,
    )

    internal fun normalizeTrackTitle(raw: String): String {
        var s = raw.trim()
        s = NoiseSuffixRegex.replace(s, "")
        s = DashRemasterRegex.replace(s, "")
        return s.trim().ifBlank { raw.trim() }
    }

    internal fun buildTrackKey(title: String, artist: String, durationMs: Long): String =
        "${title.trim().lowercase()}|${artist.trim().lowercase()}|${(durationMs / 1000L).coerceAtLeast(0L)}"

    fun clearCurrent() {
        currentMutable.value = TrackLyricsState()
    }

    suspend fun loadForTrack(title: String, artist: String, durationMs: Long) {
        val cleanTitle = title.trim()
        val cleanArtist = artist.trim()
        if (cleanTitle.isBlank() || cleanArtist.isBlank()) {
            clearCurrent()
            return
        }
        val key = buildTrackKey(cleanTitle, cleanArtist, durationMs)
        val cached = synchronized(cacheLock) {
            if (cache.containsKey(key)) true to cache[key] else false to null
        }
        if (cached.first) {
            currentMutable.value = TrackLyricsState(trackKey = key, lyrics = cached.second)
            return
        }
        currentMutable.value = TrackLyricsState(trackKey = key, lyrics = null)
        val fetched = withContext(Dispatchers.IO) {
            fetchSyncedLyrics(cleanTitle, cleanArtist, durationMs)
        }
        synchronized(cacheLock) {
            cache[key] = fetched
        }
        if (currentMutable.value.trackKey == key) {
            currentMutable.value = TrackLyricsState(trackKey = key, lyrics = fetched)
        }
    }

    internal fun selectBestCandidate(
        candidates: List<Pair<SyncedLyrics, Long?>>,
        title: String,
        artist: String,
        durationSec: Long?,
    ): SyncedLyrics? {
        val expectsJapanese = expectsJapanese(title, artist)
        val withinDuration = if (durationSec != null && durationSec > 0L) {
            candidates.filter { (_, itemDur) ->
                itemDur == null || abs(itemDur - durationSec) <= SameTrackDurationToleranceSec
            }
        } else {
            candidates
        }
        val pool = withinDuration.ifEmpty { return null }
        val scored = pool.mapNotNull { (lyrics, itemDur) ->
            if (expectsJapanese && !lyrics.containsJapaneseScript()) return@mapNotNull null
            val hasKana = lyrics.containsKana()
            val durPenalty = if (durationSec != null && durationSec > 0L && itemDur != null) {
                abs(itemDur - durationSec)
            } else {
                2L
            }
            val score = (if (hasKana) 0L else 100L) + durPenalty
            score to lyrics
        }
        return scored.minByOrNull { it.first }?.second
    }

    internal fun findPreferredLyrics(
        title: String,
        artist: String,
        durationSec: Long?,
        exact: (String) -> Pair<SyncedLyrics, Long?>?,
        search: (String, List<String>) -> List<Pair<SyncedLyrics, Long?>>,
    ): SyncedLyrics? {
        val titles = lyricSearchTitles(title, artist)
        val candidates = mutableListOf<Pair<SyncedLyrics, Long?>>()
        fun best() = selectBestCandidate(candidates, title, artist, durationSec)
        val original = titles.last()
        if (titles.size > 1) {
            // Search the original-language title even when the player only gives a romanization.
            candidates += search(titles.first(), titles)
            best()?.takeIf { it.containsKana() }?.let { return it }
        }
        exact(original)?.let { candidates += it }
        best()?.takeIf { it.containsKana() }?.let { return it }
        // /get returns only one result. A Latin-script hit must not end the search.
        candidates += search(original, titles)
        return best()
    }

    private fun fetchSyncedLyrics(title: String, artist: String, durationMs: Long): SyncedLyrics? {
        val durationSec = if (durationMs > 0L) (durationMs / 1000.0).roundToLong() else null
        val encArtist = URLEncoder.encode(artist, "UTF-8")
        fun JSONObject.toCandidate(acceptedTitles: List<String>): Pair<SyncedLyrics, Long?>? {
            val duration = optDouble("duration", -1.0).takeIf { it.isFinite() && it > 0.0 }?.roundToLong()
            // Only exact/known artist aliases may use the wider window. A generic
            // cross-script transliteration must still fit within four seconds.
            val closeDuration = durationSec != null && duration != null &&
                abs(duration - durationSec) <= TransliterationDurationToleranceSec
            if (!matchesSearchResult(optString("trackName"), optString("artistName"), acceptedTitles, artist, closeDuration)) return null
            val lyrics = LrcParser.parse(optString("syncedLyrics")) ?: return null
            if (lyrics.lines.none { it.text.isNotBlank() }) return null
            return lyrics to duration
        }
        return findPreferredLyrics(
            title, artist, durationSec,
            exact = { queryTitle ->
                if (durationSec == null || durationSec <= 0L) null else {
                    val encTitle = URLEncoder.encode(queryTitle, "UTF-8")
                    requestJson("https://lrclib.net/api/get?track_name=$encTitle&artist_name=$encArtist&duration=$durationSec")
                        ?.let { runCatching { JSONObject(it) }.getOrNull()?.toCandidate(lyricSearchTitles(title, artist)) }
                }
            },
            search = { queryTitle, acceptedTitles ->
                val encTitle = URLEncoder.encode(queryTitle, "UTF-8")
                fun collect(query: String): List<Pair<SyncedLyrics, Long?>> {
                    val array = requestJson(query)?.let { runCatching { JSONArray(it) }.getOrNull() }
                        ?: return emptyList()
                    return (0 until array.length()).mapNotNull { array.optJSONObject(it)?.toCandidate(acceptedTitles) }
                }
                val base = "https://lrclib.net/api/search?track_name=$encTitle"
                val narrow = collect("$base&artist_name=$encArtist")
                if (selectBestCandidate(narrow, title, artist, durationSec)?.containsKana() == true) narrow
                else narrow + collect(base)
            },
        )
    }


    private fun requestJson(urlString: String): String? = runCatching {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TimeoutMs
            readTimeout = TimeoutMs
            setRequestProperty("User-Agent", "IslandExpressive/1.2 (https://github.com/Bulud-AS/island-expressive)")
            setRequestProperty("Accept", "application/json")
        }
        try {
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()
}
