package jp.bulud.island

import android.content.Context
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Immutable state for the in-app navigation movement simulation ("location spoofing" preview).
 * Stored inside [IslandPreview] and ticked by [IslandService] so it survives screen changes,
 * app backgrounding, and Island expand/collapse transitions without losing state.
 */
data class NavigationSimulation(
    val variant: Int = 0,
    val running: Boolean = false,
    val progress: Float = 0f,
    val holdElapsedMs: Long = 0L,
) {
    val stepCount: Int get() = NavigationSimulationEngine.stepCount(variant)
    val stepIndex: Int get() = NavigationSimulationEngine.stepIndexForProgress(variant, progress)

    fun toggle(): NavigationSimulation = if (running) {
        copy(running = false, holdElapsedMs = 0L)
    } else {
        val startProgress = if (progress >= 0.999f) 0f else progress
        copy(running = true, progress = startProgress, holdElapsedMs = 0L)
    }

    fun stepNext(): NavigationSimulation {
        val nextIndex = (stepIndex + 1) % stepCount
        return copy(
            running = false,
            progress = NavigationSimulationEngine.progressForStep(variant, nextIndex),
            holdElapsedMs = 0L,
        )
    }

    fun switchVariant(newVariant: Int, keepRunning: Boolean = false): NavigationSimulation =
        NavigationSimulation(
            variant = newVariant,
            running = keepRunning,
            progress = 0f,
            holdElapsedMs = 0L,
        )

    fun advance(elapsedMs: Long): NavigationSimulation {
        if (!running || elapsedMs <= 0L) return this
        val safeDelta = elapsedMs.coerceAtMost(MaxTickDeltaMs)
        if (progress >= 1f) {
            val held = holdElapsedMs + safeDelta
            return if (held >= ArrivalHoldMs) {
                copy(progress = 0f, holdElapsedMs = 0L)
            } else {
                copy(holdElapsedMs = held)
            }
        }
        val next = (progress + safeDelta.toFloat() / TripDurationMs.toFloat()).coerceIn(0f, 1f)
        return copy(progress = next, holdElapsedMs = 0L)
    }

    companion object {
        internal const val TripDurationMs = 12_000L
        internal const val ArrivalHoldMs = 1_800L
        internal const val TickIntervalMs = 200L
        private const val MaxTickDeltaMs = 500L
    }
}

internal object NavigationSimulationEngine {
    private data class Waypoint(
        val progress: Float,
        val maneuver: NavigationManeuver,
        val placeJa: String,
        val placeEn: String,
        val nextTurnMeters: Float = 0f,
        val badgeQuery: String? = null,
        val placeRes: Int? = null,
    )

    private data class RouteProfile(
        val legType: NavigationLegType,
        val transportMode: NavigationTransportMode,
        val totalMeters: Float,
        val totalMinutes: Float,
        val totalStops: Int? = null,
        val originJa: String = "",
        val originEn: String = "",
        val originRes: Int? = null,
        val destinationJa: String = "",
        val destinationEn: String = "",
        val destinationRes: Int? = null,
        val departureTime: String = "",
        val arrivalTime: String = "",
        val badgeQuery: String? = null,
        val badgeLabelJa: String? = null,
        val badgeLabelEn: String? = null,
        val badgeLabelRes: Int? = null,
        val extraMetricJa: String = "",
        val extraMetricEn: String = "",
        val waypoints: List<Waypoint>,
    )

