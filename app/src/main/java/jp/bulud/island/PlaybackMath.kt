package jp.bulud.island

internal object PlaybackMath {
    fun canSeek(duration: Long, position: Long, advertisesSeek: Boolean, isAppleMusic: Boolean): Boolean =
        duration > 0 && (advertisesSeek || (isAppleMusic && position >= 0))

    fun canSkip(duration: Long, advertisesSkip: Boolean, isAppleMusic: Boolean): Boolean =
        advertisesSkip || (isAppleMusic && duration > 0)

    fun seekBy(position: Long, delta: Long, duration: Long): Long = (position.coerceAtLeast(0) + delta).coerceIn(0, duration.coerceAtLeast(0))
    fun hideForSource(source: String, foreground: String): Boolean = source.isNotBlank() && source == foreground
}
