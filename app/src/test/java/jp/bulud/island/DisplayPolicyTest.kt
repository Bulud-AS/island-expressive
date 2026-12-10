package jp.bulud.island

import org.junit.Assert.*
import org.junit.Test

class DisplayPolicyTest {
    private val music = IslandState(overlay = true, sourcePackage = "music.app")

    @Test fun payPayNeverShowsIsland() {
        assertFalse(DisplayPolicy.show(music.copy(foregroundPackage = DisplayPolicy.PAYPAY)))
    }
    @Test fun islandAutoResumesOnHomeOrOtherApp() {
        for (app in listOf("launcher.app", "jp.bulud.island", "com.android.settings")) {
            assertTrue(DisplayPolicy.show(music.copy(foregroundPackage = app)))
        }
    }
    @Test fun sourceAndDisabledBehaviorArePreserved() {
        assertFalse(DisplayPolicy.show(music.copy(overlay = false)))
        assertFalse(DisplayPolicy.show(music.copy(foregroundPackage = "music.app")))
        assertTrue(DisplayPolicy.show(music.copy(foregroundPackage = "launcher.app")))
    }
    @Test fun disappearsWhenLastActivityEndsAndReturnsForTheNextOne() {
        val idle = IslandState(overlay = true, charging = true)
        val timer = ClockActivity(ClockKind.Timer, "timer", true, 60_000L, 1_000L)
        assertFalse(DisplayPolicy.show(idle))
        assertTrue(DisplayPolicy.show(idle.copy(clocks = listOf(timer))))
        assertFalse(DisplayPolicy.show(idle.copy(preview = IslandPreview()).forDisplay()))
        assertTrue(DisplayPolicy.show(idle.copy(preview = IslandPreview(music = IslandPreview.Music())).forDisplay()))
        assertTrue(DisplayPolicy.show(idle.copy(chargingBanner = ChargingBanner(watts = 18.4))))
        assertFalse(DisplayPolicy.show(idle))
    }
    @Test fun paymentAppMatchIsExact() {
        assertTrue(DisplayPolicy.paymentForeground(DisplayPolicy.PAYPAY))
        assertFalse(DisplayPolicy.paymentForeground("jp.co.yahoo.android.paypayfleamarket"))
        assertFalse(DisplayPolicy.paymentForeground(DisplayPolicy.PAYPAY + ".other"))
    }

    @Test fun nfcShowsWhenIdleAndRetainsUnderlyingActivities() {
        val idle = IslandState(overlay = true)
        val notice = NfcNotice.demo(nowMs = 100L)
        assertTrue(DisplayPolicy.show(idle.copy(nfc = notice)))
        assertFalse(DisplayPolicy.show(idle))
        val underlying = music.copy(preview = IslandPreview(music = IslandPreview.Music()))
        val interrupted = underlying.copy(nfc = notice).forDisplay()
        assertSame(notice, interrupted.nfc)
        assertEquals(underlying.forDisplay().activeFeatures(), interrupted.activeFeatures())
        assertFalse(DisplayPolicy.show(interrupted.copy(foregroundPackage = DisplayPolicy.PAYPAY)))
    }

    @Test fun bluetoothShowsTemporarilyEvenWithoutAnUnderlyingActivity() {
        val idle = IslandState(overlay = true)
        val notice = BluetoothNotice("イヤホン", batteryPercent = 0, startedAtMs = 100L)
        val connected = idle.withBluetoothNotice(notice)
        assertTrue(DisplayPolicy.show(connected))
        assertFalse(DisplayPolicy.show(connected.copy(bluetoothNotice = null)))
        assertEquals(notice.expiresAtMs, notice.copy(batteryPercent = null).expiresAtMs)
    }

    @Test fun bluetoothRetainsActivitiesAndYieldsToPayment() {
        val notice = BluetoothNotice("イヤホン", startedAtMs = 100L)
        val underlay = music.copy(preview = IslandPreview(music = IslandPreview.Music()))
        val connected = underlay.withBluetoothNotice(notice).forDisplay()
        assertEquals(underlay.forDisplay().activeFeatures(), connected.activeFeatures())
        val paying = underlay.copy(nfc = NfcNotice.demo(nowMs = 100L))
        assertSame(paying, paying.withBluetoothNotice(notice))
    }

