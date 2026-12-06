package jp.bulud.island

import org.junit.Assert.*
import org.junit.Test

class SessionSelectionTest {
    @Test fun ignoresSessionsWithNoCurrentMedia() {
        val idle = listOf(SessionCandidate(1, 0, 100), SessionCandidate(2, 1, 200), SessionCandidate(3, 7, 300))
        assertNull(SessionSelection.choose(idle, 2))
        assertEquals(4L, SessionSelection.choose(idle + SessionCandidate(4, 2, 50), 2))
    }
    @Test fun newVideoWinsOverStalePlayingMusic() {
        assertEquals(2L, SessionSelection.choose(listOf(SessionCandidate(1, 3, 100), SessionCandidate(2, 3, 500)), 1))
    }
    @Test fun playingVideoWinsOverPausedMusicRegardlessOfListOrder() {
        assertEquals(2L, SessionSelection.choose(listOf(SessionCandidate(1, 2, 900), SessionCandidate(2, 3, 500)), 1))
    }
    @Test fun connectingVideoIsSelectedWhileOtherSourcesArePaused() {
        assertEquals(2L, SessionSelection.choose(listOf(SessionCandidate(1, 2, 900), SessionCandidate(2, 6, 500)), 1))
    }
    @Test fun unchangedPlayingSessionsDoNotOscillateWithListOrder() {
        assertEquals(2L, SessionSelection.choose(listOf(SessionCandidate(1, 3, 500), SessionCandidate(2, 3, 500)), 2))
    }
    @Test fun unknownDurationDoesNotFreezeVideoPositionAtZero() {
        assertEquals(14000L, SessionSelection.position(10000, 100, 4100, 1f, true, 0))
    }
    @Test fun knownDurationAndUnknownPositionAreBounded() {
        assertEquals(12000L, SessionSelection.position(10000, 100, 4100, 1f, true, 12000))
        assertEquals(0L, SessionSelection.position(-1, 100, 4100, 1f, true, 12000))
        assertEquals(10000L, SessionSelection.position(10000, 100, 4100, 1f, false, 12000))
    }
}
