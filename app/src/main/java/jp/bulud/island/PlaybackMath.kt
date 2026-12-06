package jp.bulud.island

internal object PlaybackMath {
    fun seekBy(position: Long, delta: Long, duration: Long): Long = (position.coerceAtLeast(0) + delta).coerceIn(0, duration.coerceAtLeast(0))
    fun hideForSource(source: String, foreground: String): Boolean = source.isNotBlank() && source == foreground
}
