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
