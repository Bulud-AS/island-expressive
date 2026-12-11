package jp.bulud.island

import android.content.Context
import android.content.SharedPreferences
import android.icu.text.Transliterator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToLong

private val KanaRegex = Regex("""[\u3041-\u3096\u30A1-\u30FA\uFF66-\uFF9D]""")
private val HanRegex = Regex("""\p{IsHan}""")

internal data class LyricWord(val startMs: Long, val endMs: Long?, val startChar: Int, val endChar: Int)
internal data class LyricFrame(val text: String, val activeWords: List<LyricWord> = emptyList()) {
    val activeWord: LyricWord? = activeWords.lastOrNull()
}
internal data class LrcLine(val timeMs: Long, val text: String, val endMs: Long? = null, val words: List<LyricWord> = emptyList())

internal data class SyncedLyrics(
    val lines: List<LrcLine>,
) {
    fun containsKana(): Boolean = lines.any { KanaRegex.containsMatchIn(it.text) }

    fun containsJapaneseScript(): Boolean = containsKana() ||
        lines.any { HanRegex.containsMatchIn(it.text) }


    private fun nextIndex(positionMs: Long): Int {
        var low = 0
        var high = lines.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (lines[mid].timeMs <= positionMs) low = mid + 1 else high = mid
        }
        return low
    }

    fun hasWordTiming(): Boolean = lines.any { it.words.isNotEmpty() }

    // Explicit overlapping rows (duets, backing vocals) may outlive a later row.
    private val furthestEnd = LongArray(lines.size).also { ends ->
        var end = -1L
        lines.forEachIndexed { index, line ->
            if (line.text.isNotBlank()) end = maxOf(end, line.endMs ?: -1L)
            ends[index] = end
        }
    }

    private fun visibleLines(positionMs: Long, next: Int): List<LrcLine> {
        var index = next - 1
        var fallback: LrcLine? = null
        val active = ArrayList<LrcLine>(3)
        while (index >= 0) {
            val line = lines[index]
            if (line.text.isBlank()) {
                val blankIsActive = line.endMs?.let { positionMs < it } ?: (index == next - 1)
                if (blankIsActive) {
                    val lastLine = fallback ?: return listOf(line)
                    return active.asReversed().ifEmpty { listOf(lastLine) }
                }
            } else {
                if (fallback == null) fallback = line
                val currentGroup = line.timeMs == fallback.timeMs
                if (line.endMs?.let { positionMs < it } ?: currentGroup) {
                    active.add(line)
                    if (active.size == 3) break
                }
            }
            index--
            if (fallback != null && index >= 0 && lines[index].timeMs != fallback.timeMs && furthestEnd[index] <= positionMs) break
        }
        return if (active.isEmpty()) listOfNotNull(fallback) else active.asReversed()
    }

    private fun wordEnd(line: LrcLine, index: Int): Long? =
        line.words[index].endMs ?: (index + 1 until line.words.size).firstNotNullOfOrNull {
            line.words[it].startMs.takeIf { start -> start > line.words[index].startMs }
        } ?: line.endMs

    private fun activeWords(line: LrcLine, positionMs: Long): List<LyricWord> {
        if (line.endMs?.let { positionMs >= it } == true) return emptyList()
        val words = ArrayList<LyricWord>(2)
        for ((i, word) in line.words.withIndex()) {
            if (word.startMs > positionMs) break
            if (wordEnd(line, i)?.let { positionMs < it } != false) words.add(word)
        }
        return words
    }

    fun frameAt(positionMs: Long, highlightWords: Boolean = true): LyricFrame? {
        val visible = visibleLines(positionMs, nextIndex(positionMs)).filter { it.text.isNotBlank() }
        if (visible.isEmpty()) return null
        val active = mutableListOf<LyricWord>()
        val text = buildString {
            for (line in visible) {
                if (isNotEmpty()) append('\n')
                val offset = length
                append(line.text)
                if (highlightWords) activeWords(line, positionMs).forEach {
                    active.add(if (offset == 0) it else it.copy(startChar = it.startChar + offset, endChar = it.endChar + offset))
                }
            }
        }
        return LyricFrame(text, active)
    }

    fun lineAt(positionMs: Long): String? = frameAt(positionMs)?.text

    fun nextCueAfter(positionMs: Long, highlightWords: Boolean = true): Long? {
        val next = nextIndex(positionMs)
        var nearest = lines.getOrNull(next)?.timeMs
        fun consider(time: Long?) {
            if (time != null && time > positionMs && (nearest?.let { time < it } != false)) nearest = time
        }
        for (line in visibleLines(positionMs, next)) {
            consider(line.endMs)
            if (!highlightWords || line.text.isBlank() || line.endMs?.let { positionMs >= it } == true) continue
            for ((i, word) in line.words.withIndex()) {
                if (word.startMs > positionMs) {
                    consider(word.startMs)
                    break
                }
                consider(wordEnd(line, i))
            }
        }
        return nearest
    }
}

/**
 * Some converted word-level files pin a whole sung phrase to a burst of tiny timestamps.
 * That is different from one short syllable, intentional overlap, or a fast rap phrase.
 * Never invent the missing timing by stretching words. Keep the lyric text and use line
 * timing (from the same record when available) if the word grid is not trustworthy.
 */
internal object LyricWordTimingQuality {
    private fun collapsed(line: LrcLine): Boolean {
        val words = line.words.filter { word ->
            word.startChar >= 0 && word.endChar <= line.text.length &&
                word.startChar < word.endChar &&
                (word.startChar until word.endChar).any { line.text[it].isLetterOrDigit() }
        }
        if (words.size < 4) return false
        val gaps = words.zipWithNext { a, b -> b.startMs - a.startMs }
        val span = words.last().startMs - words.first().startMs
        return span < (words.size - 1) * 74L &&
            gaps.count { it < 75L } * 3 >= gaps.size * 2 &&
            gaps.count { it <= 58L } * 2 >= gaps.size
    }

    fun widespread(lyrics: SyncedLyrics): Boolean {
        var timed = 0
        var bad = 0
        for (line in lyrics.lines) {
            if (line.words.size < 4) continue
            timed++
            if (collapsed(line)) bad++
        }
        return bad >= 4 && bad * 8 >= timed
    }

    fun sanitize(lyrics: SyncedLyrics, lineFallback: SyncedLyrics? = null): SyncedLyrics {
        if (!lyrics.hasWordTiming()) return lyrics
        if (widespread(lyrics)) {
            val baseline = lineFallback?.takeIf { comparable(lyrics, it) } ?: lyrics
            return SyncedLyrics(baseline.lines.map { it.copy(words = emptyList()) })
        }
        var changed = false
        val clean = lyrics.lines.map {
            if (!collapsed(it)) it else it.copy(words = emptyList()).also { changed = true }
        }
        return if (changed) SyncedLyrics(clean) else lyrics
    }

