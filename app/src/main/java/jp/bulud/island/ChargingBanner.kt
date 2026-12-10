package jp.bulud.island

import java.util.Locale

data class ChargingBanner(
    val startedAtNanos: Long = System.nanoTime(),
    val showWatts: Boolean = false,
    val watts: Double? = null,
) {
    internal fun text(percent: Int, power: Boolean = showWatts): String = when {
        !power -> "$percent%"
        watts != null -> String.format(Locale.getDefault(), "%.1f W", watts)
        else -> ""
    }
}

internal const val ChargingPercentMillis = 1_500L
internal const val ChargingPowerMillis = 2_500L

internal fun batteryChargingWatts(currentMicroamps: Long, voltageMillivolts: Int): Double? {
    if (currentMicroamps == Long.MIN_VALUE || voltageMillivolts <= 0) return null
    return currentMicroamps.coerceAtLeast(0L).toDouble() * voltageMillivolts / 1_000_000_000.0
}

/**
 * Computes the maximum negotiated charging wattage (in W) reported via Android's
 * `max_charging_current` (uA) and `max_charging_voltage` (uV) battery broadcast extras.
 */
internal fun batteryMaxChargingWatts(maxCurrentMicroamps: Int, maxVoltageMicrovolts: Int): Double? {
    if (maxCurrentMicroamps <= 0) return null
    val voltageMicrovolts = if (maxVoltageMicrovolts > 0) maxVoltageMicrovolts else 5_000_000
    return maxCurrentMicroamps.toDouble() * voltageMicrovolts.toDouble() / 1_000_000_000_000.0
}
