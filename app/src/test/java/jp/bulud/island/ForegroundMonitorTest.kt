package jp.bulud.island

import org.junit.Assert.*
import org.junit.Test

class ForegroundMonitorTest {
    private val ignored = setOf("com.android.systemui", "com.google.android.inputmethod.latin")

    @Test fun exitFromPaymentIgnoresSameOrOlderEventsAndSystemUi() {
        val events = listOf(
            ForegroundEvent("com.android.launcher3", 900L),
            ForegroundEvent(DisplayPolicy.PAYPAY, 1000L),
            ForegroundEvent("com.android.systemui", 1200L),
            ForegroundEvent("com.google.android.inputmethod.latin", 1300L),
        )
        assertNull(ForegroundEventSelector.exitFromPayment(events, suspendedAtMs = 1050L, ignoredPackages = ignored))
    }

    @Test fun exitFromPaymentDetectsLatestAppAfterPayPay() {
        val events = listOf(
            ForegroundEvent(DisplayPolicy.PAYPAY, 1000L),
            ForegroundEvent("com.android.launcher3", 1500L),
            ForegroundEvent("com.spotify.music", 1800L),
        )
        val exit = ForegroundEventSelector.exitFromPayment(events, suspendedAtMs = 1020L, ignoredPackages = ignored)
        assertEquals(ForegroundEvent("com.spotify.music", 1800L), exit)
    }

    @Test fun exitFromPaymentRespectsNewerPayPayResumeOverOlderOtherApp() {
        val events = listOf(
            ForegroundEvent("com.android.launcher3", 1100L),
            ForegroundEvent(DisplayPolicy.PAYPAY, 1200L),
        )
        assertNull(ForegroundEventSelector.exitFromPayment(events, suspendedAtMs = 1000L, ignoredPackages = ignored))
    }

    @Test fun latestAfterSkipsIgnoredAndSelectsNewest() {
        val events = listOf(
            ForegroundEvent("com.android.launcher3", 1000L),
            ForegroundEvent(DisplayPolicy.PAYPAY, 1200L),
            ForegroundEvent("com.android.systemui", 1300L),
        )
        assertEquals(
            ForegroundEvent(DisplayPolicy.PAYPAY, 1200L),
            ForegroundEventSelector.latestAfter(events, afterMs = 1000L, ignoredPackages = ignored),
        )
        assertNull(ForegroundEventSelector.latestAfter(events, afterMs = 1200L, ignoredPackages = ignored))
    }
}
