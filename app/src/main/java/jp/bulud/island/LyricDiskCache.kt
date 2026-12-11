package jp.bulud.island

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

internal data class CachedLyrics(
    val lyrics: SyncedLyrics,
    val localizedTitle: String,
    val lineLyrics: SyncedLyrics? = null,
    val needsModeRefresh: Boolean = false,
)

internal class LyricDiskCache(
    private val directory: File,
    private val now: () -> Long = System::currentTimeMillis,
    private val byteBudget: Long = 6L * 1024 * 1024,
    private val entryLimit: Int = 160,
) {
    @Synchronized fun read(key: String): CachedLyrics? = runCatching {
        val file = entry(key)
        if (!file.isFile) return null
        if (file.length() !in 1L..MaxEntryBytes) throw IOException("Invalid size")
        val result = DataInputStream(file.inputStream().buffered()).use { input ->
            val format = input.readInt()
            require(format == Format || format == LegacyFormat)
            val created = input.readLong()
            val age = now() - created
            require(created > 0L && age in -Hour..Expiry)
            val title = input.readUTF()
            val lyrics = input.readLyrics()
            val line = if (format == Format && input.readBoolean()) input.readLyrics() else null
            require(input.read() == -1)
            CachedLyrics(lyrics, title, line, needsModeRefresh = format == LegacyFormat)
        }
        if (now() - file.lastModified() > Hour) file.setLastModified(now())
        result
    }.getOrElse {
        runCatching { entry(key).delete() }
        null
    }

    @Synchronized fun write(key: String, value: CachedLyrics): Boolean = runCatching {
        if (value.lyrics.lines.size !in 1..1500 || value.lyrics.lines.none { it.text.isNotBlank() }) return false
        if (!directory.isDirectory && !directory.mkdirs()) return false
        val target = entry(key)
        val temporary = File.createTempFile("lyrics-", ".tmp", directory)
        try {
            DataOutputStream(temporary.outputStream().buffered()).use { out ->
                out.writeInt(Format)
                out.writeLong(now())
                out.writeUTF(value.localizedTitle)
                out.writeLyrics(value.lyrics)
                out.writeBoolean(value.lineLyrics != null)
                value.lineLyrics?.let { out.writeLyrics(it) }
            }
            if (temporary.length() !in 1L..MaxEntryBytes || temporary.length() > byteBudget) return false
            try {
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            target.setLastModified(now())
            trim(target)
            true
        } finally {
            temporary.delete()
        }
    }.getOrDefault(false)

    private fun DataInputStream.readLyrics(): SyncedLyrics {
        val count = readInt()
        require(count in 1..1500)
        var last = -1L
        val lines = List(count) {
            val time = readLong()
            require(time in 0..MaxTimeline && time >= last)
            last = time
            val end = readLong().optionalEnd(time)
            val text = readUTF()
            val words = readInt()
            require(words in 0..500)
            var lastWord = -1L
            LrcLine(time, text, end, List(words) {
                val start = readLong()
                require(start in 0..MaxTimeline && start >= lastWord)
                lastWord = start
                val stop = readLong().optionalEnd(start)
                val from = readInt()
                val to = readInt()
                require(from in 0 until to && to <= text.length)
                LyricWord(start, stop, from, to)
            })
        }
        require(lines.any { it.text.isNotBlank() })
        return SyncedLyrics(lines)
    }

    private fun DataOutputStream.writeLyrics(value: SyncedLyrics) {
        require(value.lines.size in 1..1500 && value.lines.any { it.text.isNotBlank() })
        writeInt(value.lines.size)
        value.lines.forEach { line ->
            writeLong(line.timeMs)
            writeLong(line.endMs ?: -1L)
            writeUTF(line.text)
            require(line.words.size <= 500)
            writeInt(line.words.size)
            line.words.forEach { word ->
                writeLong(word.startMs)
                writeLong(word.endMs ?: -1L)
                writeInt(word.startChar)
                writeInt(word.endChar)
            }
        }
    }

    private fun trim(newest: File) {
        val files = directory.listFiles()?.filter { it.name.matches(CacheName) }.orEmpty()
        var bytes = files.sumOf { it.length() }
        var count = files.size
        for (file in files.sortedBy { it.lastModified() }) {
            if (file == newest) continue
            val expired = now() - file.lastModified() > Expiry
            if (expired || bytes > byteBudget || count > entryLimit) {
                val size = file.length()
                if (file.delete()) {
                    bytes -= size
                    count--
                }
            }
        }
    }

    private fun entry(key: String): File {
        val hex = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return File(directory, "$hex.lyric")
    }

    private fun Long.optionalEnd(start: Long): Long? {
        if (this == -1L) return null
        require(this in start..MaxTimeline)
        return this
    }

    private companion object {
        const val Format = 0x494C5902
        const val LegacyFormat = 0x494C5901
        const val Hour = 3_600_000L
        const val Expiry = 14L * 24 * Hour
        const val MaxEntryBytes = 384L * 1024
        const val MaxTimeline = 86_400_000L
        val CacheName = Regex("[0-9a-f]{64}\\.lyric")
    }
}
