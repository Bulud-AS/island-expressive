package jp.bulud.island

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockGeometryTest {
    @Test fun clockCapsuleFitsAtTheSmallestAndDefaultSettingsWithoutForehead() {
        val header = clockHeaderHeightDp(fontScale = 1f, cutoutDepthDp = 27f)
        assertEquals(0f, header, 0f)
        assertEquals(92f, clockPanelHeightDp(92f, header, 1f, hasDial = true, hasActions = true), 0f)
        assertEquals(
            DefaultClockExpandedHeightDp,
            clockPanelHeightDp(DefaultClockExpandedHeightDp, header, 1f, hasDial = true, hasActions = true),
            0f,
        )
    }

    @Test fun unusuallyTallCutoutsAddTopClearance() {
        val header = clockHeaderHeightDp(fontScale = 1f, cutoutDepthDp = 65f)
        assertEquals(23f, header, 0f)
        val height = clockPanelHeightDp(92f, header, 1f, hasDial = true, hasActions = true)
        assertEquals(115f, height, 0f)
        assertTrue(height > 92f)
    }

    @Test fun largeTextExpandsCapsuleHeightCleanly() {
        val header = clockHeaderHeightDp(fontScale = 2f, cutoutDepthDp = 27f)
        val height = clockPanelHeightDp(92f, header, 2f, hasDial = true, hasActions = true)
        assertEquals(132f, height, 0f)
    }
}
