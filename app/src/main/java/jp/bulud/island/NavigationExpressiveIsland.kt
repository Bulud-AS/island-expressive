package jp.bulud.island

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

private val FlightGoldAccent = Color(0xFFF0C649)
private val ShinkansenBlueAccent = Color(0xFF56A8FF)
private val BusAmberAccent = Color(0xFFFFA94D)
private val WalkSkyAccent = Color(0xFF9ACBFF)
private val CarBlueAccent = Color(0xFF6BB5FF)
private val DefaultNavAccent = Color(0xFF8FC5FF)

internal fun navigationModeAccent(nav: NavigationState): Color = when (nav.transportMode) {
    NavigationTransportMode.Flight -> FlightGoldAccent
    NavigationTransportMode.Shinkansen -> liftForDarkSurface(nav.routeBadge?.lineColor, ShinkansenBlueAccent)
    NavigationTransportMode.Train -> liftForDarkSurface(nav.routeBadge?.lineColor, DefaultNavAccent)
    NavigationTransportMode.Bus -> liftForDarkSurface(nav.routeBadge?.lineColor, BusAmberAccent)
    NavigationTransportMode.Walk -> WalkSkyAccent
    NavigationTransportMode.Car -> CarBlueAccent
}

private fun liftForDarkSurface(rawColor: Long?, fallback: Color): Color {
    if (rawColor == null || rawColor == 0L) return fallback
    val base = Color(rawColor)
    return if (base.luminance() < 0.28f) lerp(base, Color.White, 0.38f) else base
}

internal fun trainStationNodeCount(initialStops: Int?, remainingStops: Int?): Int {
    val total = initialStops ?: remainingStops?.plus(1) ?: 4
    return total.coerceIn(3, 7)
}

internal fun flightEndpointTokens(nav: NavigationState): Pair<String, String> {
    if (nav.originCode.isNotBlank() && nav.destinationCode.isNotBlank()) {
        return nav.originCode to nav.destinationCode
    }
    val dep = nav.departureTime.trim().split(' ').firstOrNull().orEmpty()
    val arr = nav.arrivalTime.trim().split(' ').firstOrNull().orEmpty()
    if (dep.isNotBlank() && arr.isNotBlank()) {
        return dep to arr
    }
    return "" to ""
}