    private fun profile(variant: Int): RouteProfile = when (variant) {
        1 -> RouteProfile(
            legType = NavigationLegType.TransitRide,
            transportMode = NavigationTransportMode.Train,
            totalMeters = 8_200f,
            totalMinutes = 15f,
            totalStops = 6,
            departureTime = "9:03",
            arrivalTime = "9:18",
            badgeQuery = "山手線",
            badgeLabelJa = "山手線",
            badgeLabelEn = "Yamanote Line",
            badgeLabelRes = R.string.demo_nav_train_yamanote_label,
            waypoints = listOf(
                Waypoint(0.00f, NavigationManeuver.Transit, "山手線 · 新宿駅で降車", "Yamanote Line · Get off at Shinjuku", placeRes = R.string.demo_nav_train_yamanote_place),
                Waypoint(0.33f, NavigationManeuver.Transit, "山手線 · 新宿駅で降車", "Yamanote Line · Get off at Shinjuku", placeRes = R.string.demo_nav_train_yamanote_place),
                Waypoint(0.67f, NavigationManeuver.Transit, "山手線 · 新宿駅で降車", "Yamanote Line · Get off at Shinjuku", placeRes = R.string.demo_nav_train_yamanote_place),
                Waypoint(0.84f, NavigationManeuver.Transit, "山手線 · 新宿駅で降車", "Yamanote Line · Get off at Shinjuku", placeRes = R.string.demo_nav_train_yamanote_place),
                Waypoint(1.00f, NavigationManeuver.Transit, "山手線 · 新宿駅に到着", "Yamanote Line · Arriving at Shinjuku", placeRes = R.string.demo_nav_train_yamanote_place),
            ),
        )
        6 -> RouteProfile(
            legType = NavigationLegType.TransitRide,
            transportMode = NavigationTransportMode.Train,
            totalMeters = 6_000f,
            totalMinutes = 12f,
            totalStops = 5,
            departureTime = "9:03",
            arrivalTime = "9:15",
            badgeQuery = "銀座線",
            badgeLabelJa = "銀座線",
            badgeLabelEn = "Ginza Line",
            badgeLabelRes = R.string.demo_nav_train_ginza_label,
            waypoints = listOf(
                Waypoint(0.00f, NavigationManeuver.Transit, "銀座線 · 銀座駅で降車", "Ginza Line · Get off at Ginza", placeRes = R.string.demo_nav_train_ginza_place),
                Waypoint(0.40f, NavigationManeuver.Transit, "銀座線 · 銀座駅で降車", "Ginza Line · Get off at Ginza", placeRes = R.string.demo_nav_train_ginza_place),
                Waypoint(0.80f, NavigationManeuver.Transit, "銀座線 · 銀座駅で降車", "Ginza Line · Get off at Ginza", placeRes = R.string.demo_nav_train_ginza_place),
                Waypoint(1.00f, NavigationManeuver.Transit, "銀座線 · 銀座駅に到着", "Ginza Line · Arriving at Ginza", placeRes = R.string.demo_nav_train_ginza_place),
            ),
        )
        7 -> RouteProfile(
            legType = NavigationLegType.TransitRide,
            transportMode = NavigationTransportMode.Bus,
            totalMeters = 4_500f,
            totalMinutes = 14f,
            totalStops = 5,
            departureTime = "10:20",
            arrivalTime = "10:34",
            waypoints = listOf(
                Waypoint(0.00f, NavigationManeuver.Transit, "都営バス · 六本木駅前で降車", "Toei Bus · Get off at Roppongi", placeRes = R.string.demo_nav_bus_place),
                Waypoint(0.40f, NavigationManeuver.Transit, "都営バス · 六本木駅前で降車", "Toei Bus · Get off at Roppongi", placeRes = R.string.demo_nav_bus_place),
                Waypoint(0.80f, NavigationManeuver.Transit, "都営バス · 六本木駅前で降車", "Toei Bus · Get off at Roppongi", placeRes = R.string.demo_nav_bus_place),
                Waypoint(1.00f, NavigationManeuver.Transit, "都営バス · 六本木駅前に到着", "Toei Bus · Arriving at Roppongi", placeRes = R.string.demo_nav_bus_place),
            ),
        )
        2 -> RouteProfile(
            legType = NavigationLegType.TransitRide,
            transportMode = NavigationTransportMode.Shinkansen,
            totalMeters = 240_000f,
            totalMinutes = 85f,
            departureTime = "10:12",
            arrivalTime = "11:37",
            badgeQuery = "東海道新幹線",
            badgeLabelJa = "東海道新幹線",
            badgeLabelEn = "Tokaido Shinkansen",
            badgeLabelRes = R.string.demo_nav_shinkansen_label,
            extraMetricJa = "のぞみ",
            extraMetricEn = "Nozomi",
            waypoints = listOf(
                Waypoint(0.00f, NavigationManeuver.Transit, "東海道新幹線 · 新大阪方面", "Tokaido Shinkansen · For Shin-Osaka", placeRes = R.string.demo_nav_shinkansen_place),
                Waypoint(0.35f, NavigationManeuver.Transit, "東海道新幹線 · 新大阪方面", "Tokaido Shinkansen · For Shin-Osaka", placeRes = R.string.demo_nav_shinkansen_place),
                Waypoint(0.70f, NavigationManeuver.Transit, "東海道新幹線 · 新大阪方面", "Tokaido Shinkansen · For Shin-Osaka", placeRes = R.string.demo_nav_shinkansen_place),
                Waypoint(1.00f, NavigationManeuver.Transit, "東海道新幹線 · 新大阪で降車", "Tokaido Shinkansen · Get off at Shin-Osaka", placeRes = R.string.demo_nav_shinkansen_place),
            ),
        )
        3 -> RouteProfile(
            legType = NavigationLegType.TurnByTurn,
            transportMode = NavigationTransportMode.Car,
            totalMeters = 6_400f,
            totalMinutes = 15f,
            originJa = "新宿",
            originEn = "Shinjuku",
            originRes = R.string.demo_nav_car_origin_shinjuku,
            destinationJa = "調布",
            destinationEn = "Chofu",
            destinationRes = R.string.demo_nav_car_dest_chofu,
            departureTime = "15:10",
            arrivalTime = "15:25",
            badgeQuery = "国道20号",
            badgeLabelJa = "国道20号",
            badgeLabelEn = "Route 20",
            badgeLabelRes = R.string.demo_nav_car_route20_label,
            waypoints = listOf(
                Waypoint(0.00f, NavigationManeuver.Straight, "直進 · 国道20号", "Straight · Route 20", nextTurnMeters = 800f, placeRes = R.string.demo_nav_car_route20_place),
                Waypoint(0.36f, NavigationManeuver.TurnLeft, "左折 · 国道20号", "Turn left · Route 20", nextTurnMeters = 250f, placeRes = R.string.demo_nav_car_route20_place),
                Waypoint(0.70f, NavigationManeuver.TurnRight, "右折 · 国道20号", "Turn right · Route 20", nextTurnMeters = 180f, placeRes = R.string.demo_nav_car_route20_place),
                Waypoint(1.00f, NavigationManeuver.Destination, "目的地付近 · 国道20号", "Near destination · Route 20", nextTurnMeters = 0f, placeRes = R.string.demo_nav_car_route20_place),
            ),
        )
        5 -> RouteProfile(
            legType = NavigationLegType.TurnByTurn,
            transportMode = NavigationTransportMode.Car,
            totalMeters = 4_800f,
            totalMinutes = 12f,
            originJa = "渋谷",
            originEn = "Shibuya",
            originRes = R.string.demo_nav_car_origin_shibuya,
            destinationJa = "二子玉川",
            destinationEn = "Futako-Tamagawa",
            destinationRes = R.string.demo_nav_car_dest_futako,
            departureTime = "15:10",
            arrivalTime = "15:22",
            badgeQuery = "県道13号",
            badgeLabelJa = "県道13号",
            badgeLabelEn = "Pref. Route 13",
            badgeLabelRes = R.string.demo_nav_car_pref13_label,
            waypoints = listOf(
                Waypoint(0.00f, NavigationManeuver.Straight, "直進 · 県道13号", "Straight · Pref. Route 13", nextTurnMeters = 600f, placeRes = R.string.demo_nav_car_pref13_place),
                Waypoint(0.38f, NavigationManeuver.TurnLeft, "左折 · 県道13号", "Turn left · Pref. Route 13", nextTurnMeters = 200f, placeRes = R.string.demo_nav_car_pref13_place),
                Waypoint(0.74f, NavigationManeuver.TurnRight, "右折 · 県道13号", "Turn right · Pref. Route 13", nextTurnMeters = 120f, placeRes = R.string.demo_nav_car_pref13_place),
                Waypoint(1.00f, NavigationManeuver.Destination, "目的地付近 · 県道13号", "Near destination · Pref. Route 13", nextTurnMeters = 0f, placeRes = R.string.demo_nav_car_pref13_place),
            ),
        )
        8 -> RouteProfile(
            legType = NavigationLegType.TurnByTurn,
            transportMode = NavigationTransportMode.Car,
            totalMeters = 24_000f,
            totalMinutes = 22f,
            originJa = "東京IC",
            originEn = "Tokyo IC",
            originRes = R.string.demo_nav_car_origin_tokyo_ic,
            destinationJa = "横浜町田",
            destinationEn = "Yokohama",
            destinationRes = R.string.demo_nav_car_dest_yokohama,
            departureTime = "15:10",
            arrivalTime = "15:32",
            badgeQuery = "東名高速道路 E1",
            badgeLabelJa = "東名高速",
            badgeLabelEn = "Tomei Expwy",
            badgeLabelRes = R.string.demo_nav_car_expressway_label,
            waypoints = listOf(
                Waypoint(0.00f, NavigationManeuver.Straight, "直進 · 東名高速道路 (E1)", "Straight · Tomei Expwy (E1)", nextTurnMeters = 2_000f, placeRes = R.string.demo_nav_car_expressway_place),
                Waypoint(0.38f, NavigationManeuver.SlightLeft, "斜め左 · 東名高速道路 (E1)", "Slight left · Tomei Expwy (E1)", nextTurnMeters = 1_200f, placeRes = R.string.demo_nav_car_expressway_place),
                Waypoint(0.76f, NavigationManeuver.TurnLeft, "左折 · 横浜町田出口 (E1)", "Exit left · Yokohama-Machida (E1)", nextTurnMeters = 500f, placeRes = R.string.demo_nav_car_expressway_place),
                Waypoint(1.00f, NavigationManeuver.Destination, "目的地付近 · 東名高速道路 (E1)", "Near destination · Tomei Expwy (E1)", nextTurnMeters = 0f, placeRes = R.string.demo_nav_car_expressway_place),
            ),
        )
        9 -> RouteProfile(
            legType = NavigationLegType.TurnByTurn,
            transportMode = NavigationTransportMode.Car,
            totalMeters = 15_100f,
            totalMinutes = 18f,
            originJa = "川崎浮島",
            originEn = "Kawasaki",
            originRes = R.string.demo_nav_car_origin_kawasaki,
            destinationJa = "木更津金田",
            destinationEn = "Kisarazu",
            destinationRes = R.string.demo_nav_car_dest_kisarazu,
            departureTime = "15:10",
            arrivalTime = "15:28",
            badgeQuery = "東京湾アクアライン有料道路",
            badgeLabelJa = "有料道路",
            badgeLabelEn = "Toll Road",
            badgeLabelRes = R.string.demo_nav_car_toll_label,
            waypoints = listOf(
                Waypoint(0.00f, NavigationManeuver.Straight, "直進 · 東京湾アクアライン有料道路", "Straight · Aqua-Line Toll Road", nextTurnMeters = 1_500f, placeRes = R.string.demo_nav_car_toll_place),
                Waypoint(0.40f, NavigationManeuver.SlightRight, "斜め右 · 東京湾アクアライン有料道路", "Slight right · Aqua-Line Toll Road", nextTurnMeters = 800f, placeRes = R.string.demo_nav_car_toll_place),
                Waypoint(0.78f, NavigationManeuver.TurnRight, "右折 · 木更津金田出口 有料道路", "Exit right · Kisarazu-Kaneda Toll", nextTurnMeters = 300f, placeRes = R.string.demo_nav_car_toll_place),
                Waypoint(1.00f, NavigationManeuver.Destination, "目的地付近 · 東京湾アクアライン有料道路", "Near destination · Aqua-Line Toll Road", nextTurnMeters = 0f, placeRes = R.string.demo_nav_car_toll_place),
            ),
        )
        4 -> RouteProfile(
            legType = NavigationLegType.TransitRide,
            transportMode = NavigationTransportMode.Flight,
            totalMeters = 820_000f,
            totalMinutes = 95f,
            originJa = "HND",
            originEn = "HND",
            destinationJa = "CTS",
            destinationEn = "CTS",
            departureTime = "6:25",
            arrivalTime = "8:00",
            extraMetricJa = "JAL 501",
            extraMetricEn = "JAL 501",
            waypoints = listOf(
                Waypoint(0.00f, NavigationManeuver.Transit, "JAL 501 · 羽田空港 → 新千歳空港", "JAL 501 · Haneda → New Chitose"),
                Waypoint(0.32f, NavigationManeuver.Transit, "JAL 501 · 羽田空港 → 新千歳空港", "JAL 501 · Haneda → New Chitose"),
                Waypoint(0.68f, NavigationManeuver.Transit, "JAL 501 · 羽田空港 → 新千歳空港", "JAL 501 · Haneda → New Chitose"),
                Waypoint(1.00f, NavigationManeuver.Transit, "JAL 501 · 新千歳空港に到着", "JAL 501 · Arriving at New Chitose"),
            ),
        )
        else -> RouteProfile(
            legType = NavigationLegType.WalkToStation,
            transportMode = NavigationTransportMode.Walk,
            totalMeters = 2_500f,
            totalMinutes = 35f,
            originJa = "池袋",
            originEn = "Ikebukuro",
            originRes = R.string.demo_nav_walk_origin,
            destinationJa = "新宿",
            destinationEn = "Shinjuku",
            destinationRes = R.string.demo_nav_walk_dest,
            departureTime = "9:03",
            arrivalTime = "9:38",
            waypoints = listOf(
                Waypoint(0.00f, NavigationManeuver.Straight, "東に進む", "Head east", nextTurnMeters = 400f, placeRes = R.string.demo_nav_walk_heading),
                Waypoint(0.28f, NavigationManeuver.Straight, "東に進む", "Head east", nextTurnMeters = 250f, placeRes = R.string.demo_nav_walk_heading),
                Waypoint(0.56f, NavigationManeuver.Straight, "南に進む", "Head south", nextTurnMeters = 180f, placeRes = R.string.demo_nav_walk_heading),
                Waypoint(0.82f, NavigationManeuver.TurnLeft, "左折 · 明治通り", "Turn left · Meiji-dori", nextTurnMeters = 100f, placeRes = R.string.demo_nav_walk_place),
                Waypoint(1.00f, NavigationManeuver.Destination, "目的地付近 · 新宿", "Near destination · Shinjuku", nextTurnMeters = 0f, placeRes = R.string.demo_nav_walk_dest),
            ),
        )
    }

