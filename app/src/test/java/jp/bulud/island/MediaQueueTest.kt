package jp.bulud.island

import org.junit.Assert.*
import org.junit.Test

class MediaQueueTest {
    @Test
    fun dropsInvalidAndDuplicateEntriesWithoutReorderingThePublishedQueue() {
        val first = MediaQueueTrack(42L, "First")
        val second = MediaQueueTrack(11L, "Second")
        assertEquals(listOf(first, second), usableMediaQueue(listOf(
            MediaQueueTrack(-1L, "Unknown"), first, MediaQueueTrack(21L, " "),
            first.copy(title = "Duplicate"), second,
        )))
        assertTrue(usableMediaQueue(listOf(first)).isEmpty())
        assertTrue(usableMediaQueue(emptyList()).isEmpty())
    }

    @Test
    fun doesNotReserveWidthForAMissingQueueOrOnANarrowPanel() {
        assertFalse(canSplitMusicAccessoryPanel(320f, 0))
        assertFalse(canSplitMusicAccessoryPanel(320f, 1))
        assertFalse(canSplitMusicAccessoryPanel(207f, 2))
        assertTrue(canSplitMusicAccessoryPanel(208f, 2))
        assertTrue(canSplitMusicAccessoryPanel(320f, 101))
    }
}
