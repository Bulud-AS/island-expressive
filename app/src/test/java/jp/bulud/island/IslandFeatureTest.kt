package jp.bulud.island

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IslandFeatureTest {
    private val timer = ClockActivity(ClockKind.Timer, "timer", true, 195_000L, 1_000L)
    private val active = IslandFeatures(
        listOf(IslandFeature.Navigation, IslandFeature.Timer, IslandFeature.Music, IslandFeature.Stopwatch),
        charging = false,
    )

    @Test
    fun selectedCompanionRemainsPrimaryWhileAvailable() {
        assertEquals(IslandFeature.Navigation, active.primary(null))
        assertEquals(IslandFeature.Timer, active.companion(null))
        assertEquals(IslandFeature.Timer, active.primary(IslandFeature.Timer))
        assertEquals(IslandFeature.Navigation, active.companion(IslandFeature.Timer))
    }

    @Test
    fun chargingTemporarilyReplacesPrimaryAndKeepsOnlyMusic() {
        val selected = IslandFeature.Timer
        val charging = active.copy(charging = true)
        assertEquals(IslandFeature.Charging, charging.primary(selected))
        assertEquals(IslandFeature.Music, charging.companion(selected))
        assertEquals(selected, active.primary(selected))
    }

    @Test
    fun unavailablePrimaryFallsBackToActiveFeature() {
        val withoutTimer = active.copy(regular = active.regular - IslandFeature.Timer)
        assertEquals(IslandFeature.Navigation, withoutTimer.primary(IslandFeature.Timer))
    }

    @Test
    fun switchingPreservesThePreviousPrimaryAsTheCompanionWhileItIsAvailable() {
        assertEquals(IslandFeature.Stopwatch, active.companion(IslandFeature.Navigation, IslandFeature.Stopwatch))
        val withoutStopwatch = active.copy(regular = active.regular - IslandFeature.Stopwatch)
        assertEquals(IslandFeature.Timer, withoutStopwatch.companion(IslandFeature.Navigation, IslandFeature.Stopwatch))
    }

    @Test
    fun ringingTakesPriorityOverNavigationTimerAndCharging() {
        val sample = IslandPreview(
            charging = ChargingBanner(watts = 18.4),
            navigation = NavigationState(active = true),
            clocks = listOf(timer),
            music = IslandPreview.Music(),
            call = CallActivity.sample(1_000L),
        )
        val features = IslandState(preview = sample).forDisplay().activeFeatures()
        assertEquals(IslandFeature.Call, features.primary(null))
        assertEquals(IslandFeature.Navigation, features.companion(null))
        assertFalse(features.charging)
    }

    @Test
    fun ongoingCallRanksBelowTimerAndAboveMusic() {
        val sample = IslandPreview(
            clocks = listOf(timer),
            music = IslandPreview.Music(),
            call = CallActivity.sample(1_000L).copy(phase = CallPhase.Ongoing, connectedAtMs = 2_000L),
        )
        val features = IslandState(preview = sample).forDisplay().activeFeatures()
        assertEquals(listOf(IslandFeature.Timer, IslandFeature.Call, IslandFeature.Music), features.regular)
        assertEquals(IslandFeature.Call, features.companion(null))
    }

    @Test
    fun nativeDialerInForegroundOwnsTheCallDisplay() {
        val dialer = "com.google.android.dialer"
        val state = IslandState(
            call = CallActivity("ring", CallPhase.Ringing, sourcePackage = dialer),
            foregroundPackage = dialer,
        )
        assertTrue(state.activeFeatures().regular.isEmpty())
    }
}