    fun stepCount(variant: Int): Int = profile(variant).waypoints.size

    fun progressForStep(variant: Int, stepIndex: Int): Float {
        val waypoints = profile(variant).waypoints
        return waypoints[stepIndex.coerceIn(0, waypoints.lastIndex)].progress
    }

    fun stepIndexForProgress(variant: Int, progress: Float): Int {
        val waypoints = profile(variant).waypoints
        val clamped = progress.coerceIn(0f, 1f)
        var active = 0
        for (i in waypoints.indices) {
            if (clamped + 0.0001f >= waypoints[i].progress) active = i
        }
        return active
    }

    fun buildStep(
        variant: Int,
        stepIndex: Int,
        context: Context? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): NavigationState = buildState(
        variant = variant,
        progress = progressForStep(variant, stepIndex),
        context = context,
        nowMs = nowMs,
    )

    fun buildState(
        variant: Int,
        progress: Float,
        context: Context? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): NavigationState {
        val spec = profile(variant)
        val p = progress.coerceIn(0f, 1f)
        val wpIndex = stepIndexForProgress(variant, p)
        val wp = spec.waypoints[wpIndex]
        val nextWp = spec.waypoints.getOrNull(wpIndex + 1)

        fun text(resId: Int, fallback: String, vararg args: Any): String =
            if (context != null) IslandLanguage.text(context, resId, *args) else fallback

        val depSuffix = text(R.string.nav_departure, "Dep")
        val arrSuffix = text(R.string.nav_arrival, "Arr")
        val isJa = depSuffix == "発"

        val remMeters = (spec.totalMeters * (1f - p)).coerceAtLeast(0f)
        val remMinutes = (spec.totalMinutes * (1f - p)).coerceAtLeast(0f)
        val remMinInt = remMinutes.roundToInt().coerceAtLeast(0)
        val durCompact = formatDuration(remMinInt, compact = true, context = context)
        val durFull = formatDuration(remMinInt, compact = false, context = context)
        val distCompact = formatDistance(remMeters, compact = true)
        val distFull = formatDistance(remMeters, compact = false)

        val badgeQuery = wp.badgeQuery ?: spec.badgeQuery
        val rawBadge = badgeQuery?.let { query ->
            if (spec.transportMode == NavigationTransportMode.Car) {
                NavigationRouteBadges.findRoad(listOf(query))
            } else {
                NavigationRouteBadges.findRail(listOf(query))
            }
        }
        val badgeLabel = if (context != null && spec.badgeLabelRes != null) {
            text(spec.badgeLabelRes, spec.badgeLabelEn.orEmpty())
        } else {
            if (isJa) spec.badgeLabelJa else spec.badgeLabelEn
        }
        val routeBadge = if (rawBadge != null && !badgeLabel.isNullOrBlank()) {
            rawBadge.copy(label = badgeLabel)
        } else {
            rawBadge
        }

        val departureLabel = spec.departureTime.takeIf { it.isNotBlank() }?.let { "$it $depSuffix" } ?: ""
        val arrivalLabel = spec.arrivalTime.takeIf { it.isNotBlank() }?.let { "$it $arrSuffix" } ?: ""
        val placeName = if (context != null && wp.placeRes != null) {
            text(wp.placeRes, wp.placeEn)
        } else {
            if (isJa) wp.placeJa else wp.placeEn
        }
        val originCode = if (context != null && spec.originRes != null) {
            text(spec.originRes, spec.originEn)
        } else {
            if (isJa) spec.originJa else spec.originEn
        }
        val destinationCode = if (context != null && spec.destinationRes != null) {
            text(spec.destinationRes, spec.destinationEn)
        } else {
            if (isJa) spec.destinationJa else spec.destinationEn
        }

        if (spec.totalStops != null) {
            val remStops = if (p >= 0.999f) {
                0
            } else {
                ((1f - p) * spec.totalStops.toFloat()).roundToInt().coerceIn(1, spec.totalStops)
            }
            val compactPrimary = when (remStops) {
                0 -> text(R.string.nav_next_stop, "Next stop")
                1 -> text(R.string.nav_stop_remaining_one, "1 stop")
                else -> text(R.string.nav_stops_remaining_compact, "$remStops stops", remStops)
            }
            val headline = when (remStops) {
                0 -> text(R.string.nav_next_stop, "Next stop")
                1 -> text(R.string.nav_stop_remaining_one, "1 stop")
                else -> text(R.string.nav_stops_remaining, "$remStops stops", remStops)
            }
            return NavigationState(
                active = true,
                packageName = "com.google.android.apps.maps",
                appLabel = text(R.string.maps, "Maps"),
                legType = spec.legType,
                transportMode = spec.transportMode,
                compactPrimary = compactPrimary,
                compactSecondary = durCompact,
                headline = headline,
                secondaryMetric = "$durFull · $distFull",
                placeName = placeName,
                routeBadge = routeBadge,
                departureTime = departureLabel,
                arrivalTime = arrivalLabel,
                progress = p,
                hasExplicitProgress = true,
                remainingMeters = remMeters,
                remainingMinutes = remMinutes,
                remainingStops = remStops,
                initialStops = spec.totalStops,
                initialMinutes = spec.totalMinutes,
                originCode = originCode,
                destinationCode = destinationCode,
                updatedAtMs = nowMs,
                maneuver = wp.maneuver,
                demo = true,
                demoVariant = variant,
            )
        }

        if (spec.transportMode == NavigationTransportMode.Shinkansen ||
            spec.transportMode == NavigationTransportMode.Flight
        ) {
            val extra = if (isJa) spec.extraMetricJa else spec.extraMetricEn
            val secondaryMetric = if (extra.isNotBlank()) "$distFull · $extra" else distFull
            return NavigationState(
                active = true,
                packageName = "com.google.android.apps.maps",
                appLabel = text(R.string.maps, "Maps"),
                legType = spec.legType,
                transportMode = spec.transportMode,
                compactPrimary = durCompact,
                compactSecondary = distCompact,
                headline = durFull,
                secondaryMetric = secondaryMetric,
                placeName = placeName,
                routeBadge = routeBadge,
                departureTime = departureLabel,
                arrivalTime = arrivalLabel,
                progress = p,
                hasExplicitProgress = true,
                remainingMeters = remMeters,
                remainingMinutes = remMinutes,
                initialMinutes = spec.totalMinutes,
                originCode = originCode,
                destinationCode = destinationCode,
                updatedAtMs = nowMs,
                maneuver = wp.maneuver,
                demo = true,
                demoVariant = variant,
            )
        }

        // Turn-by-turn (Car & Walk): smoothly interpolate distance to next maneuver within the segment.
        val segSpan = ((nextWp?.progress ?: 1f) - wp.progress).coerceAtLeast(0.001f)
        val segFraction = if (p >= 0.999f) 1f else ((p - wp.progress) / segSpan).coerceIn(0f, 1f)
        val nextTurnMeters = if (p >= 0.999f || wp.nextTurnMeters <= 0f) {
            0f
        } else {
            (wp.nextTurnMeters * (1f - segFraction * 0.85f)).coerceAtLeast(10f)
        }
        val nextCompact = formatDistance(nextTurnMeters, compact = true)
        val nextFull = formatDistance(nextTurnMeters, compact = false)
        return NavigationState(
            active = true,
            packageName = "com.google.android.apps.maps",
            appLabel = text(R.string.maps, "Maps"),
            legType = spec.legType,
            transportMode = spec.transportMode,
            compactPrimary = durCompact,
            compactSecondary = nextCompact,
            headline = durFull,
            secondaryMetric = "$nextFull · $distFull",
            drivingDistances = DrivingDistances(next = nextFull, destination = distFull),
            placeName = placeName,
            routeBadge = routeBadge,
            departureTime = departureLabel,
            arrivalTime = arrivalLabel,
            progress = p,
            hasExplicitProgress = true,
            remainingMeters = remMeters,
            remainingMinutes = remMinutes,
            initialMinutes = spec.totalMinutes,
            originCode = originCode,
            destinationCode = destinationCode,
            updatedAtMs = nowMs,
            maneuver = wp.maneuver,
            demo = true,
            demoVariant = variant,
        )
    }

