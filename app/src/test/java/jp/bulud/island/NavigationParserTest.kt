package jp.bulud.island

import android.app.Notification
import org.junit.Assert.*
import org.junit.Test

class NavigationParserTest {
    @Test fun usesKnownRailCodesAndKeepsAnUnnumberedLineName() {
        val state = NavigationParser.parse(
            "com.google.android.apps.maps", "あと3駅", "ＪＲ東西線 · 北新地駅で降車", "9分",
            category = Notification.CATEGORY_NAVIGATION,
            progressTracker = NavigationProgressTracker(),
        )!!
        assertEquals("H", state.routeBadge?.code)
        assertEquals("JR東西線", state.routeBadge?.label)
        assertEquals("東海道新幹線", NavigationRouteBadges.findRail(listOf("東海道新幹線 · 東京駅"))?.label)
        assertEquals("", NavigationRouteBadges.findRail(listOf("東西線"))?.code)
        assertEquals("T", NavigationRouteBadges.findRail(listOf("東西線", "東京メトロ"))?.code)
        assertEquals("C", NavigationRouteBadges.findRail(listOf("中央線", "Osaka Metro"))?.code)
        assertEquals("", NavigationRouteBadges.findRail(listOf("中央線"))?.code)
        assertEquals("A", NavigationRouteBadges.findRail(listOf("都営浅草線"))?.code)
        assertEquals(0xFFE68324L, NavigationRouteBadges.findRail(listOf("東西線", "札幌市営地下鉄"))?.lineColor)
        assertNull(NavigationRouteBadges.findRail(listOf("東京駅 · 16番線")))
    }

    @Test fun doesNotLabelAnAmbiguousPairOfDistances() {
        val state = NavigationParser.parse(
            "com.google.android.apps.maps", "経路案内", "国道20号", "12分 · 200 m · 4.2 km",
            category = Notification.CATEGORY_NAVIGATION,
            progressTracker = NavigationProgressTracker(),
        )!!
        assertEquals(DrivingDistances(), state.drivingDistances)
    }

    @Test fun distinguishesRoadShieldsFromOtherNumbersAndRetainsTurnDirection() {
        val state = NavigationParser.parse(
            "com.google.android.apps.maps", "200 m", "左折 · 津久井広域道路（県道６５号）", "12分 · 4.2 km",
            category = Notification.CATEGORY_NAVIGATION,
            progressTracker = NavigationProgressTracker(),
        )!!
        assertEquals(NavigationManeuver.TurnLeft, state.maneuver)
        assertEquals(NavigationRouteKind.PrefecturalRoad, state.routeBadge?.kind)
        assertEquals("65", state.routeBadge?.code)
        assertEquals(NavigationRouteKind.NationalRoad, NavigationRouteBadges.findRoad(listOf("国道20号"))?.kind)
        assertNull(NavigationRouteBadges.findRoad(listOf("国道 200 m 手前")))
        assertNull(NavigationRouteBadges.findRoad(listOf("国道20号・県道15号")))
    }

    @Test fun showsRouteDistanceWhenGoogleMapsHasANextTurnAtZeroMeters() {
        val state = NavigationParser.parse(
            packageName = "com.google.android.apps.maps",
            title = "0 m",
            text = "西に進む",
            subText = "9 分 · 650 m · 19:23到着予定",
            category = Notification.CATEGORY_NAVIGATION,
            progressTracker = NavigationProgressTracker(),
        )!!
        assertEquals("9分", state.compactPrimary)
        assertEquals("650m", state.compactSecondary)
        assertEquals("650 m", state.secondaryMetric)
        assertEquals(NavigationManeuver.Straight, state.maneuver)
        assertEquals("19:23 着", state.arrivalTime)
    }

    @Test fun recognizesFlightInformationWithoutInferringAHeading() {
        val state = NavigationParser.parse(
            packageName = "com.google.android.apps.maps",
            title = "航空便",
            text = "成田空港 → 新千歳空港",
            subText = "1時間15分 · 510 km",
            category = Notification.CATEGORY_NAVIGATION,
            progressTracker = NavigationProgressTracker(),
        )!!
        assertEquals(NavigationTransportMode.Flight, state.transportMode)
        assertEquals("1時間15分", state.compactPrimary)
        assertNull(state.maneuver.directionLabel)
    }

    @Test fun usesExplicitDirectionsFromNotificationImageDescriptions() {
        val state = NavigationParser.parse(
            packageName = "com.google.android.apps.maps",
            title = "300 m",
            text = "次の道路",
            subText = "",
            category = Notification.CATEGORY_NAVIGATION,
            maneuverDescriptions = listOf("turn right"),
            progressTracker = NavigationProgressTracker(),
        )!!
        assertEquals("右折", state.maneuver.directionLabel)
        assertNull(NavigationParser.detectManeuver("Head Office").directionLabel)
    }

