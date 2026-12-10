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

    @Test fun convertsNegotiatedMaxChargingCurrentAndVoltageToWatts() {
        assertEquals(70.95, batteryMaxChargingWatts(3_225_000, 22_000_000)!!, 0.0001)
        assertEquals(18.0, batteryMaxChargingWatts(2_000_000, 9_000_000)!!, 0.0001)
        assertEquals(7.5, batteryMaxChargingWatts(1_500_000, 0)!!, 0.0001)
        assertNull(batteryMaxChargingWatts(0, 5_000_000))
        assertNull(batteryMaxChargingWatts(-1, 5_000_000))
    }

    @Test fun keepsThePowerPhaseTextEmptyWhenPowerCannotBeRead() {
        assertEquals("65%", ChargingBanner().text(65))
        assertEquals("", ChargingBanner(showWatts = true).text(65))
    }
}