    fun comparable(words: SyncedLyrics, lines: SyncedLyrics): Boolean {
        val wordsEnd = words.lines.lastOrNull { it.text.isNotBlank() }?.timeMs ?: return false
        val linesEnd = lines.lines.lastOrNull { it.text.isNotBlank() }?.timeMs ?: return false
        if (abs(wordsEnd - linesEnd) > 12_000L) return false
        fun key(value: String) = value.lowercase().filter(Char::isLetterOrDigit)
        val keys = lines.lines.map { key(it.text) }.filter(String::isNotBlank).toHashSet()
        val nonBlank = words.lines.filter { it.text.isNotBlank() }
        return nonBlank.isNotEmpty() && nonBlank.count { key(it.text) in keys } * 2 >= nonBlank.size
    }
}

// Anchor to the player's monotonic timestamp, not the slower overlay refresh.
data class LyricClock(val position: Long, val sampledAt: Long, val speed: Float, val duration: Long = 0L) {
    fun positionAt(now: Long): Long = SessionSelection.position(
        position, sampledAt, now, speed, speed > 0f, duration,
    )

    fun waitUntil(cueMs: Long, now: Long): Long? {
        if (sampledAt <= 0 || !speed.isFinite() || speed <= 0f || (duration > 0 && cueMs > duration)) return null
        return ceil((cueMs - positionAt(now)) / speed.toDouble()).toLong().coerceAtLeast(1L)
    }

    // Small corrections can be media-player reporting jitter. Keep the clock anchored to a
    // single continuous timeline until it genuinely jumps, pauses, or changes speed.
    internal fun reconcile(next: LyricClock, now: Long): LyricClock =
        if (speed > 0f && next.speed == speed && duration == next.duration && sampledAt in 1..now && next.sampledAt in 1..now &&
            abs(positionAt(now) - next.positionAt(now)) <= 80L
        ) this else next

}

internal data class PlayerLyricSample(val position: Long, val updated: Long, val speed: Float, val duration: Long)

internal class PlayerLyricTimeline<T> {
    private var track: T? = null
    private var last: PlayerLyricSample? = null
    private var clock: LyricClock? = null
    private var blocked: PlayerLyricSample? = null

    private fun PlayerLyricSample.sameAnchorAs(other: PlayerLyricSample?) =
        other != null && position == other.position && updated == other.updated && speed == other.speed

    fun update(key: T?, sample: PlayerLyricSample?, now: Long): LyricClock? {
        val previous = last
        val previousClock = clock
        val changed = track != key
        track = key
        last = sample
        if (sample == null || key == null) {
            clock = null
            return null
        }
        if (changed) {
            // MediaSession may deliver new metadata before its new playback position.
            // Reuse an already-arrived zero/reset, but never reuse the old song's mid-track timestamp.
            blocked = sample.takeIf { it.sameAnchorAs(previous) && (previousClock?.positionAt(now) ?: it.position) > 2_500L }
            clock = null
        }
        if (sample.sameAnchorAs(blocked)) return null
        blocked = null
        if (!changed && sample == previous && previousClock != null) return previousClock
        val realTimestamp = sample.updated.takeIf {
            it in 1..now && !(previous?.speed == 0f && sample.speed > 0f && it <= previous.updated)
        }
        val next = LyricClock(sample.position, realTimestamp ?: now, sample.speed, sample.duration)
        return (if (changed) next else previousClock?.reconcile(next, now) ?: next).also { clock = it }
    }
}

internal object LyricsfileParser {
    private const val Limit = 512_000
    fun parse(raw: String?): SyncedLyrics? {
        if (raw.isNullOrBlank() || raw.length > Limit) return null
        return runCatching {
            val safe = LoaderOptions().apply {
                codePointLimit = Limit
                nestingDepthLimit = 20
                maxAliasesForCollections = 0
                isAllowDuplicateKeys = false
            }
            val root = Yaml(SafeConstructor(safe)).load<Any?>(raw) as? Map<*, *> ?: return null
            val rows = root["lines"] as? List<*> ?: return null
            val lines = rows.take(1_500).mapNotNull { value ->
                val row = value as? Map<*, *> ?: return@mapNotNull null
                val start = time(row["start_ms"]) ?: return@mapNotNull null
                val end = time(row["end_ms"])?.takeIf { it > start }
                val text = row["text"]?.toString() ?: return@mapNotNull null
                var index = 0
                val words = (row["words"] as? List<*>).orEmpty().take(500).mapNotNull word@{ word ->
                    val data = word as? Map<*, *> ?: return@word null
                    val valueText = data["text"]?.toString()?.trim()?.takeIf { it.isNotBlank() } ?: return@word null
                    val wordStart = time(data["start_ms"])?.takeIf { it >= start && (end == null || it < end) } ?: return@word null
                    val wordEnd = time(data["end_ms"])?.takeIf { it > wordStart }?.let { if (end != null) minOf(it, end) else it }
                    val from = text.indexOf(valueText, startIndex = index)
                    if (from < 0) return@word null
                    index = from + valueText.length
                    LyricWord(wordStart, wordEnd, from, index)
                }.sortedBy { it.startMs }
                LrcLine(start, text, end, words)
            }.sortedBy { it.timeMs }
            lines.takeIf { it.any { line -> line.text.isNotBlank() } }?.let(::SyncedLyrics)
        }.getOrNull()
    }

    private fun time(value: Any?): Long? = (value as? Number)?.toLong()?.takeIf { it in 0L..86_400_000L }
}

internal object LrcParser {
    private val TagRegex = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")