    @Test fun parsesGoogleMapsDrivingNavigationWithBothDurationAndDistance() {
        val state = NavigationParser.parse(
            packageName = "com.google.android.apps.maps",
            title = "200 m",
            text = "左折 · 明治通り",
            subText = "12分 · 4.2 km · 15:20到着",
            ongoing = true,
            category = Notification.CATEGORY_NAVIGATION,
            progressTracker = NavigationProgressTracker(),
        )
        assertNotNull(state)
        assertEquals(NavigationLegType.TurnByTurn, state!!.legType)
        assertEquals(NavigationTransportMode.Car, state.transportMode)
        assertEquals("12分", state.compactPrimary)
        assertEquals("200m", state.compactSecondary)
        assertEquals("12分", state.headline)
        assertEquals("200 m · 4.2 km", state.secondaryMetric)
        assertEquals(DrivingDistances("200 m", "4.2 km"), state.drivingDistances)
        assertEquals("左折 · 明治通り", state.placeName)
        assertEquals(NavigationManeuver.TurnLeft, state.maneuver)
        assertEquals("15:20 着", state.arrivalTime)
    }

    @Test fun detectsWalkingFromSlowSpeedEvenWhenTurnTextHasStreetAndLeftTurn() {
        val state = NavigationParser.parse(
            packageName = "com.google.android.apps.maps",
            title = "150 m",
            text = "左折 · 明治通り",
            subText = "21 分 · 1.4 km · 15:20到着",
            ongoing = true,
            category = Notification.CATEGORY_NAVIGATION,
            progressTracker = NavigationProgressTracker(),
        )
        assertNotNull(state)
        assertEquals(NavigationTransportMode.Walk, state!!.transportMode)
        assertEquals(NavigationManeuver.TurnLeft, state.maneuver)
        assertEquals("21分", state.compactPrimary)
        assertEquals("150m", state.compactSecondary)
    }

    @Test fun parsesRealGoogleMapsWalkToStationWithCustomViewTexts() {
        val state = NavigationParser.parse(
            packageName = "com.google.android.apps.maps",
            title = "東福山駅まで徒歩で移動",
            text = "山陽線 出発 4:55、5:35",
            subText = "",
            extraTexts = listOf("徒歩 21 分 (1.4 km)", "8:58 着"),
            ongoing = true,
            category = Notification.CATEGORY_NAVIGATION,
            progressTracker = NavigationProgressTracker(),
        )
        assertNotNull(state)
        assertEquals(NavigationLegType.WalkToStation, state!!.legType)
        assertEquals(NavigationTransportMode.Walk, state.transportMode)
        assertEquals("21分", state.compactPrimary)
        assertEquals("1.4km", state.compactSecondary)
        assertEquals("徒歩 21 分", state.headline)
        assertEquals("1.4 km", state.secondaryMetric)
        assertEquals("4:55 発", state.departureTime)
        assertEquals("8:58 着", state.arrivalTime)
    }

    @Test fun parsesShinkansenRouteAndLongDuration() {
        val state = NavigationParser.parse(
            packageName = "com.google.android.apps.maps",
            title = "東海道新幹線 のぞみ · 1時間25分",
            text = "新大阪駅 · 10:12 発",
            subText = "11:37 着",
            ongoing = true,
            progressTracker = NavigationProgressTracker(),
        )
        assertNotNull(state)
        assertEquals(NavigationLegType.TransitRide, state!!.legType)
        assertEquals(NavigationTransportMode.Shinkansen, state.transportMode)
        assertEquals("1時間25分", state.compactPrimary)
    }

    @Test fun parsesJapaneseTransitStopCount() {
        val state = NavigationParser.parse(
            packageName = "com.google.android.apps.maps",
            title = "山手線 · 3駅通過",
            text = "新宿駅で降車",
            subText = "残り 9分 · 15:24到着",
            ongoing = true,
            progressTracker = NavigationProgressTracker(),
        )
        assertNotNull(state)
        assertEquals(NavigationLegType.TransitRide, state!!.legType)
        assertEquals(NavigationTransportMode.Train, state.transportMode)
        assertEquals("あと3駅", state.compactPrimary)
        assertEquals("9分", state.compactSecondary)
        assertEquals("あと 3 駅", state.headline)
        assertEquals("新宿駅で降車", state.placeName)
        assertEquals("15:24 着", state.arrivalTime)
    }

    @Test fun ignoresNonNavigationMapsNotifications() {
        val sharing = NavigationParser.parse(
            packageName = "com.google.android.apps.maps",
            title = "位置情報を共有中",
            text = "リアルタイムで共有しています",
            subText = "",
            ongoing = true,
        )
        assertNull(sharing)
    }