    @Test fun bluetoothModelsFollowAvailableDeviceInformation() {
        assertEquals(BluetoothKind.Headphones, bluetoothKind("AirPods Max", BluetoothKind.Audio))
        assertEquals(BluetoothKind.Earbuds, bluetoothKind("AirPods Pro", BluetoothKind.Headphones))
        assertEquals(BluetoothKind.Earbuds, bluetoothKind("Nothing Ear (3)", BluetoothKind.Audio))
        assertEquals(BluetoothKind.Earbuds, bluetoothKind("Nothing Ear (open)", BluetoothKind.Other))
        assertEquals(BluetoothKind.Earbuds, bluetoothKind("EarFun Air Pro 4", BluetoothKind.Audio))
        assertEquals(BluetoothKind.Earbuds, bluetoothKind("CMF Buds Pro 2", BluetoothKind.Audio))
        assertEquals(BluetoothKind.Speaker, bluetoothKind("Portable audio", BluetoothKind.Speaker))
        assertEquals(BluetoothKind.Speaker, bluetoothKind("JBL Flip 6", BluetoothKind.Audio))
        assertEquals(BluetoothKind.Speaker, bluetoothKind("Bose SoundLink Flex", BluetoothKind.Audio))
        assertEquals(BluetoothKind.Speaker, bluetoothKind("SRS-XB23", BluetoothKind.Audio))
        assertEquals(BluetoothKind.Other, bluetoothKind("Bluetooth Keyboard", BluetoothKind.Other))
        assertEquals(BluetoothKind.Other, bluetoothKind("Gear Watch", BluetoothKind.Other))
        assertEquals(BluetoothKind.Audio, bluetoothKind("BT Audio", BluetoothKind.Audio))
    }

    @Test fun bluetoothProfileAndAudioRouteShareOneConnection() {
        val signals = BluetoothConnectionSignals()
        assertTrue(signals.add("earbuds", "le-audio", audio = true))
        assertFalse(signals.add("earbuds", "acl:2"))
        assertFalse(signals.addAudio("earbuds", "output:4"))
        assertFalse(signals.remove("earbuds", "acl:2"))
        assertFalse(signals.remove("earbuds", "le-audio"))
        assertTrue(signals.remove("earbuds", "output:4"))
        assertTrue(signals.addAudio("earbuds", "output:7"))
    }

    @Test fun backgroundBleAclDoesNotSuppressAudioReconnectAndUnspecifiedAclDisconnectClearsAll() {
        val signals = BluetoothConnectionSignals()
        // Companion app / Fast Pair opens BLE ACL first
        assertTrue(signals.add("earbuds", "acl:2", audio = false))
        // Audio profile connects later -> must still trigger first audio signal
        assertTrue(signals.addAudio("earbuds", "a2dp"))
        assertFalse(signals.addAudio("earbuds", "output:9"))
        // Audio disconnects while BLE ACL stays alive
        assertFalse(signals.remove("earbuds", "a2dp"))
        assertFalse(signals.remove("earbuds", "output:9"))
        assertFalse(signals.hasAudio("earbuds"))
        assertTrue(signals.hasAny("earbuds"))
        // Next time earbuds connect for audio, it triggers again
        assertTrue(signals.addAudio("earbuds", "le-audio"))
        // Unspecified transport ACL disconnect clears acl:2 cleanly without touching audio
        assertFalse(signals.removeMatching("earbuds", "acl:"))
        assertTrue(signals.remove("earbuds", "le-audio"))
        assertFalse(signals.hasAny("earbuds"))
    }