    private val Offset = Regex("""\[offset:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)

    private val WordTag = Regex("""<(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?>""")

    private fun time(match: MatchResult): Long {
        val ms = match.groupValues[3].padEnd(3, '0').toLongOrNull() ?: 0L
        return (match.groupValues[1].toLong() * 60L + match.groupValues[2].toLong()) * 1000L + ms
    }

    private fun lineWithWords(startMs: Long, raw: String): LrcLine {
        val tags = WordTag.findAll(raw).toList()
        if (tags.isEmpty()) return LrcLine(startMs, raw.trim())
        val text = StringBuilder(raw.substring(0, tags.first().range.first))
        val words = mutableListOf<LyricWord>()
        tags.forEachIndexed { i, tag ->
            val next = tags.getOrNull(i + 1)
            val segment = raw.substring(tag.range.last + 1, next?.range?.first ?: raw.length)
            val start = time(tag)
            val from = text.length
            text.append(segment)
            if (segment.isNotBlank()) words += LyricWord(start, next?.let(::time)?.takeIf { it > start }, from, text.length)
        }
        return LrcLine(startMs, text.toString(), words = words.sortedBy { it.startMs })
    }

    fun parse(rawLrc: String?): SyncedLyrics? {
        if (rawLrc.isNullOrBlank()) return null
        val parsed = mutableListOf<LrcLine>()
        rawLrc.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach
            val matches = TagRegex.findAll(line).toList()
            if (matches.isEmpty()) {
                WordTag.find(line)?.takeIf { it.range.first == 0 }?.let { parsed += lineWithWords(time(it), line) }
            } else {
                val lyric = line.substring(matches.last().range.last + 1).trim()
                matches.forEach { parsed += lineWithWords(time(it), lyric) }
            }
        }
        if (parsed.isEmpty()) return null
        val offset = Offset.findAll(rawLrc).lastOrNull()?.groupValues?.get(1)?.toLongOrNull()
            ?.coerceIn(-60_000L, 60_000L) ?: 0L
        // A positive LRC offset advances both line and word timestamps.
        fun shift(time: Long): Long = (time - offset).coerceAtLeast(0L)
        val shifted = if (offset == 0L) parsed else parsed.map { line ->
            line.copy(timeMs = shift(line.timeMs), endMs = line.endMs?.let(::shift),
                words = line.words.map { it.copy(startMs = shift(it.startMs), endMs = it.endMs?.let(::shift)) })
        }
        return SyncedLyrics(shifted.sortedBy { it.timeMs })
    }
}

internal enum class LyricSyncMode(val key: String) {
    Line("line"), Word("word");

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key } ?: Line
    }
}

internal object LyricsPreferences {
    const val KEY_ENABLED = "lyrics_sync_enabled"
    private const val KEY_MODE = "lyrics_sync_mode"
    private val modeMutable = MutableStateFlow(LyricSyncMode.Line)
    val mode: StateFlow<LyricSyncMode> = modeMutable
    private val mutable = MutableStateFlow(true)
    val enabled: StateFlow<Boolean> = mutable
    private var prefs: SharedPreferences? = null
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { shared, key ->
        if (key == null || key == KEY_ENABLED) {
            mutable.value = shared.getBoolean(KEY_ENABLED, true)
        }
        if (key == null || key == KEY_MODE) modeMutable.value = LyricSyncMode.fromKey(shared.getString(KEY_MODE, null))
    }

    fun bind(context: Context) {
        if (prefs != null) return
        val shared = context.applicationContext.getSharedPreferences("island", Context.MODE_PRIVATE)
        prefs = shared
        mutable.value = shared.getBoolean(KEY_ENABLED, true)
        modeMutable.value = LyricSyncMode.fromKey(shared.getString(KEY_MODE, null))
        shared.registerOnSharedPreferenceChangeListener(listener)
    }

    fun setMode(context: Context, value: LyricSyncMode) {
        context.applicationContext.getSharedPreferences("island", Context.MODE_PRIVATE)
            .edit().putString(KEY_MODE, value.key).apply()
        modeMutable.value = value
    }

    fun setEnabled(context: Context, value: Boolean) {
        context.applicationContext.getSharedPreferences("island", Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, value)
            .apply()
        mutable.value = value
    }
}

internal data class LyricTrackRequest(
    val title: String, val artist: String, val duration: Long, val alternateTitle: String, val album: String = "",
    val appleMusic: Boolean = false, val appleCatalogId: String? = null, val sourcePackage: String = "",
)

internal fun IslandState.lyricsRequest(): LyricTrackRequest? =
    if (local || title.isBlank() || (artist.isBlank() && albumTitle.isBlank())) null
    else LyricTrackRequest(title, artist, duration, lyricAlternateTitle, albumTitle,
        sourcePackage == MusicListener.AppleMusicPackage, appleCatalogId, sourcePackage)

internal fun LyricTrackRequest.identity(): String = listOf(
    sourcePackage, title, artist, (duration.coerceAtLeast(0L) / 1000L).toString(), album, appleCatalogId.orEmpty(),
).joinToString("") {
    val normalized = Normalizer.normalize(it.trim(), Normalizer.Form.NFKC).lowercase()
    "${normalized.length}:$normalized"
}

internal data class TrackLyricsState(
    val trackKey: String = "",
    val lyrics: SyncedLyrics? = null,
    val localizedTitle: String = "",
    val loadMs: Long? = null,
    val source: String = "none",
    val lineLyrics: SyncedLyrics? = null,
) {
    fun forMode(mode: LyricSyncMode) = if (mode == LyricSyncMode.Line) lineLyrics ?: lyrics else lyrics
}

internal object LyricsRepository {
    private var disk: LyricDiskCache? = null

    fun bind(context: Context) {
        if (disk == null) disk = LyricDiskCache(java.io.File(context.applicationContext.cacheDir, "lyrics-v1"))
    }

    private data class LyricLookup(val lyrics: SyncedLyrics?, val localizedTitle: String, val lineLyrics: SyncedLyrics? = null)
    private const val MaxCacheEntries = 48
    private const val TimeoutMs = 3_000
    private const val SameTrackDurationToleranceSec = 6L
    private const val TransliterationDurationToleranceSec = 4L
    private val cacheLock = Any()
    private val cache = object : LinkedHashMap<String, LyricLookup>(MaxCacheEntries, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LyricLookup>?): Boolean =
            size > MaxCacheEntries
    }

    private val currentMutable = MutableStateFlow(TrackLyricsState())
    val current: StateFlow<TrackLyricsState> = currentMutable

    // Verified title variants. Scope each alias to the artist to avoid matching covers.
    private val OriginalTitleAliases = mapOf(
        "nobodyknows" to mapOf("kokoroodoru" to "ココロオドル"),
        "mariyatakeuchi" to mapOf("genkiwodashite" to "元気を出して"),
    )

    private fun matchKey(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFKC).lowercase().filter(Char::isLetterOrDigit)

    private fun originalTitleAlias(title: String, artist: String): String? =
        OriginalTitleAliases[artistKey(artist)]?.get(matchKey(normalizeTrackTitle(title)))

    private val verifiedArtistNames = mapOf(
        "竹内まりや" to "Mariya Takeuchi",
        "\u30AA\u30FC\u30B1\u30FC\u30B4\u30FC" to "OK Go",
        "sos\u30D0\u30F3\u30C9" to "S.O.S. Band",
    )
    private val artistAliases = mapOf(
        "ノーバディノウズ" to "nobodyknows",
        "エメ" to "aimer",
    )
    private val latinName = Regex("""[\p{IsLatin}\p{M}0-9\p{Z}\p{Punct}]+""")
    private val kanaName = Regex("""[\u3041-\u3096\u30A1-\u30FA\u30FC\u30FB0-9\p{Z}\p{Punct}]+""")
    private var kanaToLatin: Transliterator? = null
    private var latinToHiragana: Transliterator? = null

    internal fun hasJapaneseTitle(value: String): Boolean =
        KanaRegex.containsMatchIn(value) || HanRegex.containsMatchIn(value)

    internal fun romanTitleQueries(title: String): List<String> {
        val clean = title.trim()
        if (clean.length !in 6..70 || !latinName.matches(clean) || !LatinLetter.containsMatchIn(clean)) return emptyList()
        val spaced = clean.replace(Regex("""(?<=[a-z])(?=[A-Z])"""), " ")
        val queries = mutableListOf<String>()
        if (spaced != clean) queries += spaced
        val lower = clean.lowercase()
        if (lower.all { it in 'a'..'z' }) {
            for (particle in listOf("wo", "no", "ni", "wa", "ga", "to", "mo", "de")) {
                var i = lower.indexOf(particle, 3)
                while (i >= 3 && i + particle.length <= lower.length - 3) {
                    queries += lower.substring(0, i) + " " + particle + " " + lower.substring(i + particle.length)
                    i = lower.indexOf(particle, i + 1)
                }
            }
        }
        return queries.distinct().take(3)
    }

    @Synchronized private fun romanToKana(name: String): String? = runCatching {
        val engine = latinToHiragana ?: Transliterator.getInstance("Latin-Hiragana").also { latinToHiragana = it }
        engine.transliterate(name.lowercase()).takeIf {
            KanaRegex.containsMatchIn(it) && !LatinLetter.containsMatchIn(it)
        }
    }.getOrNull()

    internal fun kanaTitleRomanMatch(
        a: String, b: String, transliterate: (String) -> String? = ::romanizeKana,
    ): Boolean {
        val (kana, latin) = when {
            kanaName.matches(a) && KanaRegex.containsMatchIn(a) && latinName.matches(b) -> a to b
            kanaName.matches(b) && KanaRegex.containsMatchIn(b) && latinName.matches(a) -> b to a
            else -> return false
        }
        fun normalize(name: String) = latinKey(name)
            .replace("shi", "si").replace("chi", "ti").replace("tsu", "tu")
            .replace("ji", "zi").replace("fu", "hu").replace("ou", "o").replace("oo", "o").replace("uu", "u")
        val key = normalize(latin)
        return key.length >= 5 && transliterate(kana)?.let(::normalize) == key
    }

    private val PublicAppleId = Regex("""[0-9]{6,16}""")
    internal fun appleCatalogSongId(mediaId: String, mediaUri: String = ""): String? {
        PublicAppleId.matchEntire(mediaId.trim())?.let { return it.value }
        for (value in listOf(mediaId, mediaUri)) {
            val uri = runCatching { URI(value) }.getOrNull() ?: continue
            if (!"https".equals(uri.scheme, true) ||
                !("music.apple.com".equals(uri.host, true) || "itunes.apple.com".equals(uri.host, true)) ||
                uri.userInfo != null || (uri.port != -1 && uri.port != 443)
            ) continue
            val path = uri.path.orEmpty().split('/').filter(String::isNotBlank)
            if (!path.any { it == "album" || it == "song" }) continue
            val id = uri.rawQuery.orEmpty().split('&').firstOrNull { it.startsWith("i=") }?.substring(2)
            if (id != null && PublicAppleId.matches(id)) return id
            if ("song" in path) path.lastOrNull()?.takeIf(PublicAppleId::matches)?.let { return it }
        }
        return null
    }

    private data class CatalogTitle(val title: String, val checkedAtNs: Long)
    private val appleTitles = LinkedHashMap<String, CatalogTitle>(32, 0.75f, true)

    private fun catalogJapaneseTitle(request: LyricTrackRequest): String {
        val id = request.appleCatalogId ?: return ""
        if (!request.appleMusic || !PublicAppleId.matches(id) || request.duration <= 0L ||
            hasJapaneseTitle(request.title) || hasJapaneseTitle(request.alternateTitle) ||
            originalTitleAlias(request.title, request.artist) != null
        ) return ""
        val cacheId = "$id:${request.duration / 1000}"
        val prior = synchronized(cacheLock) { appleTitles[cacheId] }
        if (prior != null && (prior.title.isNotEmpty() || System.nanoTime() - prior.checkedAtNs < 300_000_000_000L)) return prior.title
        // Only Apple's public song ID is sent to Apple; never a player token or credentials.
        val raw = requestJson("https://itunes.apple.com/lookup?id=$id&country=JP&entity=song", 2500)
        val results = raw?.let { runCatching { JSONObject(it).optJSONArray("results") }.getOrNull() }
        var title = ""
        if (results != null) for (n in 0 until results.length().coerceAtMost(16)) {
            val item = results.optJSONObject(n) ?: continue
            val time = item.optLong("trackTimeMillis", -1L)
            if (item.optString("trackId") != id || item.optString("kind") != "song" ||
                time <= 0L || abs(time - request.duration) > 5_000L) continue
            title = item.optString("trackName").trim().takeIf(::hasJapaneseTitle).orEmpty()
            if (title.isNotBlank()) break
        }
        synchronized(cacheLock) {
            appleTitles[cacheId] = CatalogTitle(title, System.nanoTime())
            if (appleTitles.size > MaxCacheEntries) appleTitles.remove(appleTitles.keys.first())
        }
        return title
    }

    private fun artistKey(value: String): String {
        val key = matchKey(value)
        return verifiedArtistNames[key]?.let(::matchKey) ?: artistAliases[key] ?: key
    }

    @Synchronized private fun romanizeKana(name: String): String? = runCatching {
        val engine = kanaToLatin ?: Transliterator.getInstance("Hiragana-Katakana; Katakana-Latin").also { kanaToLatin = it }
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
        if (mixedArtistMatches(expected, candidate)) return true
        // Allow reordered Latin credits and a single exact credited performer within a collaboration.
        // Do not use substring matching or treat two different groups as the same artist.
        val aCredits = artistCredits(expected)
        val bCredits = artistCredits(candidate)
        if (aCredits.size > 1 && bCredits.size > 1) return aCredits == bCredits
        if (aCredits.size != bCredits.size &&
            (aCredits.size == 1 || bCredits.size == 1) &&
            aCredits.intersect(bCredits).any { it.length >= 5 }
        ) return true
        val a = Normalizer.normalize(expected.trim(), Normalizer.Form.NFKC)
        val b = Normalizer.normalize(candidate.trim(), Normalizer.Form.NFKC)
        if (latinName.matches(a) && latinName.matches(b)) {
            if (latinKey(a) == latinKey(b)) return true
            val aWords = latinWords(a)
            val bWords = latinWords(b)
            if (aWords.size >= 2 && aWords == bWords) return true
        }
        val (kana, latin) = when {
            kanaName.matches(a) && KanaRegex.containsMatchIn(a) && latinName.matches(b) -> a to b
            kanaName.matches(b) && KanaRegex.containsMatchIn(b) && latinName.matches(a) -> b to a
            else -> return false
        }
        val key = latinKey(latin)
        return key.length >= 4 && romanize(kana)?.let(::latinKey) == key
    }

    private val CreditSeparator = Regex("""\s+(?:feat\.?|ft\.?|featuring|with|and|x|&)\s+|\s*[;,、＆&]\s*""", RegexOption.IGNORE_CASE)
    private fun artistCredits(name: String): Set<String> =
        CreditSeparator.split(Normalizer.normalize(name, Normalizer.Form.NFKC))
            .map(::artistKey).filter(String::isNotEmpty).toSet()
    private val LatinLetter = Regex("""\p{IsLatin}""")
    private val LeadingThe = Regex("""^the\s+""", RegexOption.IGNORE_CASE)
    private val MixedCreditTerms = mapOf(
        "\u30AA\u30FC\u30B1\u30B9\u30C8\u30E9" to "Orchestra",
        "\u30AB\u30EB\u30C6\u30C3\u30C8" to "Quartet",
        "\u30D0\u30F3\u30C9" to "Band",
        "\u30C8\u30EA\u30AA" to "Trio",
        "\u30C7\u30E5\u30AA" to "Duo",
    )

    // Keep the distinctive part of the credit intact, translating only common ensemble terms.
    // No relaxed comparison unless at least one side is actually a mixed-script credit.
    internal fun mixedArtistSearchName(name: String): String? {
        val input = Normalizer.normalize(name.trim(), Normalizer.Form.NFKC)
        if (!LatinLetter.containsMatchIn(input) || !KanaRegex.containsMatchIn(input)) return null
        var rewritten = input
        MixedCreditTerms.forEach { (local, latin) -> rewritten = rewritten.replace(local, " $latin ") }
        val output = rewritten.trim().replace(Regex("""\s+"""), " ")
        return output.takeIf { it != input && latinName.matches(it) }
    }

    private fun mixedArtistMatches(expected: String, candidate: String): Boolean {
        val a = mixedArtistSearchName(expected)
        val b = mixedArtistSearchName(candidate)
        if (a == null && b == null) return false
        val key = latinKey(LeadingThe.replace(a ?: expected.trim(), ""))
        return key.length >= 5 && key == latinKey(LeadingThe.replace(b ?: candidate.trim(), ""))
    }

    private fun latinWords(name: String): List<String> =
        Regex("""\p{IsLatin}[\p{IsLatin}\p{M}]*""").findAll(name).map { latinKey(it.value) }.sorted().toList()

    internal fun appleMusicDisplayTitle(title: String, alternateTitle: String, artist: String): String {
        if (KanaRegex.containsMatchIn(title) || HanRegex.containsMatchIn(title)) return title
        if (KanaRegex.containsMatchIn(alternateTitle) || HanRegex.containsMatchIn(alternateTitle)) return alternateTitle
        return originalTitleAlias(title, artist) ?: title
    }

    internal fun lyricSearchTitles(title: String, artist: String, alternateTitle: String = ""): List<String> {
        val normalized = normalizeTrackTitle(title)
        val alternate = normalizeTrackTitle(alternateTitle).takeIf { it.isNotBlank() }
        val alias = originalTitleAlias(normalized, artist)
        val foreign = LocalizedForeignTitles[artistKey(artist)]?.get(matchKey(normalized))
        return listOfNotNull(alias, foreign, alternate, normalized).distinctBy(::matchKey)
            .let { titles -> if (titles.lastOrNull() == normalized) titles
                else titles.filterNot { matchKey(it) == matchKey(normalized) } + normalized }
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

    private val HiraganaRegex = Regex("""[\u3041-\u3096]""")
    private val LocalizedForeignTitles = mapOf(
        "sosband" to mapOf(
            "\u30A4\u30FC\u30F4\u30F3\u30DB\u30A8\u30F3\u30E6\u30FC\u30B9\u30EA\u30FC\u30D7" to "Even When You Sleep",
        ),
    )
    private val LocalizedAlbums = mapOf(
        "sosband" to mapOf("\u30B5\u30F3\u30BA\u30AA\u30D6\u30BF\u30A4\u30E0" to "Sands of Time"),
    )
    private val BonusEdition = Regex("""\s*\+\s*\d+\s*$""")
    private fun normalizedAlbum(name: String, artist: String): String {
        val clean = BonusEdition.replace(name.trim(), "")
        return LocalizedAlbums[artistKey(artist)]?.get(matchKey(clean)) ?: clean
    }

    private fun expectsJapanese(title: String, artist: String): Boolean {
        val variants = lyricSearchTitles(title, artist)
        return variants.any { HiraganaRegex.containsMatchIn(it) || HanRegex.containsMatchIn(it) } ||
            variants.any { variant ->
                OriginalTitleAliases[artistKey(artist)]?.values?.any { matchKey(it) == matchKey(variant) } == true
            }
    }
    private val NoiseSuffixRegex = Regex(
        """\s*[\(\[【](?:official\s*(?:music\s*)?video|mv|lyric\s*video|audio|live|(?:\d{4}\s+)?remaster(?:ed)?(?:\s*\d{4})?|feat\.?[^)\]】]*)[\)\]】]""",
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

    fun clearCurrent() {
        currentMutable.value = TrackLyricsState()
    }

    suspend fun loadForTrack(request: LyricTrackRequest) {
        val key = request.identity()
        val started = System.nanoTime()
        fun elapsed() = (System.nanoTime() - started) / 1_000_000L
        val cached = synchronized(cacheLock) { cache[key] }
        if (cached != null) {
            currentMutable.value = TrackLyricsState(key, cached.lyrics, cached.localizedTitle, elapsed(), "memory", cached.lineLyrics)
            return
        }
        if (currentMutable.value.trackKey != key) currentMutable.value = TrackLyricsState(trackKey = key)
        val store = disk
        val persisted = withContext(Dispatchers.IO) { store?.read(key) }
        if (persisted != null) {
            val clean = LyricWordTimingQuality.sanitize(persisted.lyrics)
            val recheck = LyricWordTimingQuality.widespread(persisted.lyrics) ||
                (persisted.needsModeRefresh && persisted.lyrics.hasWordTiming())
            if (!recheck) synchronized(cacheLock) { cache[key] = LyricLookup(clean, persisted.localizedTitle, persisted.lineLyrics) }
            currentMutable.value = TrackLyricsState(key, clean, persisted.localizedTitle, elapsed(), "disk", persisted.lineLyrics)
            // Previously cached word files may predate the quality check. Show safe line
            // timing immediately, then refresh the same record to obtain its corroborating LRC.
            if (!recheck) return
        }
        fun show(fetched: LyricLookup) {
            val previous = currentMutable.value
            if (previous.trackKey != key) return
            val found = fetched.lyrics
            if (found != null) synchronized(cacheLock) { cache[key] = fetched }
            if (found != null || fetched.localizedTitle.isNotBlank()) {
                currentMutable.value = TrackLyricsState(
                    key, found ?: previous.lyrics, fetched.localizedTitle.ifBlank { previous.localizedTitle },
                    previous.loadMs ?: found?.let { elapsed() }, "network",
                    if (found != null) fetched.lineLyrics else previous.lineLyrics,
                )
            }
        }
        var fetched = withContext(Dispatchers.IO) { fetchSyncedLyrics(request) }
        show(fetched)
        if (fetched.lyrics == null) {
            // A short network outage must not hide lyrics until the next start.
            delay(4_000L)
            fetched = withContext(Dispatchers.IO) { fetchSyncedLyrics(request) }
            show(fetched)
        }
        val synced = fetched.lyrics ?: return
        // Save after immediately publishing the result. Do not put writes on the main thread.
        withContext(Dispatchers.IO) { store?.write(key, CachedLyrics(synced, fetched.localizedTitle, fetched.lineLyrics)) }
        if (request.appleMusic) {
            val catalog = withContext(Dispatchers.IO) { catalogJapaneseTitle(request) }
            if (catalog.isNotBlank() && catalog != fetched.localizedTitle) {
                show(fetched.copy(localizedTitle = catalog))
                withContext(Dispatchers.IO) { store?.write(key, CachedLyrics(synced, catalog, fetched.lineLyrics)) }
            }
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
        alternateTitle: String = "",
    ): SyncedLyrics? {
        val titles = lyricSearchTitles(title, artist, alternateTitle)
        val candidates = mutableListOf<Pair<SyncedLyrics, Long?>>()
        fun best() = selectBestCandidate(candidates, title, artist, durationSec)
        val original = titles.last()
        for (alternate in titles.dropLast(1)) {
            // Search alternate metadata, e.g. a Japanese display title alongside a romanization.
            candidates += search(alternate, titles)
            best()?.takeIf { it.containsKana() }?.let { return it }
        }
        exact(original)?.let { candidates += it }
        best()?.takeIf { it.containsKana() }?.let { return it }
        // /get returns only one result. A Latin-script hit must not end the search.
        candidates += search(original, titles)
        return best()
    }

    private data class SearchHit(val data: JSONObject, val points: Int)
    private val EditionMarker = Regex("""\b(live|acoustic|remix|demo|instrumental|karaoke|medley|mashup|cover|tribute)\b""", RegexOption.IGNORE_CASE)
    private val AlternateTitleSeparator = Regex("""\s+[-–—/|]\s+|[【】〈〉《》（）()]""")
    private val TitleStemSeparator = Regex("""[☆★・●]|\s+[-–—/|]\s+""")
    private val NameWord = Regex("""[\p{L}\p{N}][\p{L}\p{N}\p{M}]*""")

    private fun shareTitleScripts(a: String, b: String): Boolean {
        val aJapanese = KanaRegex.containsMatchIn(a) || HanRegex.containsMatchIn(a)
        val bJapanese = KanaRegex.containsMatchIn(b) || HanRegex.containsMatchIn(b)
        return aJapanese == bJapanese
    }

    private fun separatedTitleParts(value: String): List<String> {
        val parts = AlternateTitleSeparator.split(value).map(String::trim).filter(String::isNotBlank)
        // Do not split ordinary subtitles or medleys: only treat differently scripted parts as title aliases.
        return if (parts.any { a -> parts.any { b -> !shareTitleScripts(a, b) } }) parts else emptyList()
    }

    private fun titleForms(value: String): List<String> =
        (listOf(value, normalizeTrackTitle(value)) + separatedTitleParts(value)).distinctBy(::matchKey)

    private fun wordKeys(value: String): List<String> =
        NameWord.findAll(Normalizer.normalize(value, Normalizer.Form.NFKC))
            .map { latinKey(it.value) }.filter(String::isNotBlank).toList()

    private fun containedTitle(left: String, right: String): Boolean {
        if (!shareTitleScripts(left, right)) return false
        val a = matchKey(left)
        val b = matchKey(right)
        val (short, long) = if (a.length <= b.length) a to b else b to a
        if (short == long) return false
        val japanese = (KanaRegex.containsMatchIn(left) || HanRegex.containsMatchIn(left))
        if (japanese) return short.length >= 5 && long.startsWith(short)
        val (shortWords, longWords) = if (a.length <= b.length) wordKeys(left) to wordKeys(right)
            else wordKeys(right) to wordKeys(left)
        if (short.length < 8 || shortWords.isEmpty() || shortWords.size >= longWords.size) return false
        return longWords.windowed(shortWords.size).any { it == shortWords }
    }

    private fun containedArtist(expected: String, candidate: String): Boolean {
        val a = wordKeys(LeadingThe.replace(expected.trim(), ""))
        val b = wordKeys(LeadingThe.replace(candidate.trim(), ""))
        val (short, long) = if (a.size <= b.size) a to b else b to a
        if (short.size < 2 || short.size >= long.size || short.sumOf(String::length) < 8) return false
        return long.windowed(short.size).any { it == short }
    }

    private fun withinEdits(a: String, b: String, limit: Int): Boolean {
        if (abs(a.length - b.length) > limit || a.length > 200 || b.length > 200) return false
        var previous = IntArray(b.length + 1) { it }
        for (i in a.indices) {
            val row = IntArray(b.length + 1)
            row[0] = i + 1
            for (j in b.indices) {
                row[j + 1] = minOf(row[j] + 1, previous[j + 1] + 1, previous[j] + if (a[i] == b[j]) 0 else 1)
            }
            if (row.min() > limit) return false
            previous = row
        }
        return previous.last() <= limit
    }

    private fun phoneticTitleMatch(left: String, right: String, albumMatches: Boolean): Boolean {
        val (kana, latin) = when {
            kanaName.matches(left) && KanaRegex.containsMatchIn(left) && latinName.matches(right) -> left to right
            kanaName.matches(right) && KanaRegex.containsMatchIn(right) && latinName.matches(left) -> right to left
            else -> return false
        }
        fun skeleton(text: String) = latinKey(text).replace('l', 'r').replace('v', 'b')
            .replace(Regex("[aeiouw]"), "").replace(Regex("""(.)\1+"""), "$1")
        val a = skeleton(romanizeKana(kana) ?: return false)
        val b = skeleton(latin)
        val minLength = if (albumMatches) 5 else 7
        return minOf(a.length, b.length) >= minLength && withinEdits(a, b, if (albumMatches) 2 else 1)
    }

    internal fun candidatePoints(
        request: LyricTrackRequest, candidateTitle: String, candidateArtist: String,
        candidateAlbum: String, candidateDuration: Double?,
    ): Int? {
        val titleVariants = lyricSearchTitles(request.title, request.artist, request.alternateTitle)
            .flatMap(::titleForms)
        val titles = titleVariants.map(::matchKey)
        val candidateForms = titleForms(candidateTitle)
        val title = matchKey(normalizeTrackTitle(candidateTitle))
        if (title.isBlank()) return null
        val titleExact = candidateForms.any { matchKey(it) in titles }
        val delta = candidateDuration?.takeIf { it.isFinite() && it > 0 }
            ?.let { if (request.duration > 0) abs(it - request.duration / 1000.0) else null }
        val albumExact = request.album.isNotBlank() &&
            matchKey(normalizedAlbum(request.album, request.artist)) == matchKey(normalizedAlbum(candidateAlbum, request.artist))
        val artistExact = request.artist.isNotBlank() && artistKey(request.artist) == artistKey(candidateArtist)
        val mixedExact = mixedArtistMatches(request.artist, candidateArtist)
        val close = delta != null && delta <= 5.0
        val artistEquivalent = artistExact || mixedExact || artistMatches(request.artist, candidateArtist, close) ||
            (request.artist.isNotBlank() && candidateArtist.isNotBlank() && close &&
                latinName.matches(request.artist.trim()) && latinName.matches(candidateArtist.trim()) &&
                latinKey(LeadingThe.replace(request.artist.trim(), "")) == latinKey(LeadingThe.replace(candidateArtist.trim(), "")))
        // Album+track+time can rescue missing artist metadata, but never override a known different artist.
        val missingArtistUsable = (request.artist.isBlank() || candidateArtist.isBlank()) && albumExact &&
            delta != null && delta <= 2.0 && titleExact
        val artistPartial = delta != null && delta <= 2.5 && containedArtist(request.artist, candidateArtist)
        val titlePartial = delta != null && delta <= 2.5 &&
            titleVariants.any { a -> candidateForms.any { b -> containedTitle(a, b) } }
        val canUseBothPartial = artistPartial && titlePartial && albumExact && delta != null && delta <= 1.0
        if (!artistEquivalent && !missingArtistUsable && !(artistPartial && titleExact) && !canUseBothPartial) return null
        val likelyLocalized = (artistExact || mixedExact) && delta != null && delta <= 3.0 &&
            titleVariants.any { a -> candidateForms.any { b -> kanaTitleRomanMatch(a, b) || phoneticTitleMatch(a, b, albumExact) } }
        val canUseTitlePartial = titlePartial && (artistEquivalent || canUseBothPartial)
        if (!titleExact && !likelyLocalized && !canUseTitlePartial && (!(artistExact || mixedExact) || !close ||
                titles.none { it.length >= 7 && withinEdits(it, title, if (it.length >= 14) 2 else 1) })) return null
        val expectedEdition = EditionMarker.find(request.title)?.value?.lowercase()
        val candidateEdition = EditionMarker.find(candidateTitle)?.value?.lowercase()
        if (expectedEdition != candidateEdition && (expectedEdition != null || candidateEdition != null) &&
            (!albumExact || delta == null || delta > 2.0)) return null
        val tolerance = when {
            (artistExact || mixedExact) && titleExact && albumExact -> 14.0
            (artistExact || mixedExact) && titleExact -> 8.0
            else -> 5.0
        }
        if (delta != null && delta > tolerance) return null
        return (if (titleExact) 60 else if (canUseTitlePartial) 49 else 43) +
            (if (artistExact) 44 else if (mixedExact) 42 else if (artistEquivalent) 33 else if (artistPartial) 25 else 22) +
            (if (albumExact) 13 else 0) - (delta?.times(3)?.roundToLong()?.toInt() ?: 6)
    }

    internal fun isConfidentLyricHit(
        request: LyricTrackRequest, track: String, artist: String, durationSec: Double?,
    ): Boolean {
        if (request.duration <= 0L || durationSec == null || abs(durationSec - request.duration / 1000.0) > 3.0) return false
        val names = lyricSearchTitles(request.title, request.artist, request.alternateTitle).flatMap(::titleForms)
        val artistMatches = artistKey(request.artist).isNotBlank() && (artistKey(request.artist) == artistKey(artist) ||
            mixedArtistSearchName(request.artist)?.let { artistKey(it) == artistKey(artist) } == true)
        return artistMatches && titleForms(track).any { candidate ->
            names.any { matchKey(it) == matchKey(candidate) }
        }
    }

    private suspend fun fetchSyncedLyrics(input: LyricTrackRequest): LyricLookup {
        var catalogTitle = ""
        var request = input
        val titles = lyricSearchTitles(input.title, input.artist, input.alternateTitle)
        val artist = request.artist
        val queryArtist = verifiedArtistNames[matchKey(artist)] ?: mixedArtistSearchName(artist) ?: artist
        val base = "https://lrclib.net/api"
        val hits = linkedMapOf<String, SearchHit>()
        val queries = HashSet<String>()
        val parsed = HashMap<JSONObject, Pair<SyncedLyrics, SyncedLyrics?>?>()
        fun hasSync() = hits.values.any { it.data.optBoolean("hasWordSync") || it.data.optString("syncedLyrics").contains('[') }
        fun localized(winner: LyricLookup?) = LyricLookup(
            winner?.lyrics,
            if (request.appleMusic) catalogTitle.ifBlank {
                originalTitleAlias(request.title, artist) ?: winner?.localizedTitle.orEmpty()
            } else "",
            winner?.lineLyrics,
        )
        fun best(confidentOnly: Boolean = false): LyricLookup? {
            val nativeScript = expectsJapanese(request.title, artist) || hasJapaneseTitle(catalogTitle)
            return hits.values.asSequence().filter { hit ->
                val data = hit.data
                !confidentOnly || isConfidentLyricHit(request, data.optString("trackName"), data.optString("artistName"),
                    data.optDouble("duration", -1.0).takeIf { it > 0 })
            }.sortedByDescending { it.points + if (it.data.optBoolean("hasWordSync")) 8 else 0 }
                .take(24).mapNotNull { hit ->
                    val data = hit.data
                    val timing = if (parsed.containsKey(data)) parsed[data] else {
                        val lrc = data.optString("syncedLyrics", "")
                        val yaml = data.optString("lyricsfile", "")
                        val lineLyrics = LrcParser.parse(lrc)
                        val decoded = if (data.optBoolean("hasWordSync") || lineLyrics == null) {
                            LyricsfileParser.parse(yaml) ?: lineLyrics
                        } else lineLyrics
                        decoded?.let {
                            val sanitized = LyricWordTimingQuality.sanitize(it, lineLyrics)
                            val alternate = lineLyrics?.takeIf { lines ->
                                lines != sanitized && (!nativeScript || lines.containsJapaneseScript()) &&
                                    LyricWordTimingQuality.comparable(sanitized, lines)
                            }
                            sanitized to alternate
                        }.also { parsed[data] = it }
                    } ?: return@mapNotNull null
                    val (lyrics, alternate) = timing
                    if (lyrics.lines.none { it.text.isNotBlank() } ||
                        (nativeScript && !lyrics.containsJapaneseScript())) return@mapNotNull null
                    val quality = (if (lyrics.hasWordTiming()) 8 else 0) + (if (lyrics.containsKana()) 16 else 0)
                    val native = titleForms(data.optString("trackName")).lastOrNull(::hasJapaneseTitle).orEmpty()
                    (hit.points + quality) to LyricLookup(lyrics, native, alternate)
                }.maxByOrNull { it.first }?.second
        }
        fun collect(obj: JSONObject) {
            if (obj.optBoolean("instrumental")) return
            val score = candidatePoints(request, obj.optString("trackName"), obj.optString("artistName"),
                obj.optString("albumName"), obj.optDouble("duration", -1.0).takeIf { it > 0 }) ?: return
            val id = obj.optString("id").ifBlank { obj.optString("trackName") + "|" + obj.optString("artistName") + "|" + obj.optString("duration") }
            if (hits[id]?.points?.let { it > score } != true) hits[id] = SearchHit(obj, score)
        }
        suspend fun search(query: String) {
            currentCoroutineContext().ensureActive()
            if (!queries.add(query)) return
            val data = requestJson("$base/search?$query") ?: return
            currentCoroutineContext().ensureActive()
            val results = runCatching { JSONArray(data) }.getOrNull() ?: return
            for (i in 0 until results.length().coerceAtMost(50)) results.optJSONObject(i)?.let(::collect)
        }
        fun enc(value: String) = URLEncoder.encode(value, "UTF-8")
        val primaryTitle = titles.last()
        // Structured search returns all timed variants, including Word Synced.
        // Let an unambiguous result finish here instead of waiting for unrelated HTTP calls.
        for (title in titles.take(3)) {
            val query = "track_name=${enc(title)}"
            if (queryArtist.isNotBlank()) {
                search("$query&artist_name=${enc(queryArtist)}")
                best(confidentOnly = true)?.let { return localized(it) }
            }
            if (artist.isNotBlank() && !artist.equals(queryArtist, ignoreCase = true)) {
                search("$query&artist_name=${enc(artist)}")
                best(confidentOnly = true)?.let { return localized(it) }
            }
        }
        if (queryArtist.isNotBlank() && request.duration > 0) {
            currentCoroutineContext().ensureActive()
            val duration = (request.duration / 1000.0).roundToLong()
            val uri = "$base/get?track_name=${enc(primaryTitle)}&artist_name=${enc(queryArtist)}&duration=$duration"
            requestJson(uri)?.let { runCatching { JSONObject(it) }.getOrNull()?.let(::collect) }
            currentCoroutineContext().ensureActive()
            best(confidentOnly = true)?.let { return localized(it) }
        }
        search("track_name=${enc(primaryTitle)}")
        best(confidentOnly = true)?.let { return localized(it) }

        currentCoroutineContext().ensureActive()
        catalogTitle = catalogJapaneseTitle(input)
        if (catalogTitle.isNotBlank()) {
            request = input.copy(alternateTitle = catalogTitle)
            // Rescore earlier candidates with the verified Japanese alternate title.
            val previous = hits.values.map { it.data }
            hits.clear()
            previous.forEach(::collect)
            if (queryArtist.isNotBlank()) search("track_name=${enc(catalogTitle)}&artist_name=${enc(queryArtist)}")
            best(confidentOnly = true)?.let { return localized(it) }
        }
        if (best() == null) {
            val album = normalizedAlbum(request.album, artist)
            if (request.appleMusic && !hasJapaneseTitle(primaryTitle) && queryArtist.isNotBlank()) {
                for (roman in romanTitleQueries(primaryTitle)) {
                    search("q=" + enc("$roman $queryArtist"))
                    if (best() != null) return localized(best())
                }
                if (!hasSync()) romanToKana(primaryTitle)?.let {
                    search("track_name=" + enc(it) + "&artist_name=" + enc(queryArtist))
                    best(confidentOnly = true)?.let { return localized(it) }
                }
            }
            val signature = listOf(primaryTitle, queryArtist).filter(String::isNotBlank).joinToString(" ")
            if (queryArtist.isNotBlank()) {
                val stems = (separatedTitleParts(primaryTitle) +
                    TitleStemSeparator.split(primaryTitle).firstOrNull().orEmpty() +
                    NameWord.findAll(primaryTitle).take(2).joinToString(" ") { it.value })
                    .map(String::trim).filter { it.length >= 5 && it != primaryTitle }
                    .distinct().take(2)
                for (stem in stems) {
                    search("track_name=" + enc(stem) + "&artist_name=" + enc(queryArtist))
                    best(confidentOnly = true)?.let { return localized(it) }
                }
            }
            search("q=${enc(signature)}")
            if (best() == null && queryArtist.isNotBlank() && album.isNotBlank()) {
                search("artist_name=${enc(queryArtist)}&album_name=${enc(album)}")
            }
        }
        return localized(best())
    }

    private fun requestJson(urlString: String, timeoutMs: Int = TimeoutMs): String? = runCatching {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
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
