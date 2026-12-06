package jp.bulud.island

import org.junit.Assert.*
import org.junit.Test

class InteractionTimingTest {
    @Test fun delayedHomeEventCannotReplaceNewerAppResume() {
        val timeline = ForegroundTimeline()
        assertTrue(timeline.accept("jp.bulud.island", 200))
        assertFalse(timeline.accept("launcher", 100))
        assertEquals(200L, timeline.latestTime)
    }
    @Test fun blankEventsDoNotAdvanceTheClock() {
        val timeline = ForegroundTimeline()
        assertFalse(timeline.accept("", 500))
        assertTrue(timeline.accept("launcher", 100))
    }
    @Test fun homeNotificationCreatedBeforeTapDoesNotCloseNewExpansion() {
        assertFalse(shouldDismiss(100, 150))
        assertFalse(shouldDismiss(150, 150))
        assertTrue(shouldDismiss(200, 150))
    }
    @Test fun closingTouchFrameDoesNotIncludeExpandedTransparentArea() {
        val frame = islandTouchFrame(1200, 0f, 20, 314f, 82f, 150)
        assertEquals(314, frame.width)
        assertEquals(150, frame.height)
        assertTrue(frame.top + frame.height < 600)
    }
    @Test fun tinyIslandKeepsMinimumTouchSize() {
        val frame = islandTouchFrame(1200, 0f, 20, 80f, 50f, 150)
        assertEquals(150, frame.width)
        assertEquals(150, frame.height)
        assertEquals(600, frame.left + frame.width / 2)
    }
    @Test fun springOvershootCannotPushTouchFrameOffScreen() {
        val frame = islandTouchFrame(1200, 70f, 20, 1250f, 700f, 150)
        assertEquals(0, frame.left)
        assertEquals(1200, frame.width)
    }
}