    @Test fun onboardingRequiresConnectionsAndTopOverlayBeforeSkippingOrAdvancing() {
        assertFalse(onboardingConnectionsReady(
            hasListener = true, hasAudio = false, hasBluetooth = true, requireBluetooth = true,
            hasNotifications = true, requireNotifications = true, hasUsageAccess = true,
        ))
        assertFalse(onboardingConnectionsReady(
            hasListener = true, hasAudio = true, hasBluetooth = false, requireBluetooth = true,
            hasNotifications = true, requireNotifications = true, hasUsageAccess = true,
        ))
        assertFalse(onboardingConnectionsReady(
            hasListener = true, hasAudio = true, hasBluetooth = true, requireBluetooth = true,
            hasNotifications = false, requireNotifications = true, hasUsageAccess = true,
        ))
        assertTrue(onboardingConnectionsReady(
            hasListener = true, hasAudio = true, hasBluetooth = false, requireBluetooth = false,
            hasNotifications = false, requireNotifications = false, hasUsageAccess = true,
        ))
        assertTrue(onboardingConnectionsReady(
            hasListener = true, hasAudio = true, hasBluetooth = true, requireBluetooth = true,
            hasNotifications = true, requireNotifications = true, hasUsageAccess = true,
        ))
        assertFalse(onboardingConnectionsReady(
            hasListener = true, hasAudio = true, hasBluetooth = true, requireBluetooth = true,
            hasNotifications = true, requireNotifications = true, hasUsageAccess = false,
        ))
        for (page in 0..OnboardingFinalStep) {
            assertFalse(canSkipOnboarding(page, hasTopOverlay = false, connectionsReady = true))
            assertFalse(canSkipOnboarding(page, hasTopOverlay = true, connectionsReady = false))
        }
        assertFalse(canAdvanceFromOnboardingTopOverlay(hasTopOverlay = false))
        assertTrue(canAdvanceFromOnboardingTopOverlay(hasTopOverlay = true))
        assertTrue(canSkipOnboarding(0, hasTopOverlay = true, connectionsReady = true))
        assertFalse(canSkipOnboarding(OnboardingConnectionsStep, hasTopOverlay = true, connectionsReady = true))
        assertFalse(canSkipOnboarding(OnboardingTopOverlayStep, hasTopOverlay = true, connectionsReady = true))
        assertFalse(canSkipOnboarding(OnboardingAdvancedStep, hasTopOverlay = true, connectionsReady = true))
        assertTrue(canSkipOnboarding(OnboardingFinalStep, hasTopOverlay = true, connectionsReady = true))
    }

    @Test fun progressiveStatusBarHidingMatchesLeftAndRightClearance() {
        // Plenty of room on both sides -> keep clock, wifi, mobile, battery
        assertEquals(
            0,
            StatusBarControl.overlapHideFlags(
                leftClearanceDp = 110f, rightClearanceDp = 130f,
                showClockSeconds = true, showBatteryPercent = true, hasCellularIcon = true,
            ),
        )
        // Cellular + battery% device: right clearance 100dp overlaps Wi-Fi (<118dp) but clears mobile (94dp)
        assertEquals(
            StatusBarControl.FLAG_HIDE_WIFI,
            StatusBarControl.overlapHideFlags(
                leftClearanceDp = 110f, rightClearanceDp = 100f,
                showClockSeconds = true, showBatteryPercent = true, hasCellularIcon = true,
            ),
        )
        // Narrower right clearance 80dp overlaps both Wi-Fi and mobile (<94dp) but keeps battery (64dp)
        assertEquals(
            StatusBarControl.FLAG_HIDE_WIFI or StatusBarControl.FLAG_HIDE_MOBILE,
            StatusBarControl.overlapHideFlags(
                leftClearanceDp = 110f, rightClearanceDp = 80f,
                showClockSeconds = true, showBatteryPercent = true, hasCellularIcon = true,
            ),
        )
        // Wi-Fi-only device (no SIM) with battery% + clock seconds (like M08):
        // right clearance 99dp keeps both Wi-Fi and battery (wifiThreshold = 88dp)
        assertEquals(
            0,
            StatusBarControl.overlapHideFlags(
                leftClearanceDp = 93f, rightClearanceDp = 99f,
                showClockSeconds = true, showBatteryPercent = true, hasCellularIcon = false,
            ),
        )
        // Slightly wider Island on Wi-Fi-only device: left 80dp overlaps seconds clock (<88dp), right 75dp overlaps Wi-Fi (<88dp)
        assertEquals(
            StatusBarControl.FLAG_HIDE_CLOCK or StatusBarControl.FLAG_HIDE_WIFI,
            StatusBarControl.overlapHideFlags(
                leftClearanceDp = 80f, rightClearanceDp = 75f,
                showClockSeconds = true, showBatteryPercent = true, hasCellularIcon = false,
            ),
        )
        // Very wide Island overlaps battery too (<64dp)
        assertEquals(
            StatusBarControl.FLAG_HIDE_CLOCK or StatusBarControl.FLAG_HIDE_WIFI or StatusBarControl.FLAG_HIDE_BATTERY,
            StatusBarControl.overlapHideFlags(
                leftClearanceDp = 50f, rightClearanceDp = 50f,
                showClockSeconds = false, showBatteryPercent = true, hasCellularIcon = false,
            ),
        )
    }
}
