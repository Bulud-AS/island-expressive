package jp.bulud.island

import org.junit.Assert.*
import org.junit.Test

class ChargingBannerTest {
    @Test fun convertsBatteryCurrentAndVoltageToWatts() {
        assertEquals(10.2, batteryChargingWatts(2_500_000L, 4_080)!!, 0.0001)
        assertNull(batteryChargingWatts(Long.MIN_VALUE, 4_080))
        assertEquals(0.0, batteryChargingWatts(-300_000L, 4_080)!!, 0.0001)
        assertNull(batteryChargingWatts(1_000_000L, 0))
    }

    @Test fun keepsThePowerPhaseTextEmptyWhenPowerCannotBeRead() {
        assertEquals("65%", ChargingBanner().text(65))
        assertEquals("", ChargingBanner(showWatts = true).text(65))
    }
}