    @Test fun progressTrackerAdvancesAsRemainingDistanceAndStopsDecrease() {
        val tracker = NavigationProgressTracker()
        val p1 = tracker.compute("s1", null, null, null, 600f, 1000f, 15f, null).first
        val p2 = tracker.compute("s1", null, null, null, 605f, 500f, 8f, null).first
        val p3 = tracker.compute("s1", null, null, null, 612f, 100f, 2f, null).first
        assertTrue(p1 < p2)
        assertTrue(p2 < p3)
        assertEquals(0.5f, p2, 0.02f)
        assertEquals(0.9f, p3, 0.02f)

        val clockHalf = NavigationProgressTracker.computeClockProgress(10 * 60, 11 * 60, 10 * 60 + 30f)
        assertEquals(0.5f, clockHalf!!, 0.01f)
    }

    @Test fun displayPolicyHidesOverlayOnlyWhenActiveMapIsForeground() {
        val maps = "com.google.android.apps.maps"
        val state = IslandState(overlay = true, navigation = NavigationState(active = true, packageName = maps))
        assertFalse(DisplayPolicy.show(state.copy(foregroundPackage = maps)))
        assertTrue(DisplayPolicy.show(state.copy(foregroundPackage = "com.spotify.music")))
        assertFalse(DisplayPolicy.show(state.copy(foregroundPackage = DisplayPolicy.PAYPAY)))
    }

    @Test
    fun matchesJapaneseAndEnglishExitActionLabels() {
        assertTrue(NavigationParser.matchesExitLabel("経路案内を終了"))
        assertTrue(NavigationParser.matchesExitLabel("ナビを終了"))
        assertTrue(NavigationParser.matchesExitLabel("Exit navigation"))
        assertTrue(NavigationParser.matchesExitLabel("Stop"))
        assertFalse(NavigationParser.matchesExitLabel("ミュート"))
        assertFalse(NavigationParser.matchesExitLabel("音声案内"))
    }

    @Test
    fun extractsFlightAirportCodesAndFallbackTokensForGoogleMaps() {
        val jpFlight = NavigationParser.parse(
            packageName = "com.google.android.apps.maps",
            title = "航空便",
            text = "成田空港 → 新千歳空港",
            subText = "1時間15分 · 510 km · 14:00発 · 15:35着",
            category = Notification.CATEGORY_NAVIGATION,
            progressTracker = NavigationProgressTracker(),
        )!!
        assertEquals(NavigationTransportMode.Flight, jpFlight.transportMode)
        assertEquals("NRT", jpFlight.originCode)
        assertEquals("CTS", jpFlight.destinationCode)
        assertEquals("NRT" to "CTS", flightEndpointTokens(jpFlight))

        val enFlight = NavigationParser.parse(
            packageName = "com.google.android.apps.maps",
            title = "Flight to SFO",
            text = "PDX → SFO",
            subText = "1 hr 29 min · Depart 9:30 · 10:59 ETA",
            category = Notification.CATEGORY_NAVIGATION,
            progressTracker = NavigationProgressTracker(),
        )!!
        assertEquals(NavigationTransportMode.Flight, enFlight.transportMode)
        assertEquals("PDX", enFlight.originCode)
        assertEquals("SFO", enFlight.destinationCode)
        assertEquals("9:30 発", enFlight.departureTime)
        assertEquals("10:59 着", enFlight.arrivalTime)

        val timeOnlyFlight = jpFlight.copy(originCode = "", destinationCode = "")
        assertEquals("14:00" to "15:35", flightEndpointTokens(timeOnlyFlight))
    }

    @Test
    fun parsesEnglishShinkansenAndTracksInitialStopsForTrainNodes() {
        val shinkansen = NavigationParser.parse(
            packageName = "com.google.android.apps.maps",
            title = "Nozomi · 1 hr 25 min",
            text = "Tokyo Station · Depart 10:12",
            subText = "Arrive 11:37 · 240 km",
            category = Notification.CATEGORY_NAVIGATION,
            progressTracker = NavigationProgressTracker(),
        )!!
        assertEquals(NavigationTransportMode.Shinkansen, shinkansen.transportMode)
        assertEquals("10:12 発", shinkansen.departureTime)
        assertEquals("11:37 着", shinkansen.arrivalTime)

        val tracker = NavigationProgressTracker()
        val s1 = NavigationParser.parse(
            packageName = "com.google.android.apps.maps",
            title = "Yamanote Line · 5 stops",
            text = "Get off at Shinjuku",
            subText = "12 min",
            category = Notification.CATEGORY_NAVIGATION,
            progressTracker = tracker,
        )!!
        val s2 = NavigationParser.parse(
            packageName = "com.google.android.apps.maps",
            title = "Yamanote Line · 2 stops",
            text = "Get off at Shinjuku",
            subText = "5 min",
            category = Notification.CATEGORY_NAVIGATION,
            progressTracker = tracker,
        )!!
        assertEquals(NavigationTransportMode.Train, s2.transportMode)
        assertEquals(5, s1.initialStops)
        assertEquals(5, s2.initialStops)
        assertEquals(2, s2.remainingStops)
        assertEquals(5, trainStationNodeCount(s2.initialStops, s2.remainingStops))
    }

