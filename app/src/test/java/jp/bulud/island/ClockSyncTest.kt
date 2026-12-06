package jp.bulud.island

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClockSyncTest {
    @Test
    fun countdownRoundsUpAndStopsAtZero() {
        val timer = ClockActivity(ClockKind.Timer, "timer", true, 62_000, 5_000)
        assertEquals("01:02", timer.text(5_001))
        assertEquals("01:01", timer.text(6_000))
        assertEquals("00:00", timer.text(68_000))
    }

    @Test
    fun stopwatchAccumulatesOnlyWhenRunning() {
        val stopwatch = ClockActivity(ClockKind.Stopwatch, "watch", false, 62_490, 8_000)
        assertEquals("01:02.49", stopwatch.text(15_000, precise = true))
        assertEquals("01:09.49", stopwatch.copy(running = true).text(15_000, precise = true))
    }

    @Test
    fun parsesClockReadingsWithoutTreatingLabelsAsTime() {
        assertEquals(62_490L, ClockNotification.duration("01:02.49"))
        assertEquals(3_723_000L, ClockNotification.duration("1:02:03"))
        assertEquals(62_490L, ClockNotification.duration("٠١:٠٢٫٤٩"))
        assertNull(ClockNotification.duration("1分追加"))
    }

    @Test
    fun distinguishesPauseFromStoppingAndRecognizesSecondaryActions() {
        assertEquals(ClockControl.Pause, clockControlFor("一時停止"))
        assertEquals(ClockControl.Stop, clockControlFor("停止"))
        assertEquals(ClockControl.Resume, clockControlFor("開始"))
        assertEquals(ClockControl.AddMinute, clockControlFor("+1:00"))
        assertEquals(ClockControl.AddMinute, clockControlFor("1分追加"))
        assertEquals(ClockControl.Lap, clockControlFor("Lap"))
        assertEquals(ClockControl.Reset, clockControlFor("リセット"))
        assertEquals(ClockControl.Other, clockControlFor("新しい操作"))
    }

    @Test
    fun timerDemoChangesTheSecondaryControlAfterPausing() {
        val timer = ClockActivity(ClockKind.Timer, "timer", true, 60_000, 10_000, totalMs = 60_000, demo = true)
        val extended = timer.applyDemoControl(ClockControl.AddMinute, 15_000)
        assertEquals(115_000L, extended.reading(15_000))
        assertEquals(120_000L, extended.totalMs)
        val paused = extended.applyDemoControl(ClockControl.Pause, 20_000)
        assertEquals(listOf(ClockControl.Resume, ClockControl.Reset), paused.demoControls())
        assertEquals(120_000L, paused.applyDemoControl(ClockControl.Reset, 25_000).reading(30_000))
    }

    @Test
    fun stopwatchDemoLapKeepsMeasuringAndResetClearsLaps() {
        val stopwatch = ClockActivity(ClockKind.Stopwatch, "watch", true, 10_000, 5_000, demo = true)
        val recorded = stopwatch.applyDemoControl(ClockControl.Lap, 8_000)
        assertEquals(1, recorded.demoLapCount)
        assertEquals(listOf(13_000L), recorded.demoLapSplits)
        assertEquals(15_000L, recorded.reading(10_000))
        val paused = recorded.applyDemoControl(ClockControl.Pause, 10_000)
        val reset = paused.applyDemoControl(ClockControl.Reset, 11_000)
        assertEquals(0, reset.demoLapCount)
        assertEquals(emptyList<Long>(), reset.demoLapSplits)
        assertEquals(0L, reset.reading(12_000))
    }

    @Test
    fun finishedTimerOffersStopAndCanBeExtended() {
        val timer = ClockActivity(
            ClockKind.Timer, "timer", false, 0, 5_000, totalMs = 60_000, finished = true, demo = true,
        )
        assertEquals(listOf(ClockControl.Stop, ClockControl.AddMinute), timer.demoControls())
        val extended = timer.applyDemoControl(ClockControl.AddMinute, 5_000)
        assertEquals(listOf(ClockControl.Pause, ClockControl.AddMinute), extended.demoControls())
        assertEquals(60_000L, extended.reading(5_000))
    }
}