    private fun formatDuration(minutes: Int, compact: Boolean, context: Context?): String {
        val m = minutes.coerceAtLeast(0)
        val hours = m / 60
        val remMin = m % 60
        return when {
            hours > 0 && remMin > 0 ->
                if (context != null) IslandLanguage.text(context, R.string.nav_duration_hm, hours, remMin)
                else "${hours}h ${remMin}m"
            hours > 0 ->
                if (context != null) IslandLanguage.text(context, R.string.nav_duration_h, hours)
                else "${hours}h"
            else ->
                if (context != null) IslandLanguage.text(
                    context,
                    if (compact) R.string.nav_duration_m_compact else R.string.nav_duration_m,
                    remMin,
                ) else "${remMin} min"
        }
    }

    private fun formatDistance(meters: Float, compact: Boolean): String {
        val clamped = meters.coerceAtLeast(0f)
        val space = if (compact) "" else " "
        return when {
            clamped >= 100_000f -> "${clamped.div(1000f).roundToInt()}${space}km"
            clamped >= 1_000f -> String.format(Locale.US, "%.1f${space}km", clamped / 1000f)
            clamped >= 100f -> "${(clamped / 10f).roundToInt() * 10}${space}m"
            else -> "${clamped.roundToInt()}${space}m"
        }
    }
}