    @Test
    fun simulatedNotificationStepsAdvanceProgressThroughParser() {
        val variants = listOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9)
        for (variant in variants) {
            val tracker = NavigationProgressTracker()
            val count = NavigationParser.simulationStepCount(variant)
            assertTrue("Expected multiple steps for variant $variant", count >= 3)
            val first = NavigationParser.simulateNotificationStep(variant, 0, tracker)
            val last = NavigationParser.simulateNotificationStep(variant, count - 1, tracker)
            assertTrue(first.active)
            assertTrue(first.demo)
            assertEquals(variant, first.demoVariant)
            assertEquals(0f, first.progress, 0.001f)
            assertEquals(1f, last.progress, 0.001f)
        }
    }

    @Test
    fun detectsExpresswayAndTollRoadBadges() {
        val expwy = NavigationRouteBadges.findRoad(listOf("直進 · 東名高速道路 (E1)"))
        assertEquals(NavigationRouteKind.Expressway, expwy?.kind)
        assertEquals("E1", expwy?.code)

        val toll = NavigationRouteBadges.findRoad(listOf("斜め右 · 東京湾アクアライン有料道路"))
        assertEquals(NavigationRouteKind.TollRoad, toll?.kind)
        assertEquals("有料", toll?.code)
    }

    @Test
    fun collapsedHighwayAndTollSignsUseLegibleGlyphAndWidth() {
        val expwy = NavigationRouteBadge(NavigationRouteKind.Expressway, "東名高速", "E1")
        val expwyCjk = NavigationRouteBadge(NavigationRouteKind.Expressway, "高速道路", "高速")
        val toll = NavigationRouteBadge(NavigationRouteKind.TollRoad, "有料道路", "有料")
        val national = NavigationRouteBadge(NavigationRouteKind.NationalRoad, "国道20号", "20")

        assertTrue(navigationRouteGlyphFraction(expwy, expanded = false) >= 0.50f)
        assertTrue(navigationRouteGlyphFraction(expwyCjk, expanded = false) >= 0.45f)
        assertTrue(navigationRouteGlyphFraction(toll, expanded = false) >= 0.45f)
        assertTrue(navigationRouteMarkWidth(expwy, 22f, expanded = false) > navigationRouteMarkWidth(national, 22f, expanded = false))
        assertTrue(navigationRouteMarkWidth(toll, 22f, expanded = false) >= 22f * 1.4f)
    }

    @Test
    fun navigationSimulationAdvancesDeterministicallyAndHonorsExplicitProgress() {
        var sim = NavigationSimulation(variant = 8, running = false, progress = 0f)
        sim = sim.toggle()
        assertTrue(sim.running)

        // Smooth advance across trip duration to arrival (1.0f)
        repeat(60) { sim = sim.advance(200L) }
        assertEquals(1f, sim.progress, 0.001f)
        assertTrue(sim.running)

        val arrived = NavigationSimulationEngine.buildState(sim.variant, sim.progress)
        assertTrue(arrived.hasExplicitProgress)
        assertEquals(1f, NavigationProgressTracker.liveProgress(arrived, arrived.updatedAtMs + 30_000L), 0.001f)

        // Arrival hold keeps progress at 1.0f until ArrivalHoldMs elapses, then cleanly restarts at 0.0f
        sim = sim.advance(500L)
        assertEquals(1f, sim.progress, 0.001f)
        repeat(4) { sim = sim.advance(500L) }
        assertEquals(0f, sim.progress, 0.001f)

        // Manual step pauses auto-run and jumps cleanly between waypoints
        val stepped = sim.stepNext()
        assertFalse(stepped.running)
        assertTrue(stepped.progress > 0f && stepped.progress < 1f)
    }

    @Test
    fun extractsFlightNumberAndDistancePartsForFlightHeroLayout() {
        val flight = NavigationParser.demoState(4)
        assertEquals("HND" to "CTS", flightEndpointTokens(flight))
        assertEquals("JAL 501", flightNumberOrSubtitle(flight))
        assertEquals("820" to "km", flightDistanceParts(flight))
        assertEquals("6:25", formatClockTime(6, 25, is24Hour = true))
        assertEquals("6:25 AM", formatClockTime(6, 25, is24Hour = false))
        assertEquals("2:00 PM", formatClockTime(14, 0, is24Hour = false))
    }
}
