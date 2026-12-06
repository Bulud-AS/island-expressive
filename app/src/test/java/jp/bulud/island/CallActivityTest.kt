package jp.bulud.island

import org.junit.Assert.*
import org.junit.Test

class CallActivityTest {
    @Test fun speakerIsAvailableInTheOngoingDemoAndMatchesOnlyDedicatedActions() {
        val incoming = CallActivity.sample(100L)
        assertFalse(incoming.supports(CallControl.Speaker))
        assertTrue(incoming.copy(phase = CallPhase.Ongoing).supports(CallControl.Speaker))
        assertFalse(incoming.copy(phase = CallPhase.Ongoing, demo = false).supports(CallControl.Speaker))
        assertEquals(false, CallSpeakerAction.fromTitle("スピーカーをオンにする")?.currentlyOn)
        assertEquals(true, CallSpeakerAction.fromTitle("Turn off speaker")?.currentlyOn)
        assertNull(CallSpeakerAction.fromTitle("音声出力デバイス"))
    }

    @Test
    fun endingFreezesDurationAndClearsActions() {
        val call = CallActivity.sample(100L).copy(phase = CallPhase.Ongoing, connectedAtMs = 1_000L)
        val ended = call.finish(202_000L, 202_300L)
        assertEquals(CallPhase.Ended, ended.phase)
        assertEquals("03:21", ended.duration(201_000_000L))
        assertEquals("終了 · 03:21", ended.reading(201_000_000L))
        assertEquals(203_800L, ended.visibleUntilMs)
        assertTrue(CallControl.entries.none(ended::supports))
    }

    @Test
    fun endingBeforeAnswerNeverShowsATimer() {
        val ended = CallActivity.sample(100L).finish(800L, outsideIsland = true)
        assertEquals(CallPhase.RingingEnded, ended.phase)
        assertEquals("着信終了", ended.reading(1_000L))
        assertNull(ended.duration(100_000L))
        assertFalse(ended.returnsThroughCamera)
        assertTrue(ended.endedOutsideIsland)
    }

    @Test
    fun endingAnActiveCallOnlyReturnsThroughTheCameraWhenEndedOutsideIsland() {
        val call = CallActivity.sample(100L).copy(phase = CallPhase.Ongoing)
        assertTrue(call.finish(800L, outsideIsland = true).returnsThroughCamera)
        assertFalse(call.finish(800L).returnsThroughCamera)
        assertFalse(call.finish(800L).endedOutsideIsland)
    }
}
