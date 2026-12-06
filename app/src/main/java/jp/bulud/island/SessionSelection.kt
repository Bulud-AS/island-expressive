package jp.bulud.island

import android.media.session.PlaybackState

internal data class SessionCandidate(val id: Long, val state: Int, val updatedAt: Long, val startedAt: Long = 0, val platformRank: Int = 0)
internal object SessionSelection {
    fun playing(state: Int) = state == 3 || state == 4 || state == 5
    private fun priority(state: Int) = when { playing(state) -> 3; state == 6 || state == 8 -> 2; state == 2 -> 1; else -> 0 }
    fun choose(candidates: List<SessionCandidate>, previous: Long?): Long? = candidates.asSequence().filterNot {
        it.state == PlaybackState.STATE_NONE || it.state == PlaybackState.STATE_STOPPED || it.state == PlaybackState.STATE_ERROR
    }.maxWithOrNull(
        compareBy<SessionCandidate> { priority(it.state) }
            .thenBy { maxOf(it.updatedAt, it.startedAt) }
            .thenBy { if (it.id == previous) 1 else 0 }
            .thenBy { -it.platformRank }
    )?.id
    fun position(position: Long, updatedAt: Long, now: Long, speed: Float, playing: Boolean, duration: Long): Long {
        if (position < 0) return 0
        val elapsed = if (playing && updatedAt > 0 && speed.isFinite()) ((now - updatedAt).coerceAtLeast(0) * speed).toLong() else 0
        val value = (position + elapsed).coerceAtLeast(0)
        return if (duration > 0) value.coerceAtMost(duration) else value
    }
}
