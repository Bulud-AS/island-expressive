package jp.bulud.island

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NfcAnimationTest {
    @Test
    fun callCanShareCameraSuctionWhileKeepingItsCardOpaqueUntilTheEnd() {
        val target = androidx.compose.ui.geometry.Offset(0f, -24f)
        val seed = androidx.compose.ui.geometry.Offset(0.06f, 0.08f)
        val mid = cameraIslandExitState(270f, 0f, CameraIslandExitMillis, target, seed, containerFadeStart = 0.84f)
        assertEquals(1f, mid.containerAlpha, 0.0001f)
        assertTrue(mid.scaleX < 0.6f)
        val end = cameraIslandExitState(CameraIslandExitMillis, 0f, CameraIslandExitMillis, target, seed, containerFadeStart = 0.84f)
        assertEquals(0f, end.containerAlpha, 0.0001f)
        assertEquals(target.y, end.translationY, 0.01f)
    }
    @Test fun interruptingAnotherIslandLeavesTheFullNfcPresentationDuration() {
        val original = NfcNotice.demo(nowMs = 100L)
        val interrupting = original.interruptingIsland()
        assertEquals(0L, original.handoffMillis)
        assertEquals(NfcIslandHandoffMillis, interrupting.handoffMillis)
        assertEquals(original.expiresAtMs + NfcIslandHandoffMillis, interrupting.expiresAtMs)
    }

    @Test fun cardMakesFourTurnsWhileSlowingFromTenTurnsPerSecond() {
        assertEquals(4f, nfcCardTurnsRemaining(0f), 0.0001f)
        assertEquals(10f, (nfcCardTurnsRemaining(0f) - nfcCardTurnsRemaining(1f)) * 1_000f, 0.01f)
        val intervals = (0..800 step 20).map { nfcCardTurnsRemaining(it.toFloat()) }
            .zipWithNext { earlier, later -> earlier - later }
        intervals.zipWithNext().forEach { (earlier, later) ->
            assertTrue(later > 0f && later < earlier)
        }
        assertEquals(0f, nfcCardTurnsRemaining(800f), 0.0001f)
        assertEquals(0f, nfcCardTurnsRemaining(1_000f), 0.0001f)
        assertEquals(1f, nfcCardArrival(800f), 0.0001f)
    }

    @Test fun cardExitsUpwardWhileShrinkingBlurringAndFadingInSyncWithAmountReveal() {
        val before = nfcCardExitVisual(NfcCardExitStartMillis, travelPx = 100f)
        assertEquals(0f, before.translationY, 0.0001f)
        assertEquals(1f, before.scale, 0.0001f)
        assertEquals(1f, before.alpha, 0.0001f)
        assertEquals(0f, before.blurFraction, 0.0001f)

        val midTime = NfcCardExitStartMillis + NfcCardExitMillis * 0.5f
        val mid = nfcCardExitVisual(midTime, travelPx = 100f)
        assertTrue("Card should move upward", mid.translationY < -10f)
        assertTrue("Card should shrink", mid.scale in 0.56f..0.95f)
        assertTrue("Card should fade", mid.alpha in 0.05f..0.95f)
        assertTrue("Card should blur out", mid.blurFraction > 0.2f)

        val end = nfcCardExitVisual(NfcCardExitStartMillis + NfcCardExitMillis, travelPx = 100f)
        assertEquals(-100f, end.translationY, 0.0001f)
        assertEquals(0.56f, end.scale, 0.0001f)
        assertEquals(0f, end.alpha, 0.0001f)
        assertEquals(1f, end.blurFraction, 0.0001f)

        assertEquals(0f, nfcAmountRevealProgress(NfcAmountRevealStartMillis), 0.0001f)
        val overlapReveal = nfcAmountRevealProgress(midTime)
        assertTrue("Amount should start revealing while card is still exiting", overlapReveal > 0f && overlapReveal < 1f)
        assertEquals(1f, nfcAmountRevealProgress(NfcReducedTimeMillis), 0.0001f)
    }

    @Test fun paymentOptionsClampCornerRadiusAndFormatOffsetsClearly() {
        val smallLargeRadius = PaymentIslandOptions(
            shape = PaymentBackground.Standard,
            sizeDp = 96f,
            cornerRadiusDp = 72f,
        )
        assertEquals(48f, smallLargeRadius.effectiveCornerRadiusDp, 0.0001f)
        assertEquals(0f, snapPaymentHorizontalOffset(1.2f), 0.0001f)
        assertEquals(0f, snapPaymentHorizontalOffset(-1.5f), 0.0001f)
        assertEquals(24f, snapPaymentHorizontalOffset(24f), 0.0001f)
        assertEquals("中央", formatPaymentHorizontalOffset(0f))
        assertEquals("左 18 dp", formatPaymentHorizontalOffset(-18f))
        assertEquals("右 22 dp", formatPaymentHorizontalOffset(22f))
        assertEquals(0f, snapPaymentVerticalOffset(-1.4f), 0.0001f)
        assertEquals(-24f, snapPaymentVerticalOffset(-24f), 0.0001f)
        assertEquals("標準", formatPaymentVerticalOffset(0f))
        assertEquals("-24 dp", formatPaymentVerticalOffset(-24f))
        assertEquals("+40 dp", formatPaymentVerticalOffset(40f))
    }

    @Test fun paymentPlacementSupportsNegativeVerticalOffsetWithMinimumVisibleHeight() {
        val density = 3f
        val raised = resolvePaymentPlacement(
            options = PaymentIslandOptions(sizeDp = 136f, offsetXDp = 0f, offsetYDp = -30f),
            screenWidthPx = 1080,
            maxWidthPx = 1080,
            maxHeightPx = 1200,
            density = density,
            anchorXPx = 540f,
            anchorYPx = 60f,
            windowTopPx = 0,
            baseTopOffsetPx = 24,
            compactHeightPx = 144,
            cameraGapPx = 9,
            cameraLeftPx = 500,
            cameraRightPx = 580,
            cameraBottomPx = 110,
        )
        assertEquals(-66, raised.topPx)
        assertTrue("Camera clearance adjusts when shifted higher", raised.cameraClearancePx > 0)

        val extremeUp = resolvePaymentPlacement(
            options = PaymentIslandOptions(sizeDp = 96f, offsetXDp = 0f, offsetYDp = -80f),
            screenWidthPx = 1080,
            maxWidthPx = 1080,
            maxHeightPx = 1200,
            density = density,
            anchorXPx = 540f,
            anchorYPx = 60f,
            windowTopPx = 0,
            baseTopOffsetPx = 0,
            compactHeightPx = 144,
            cameraGapPx = 9,
        )
        assertEquals("At least 72dp remains visible on screen", -(96 - 72) * 3, extremeUp.topPx)
    }

    @Test fun paymentPlacementClampsToScreenAndClearsCameraOnlyWhenOverlapping() {
        val density = 3f
        val basePlacement = resolvePaymentPlacement(
            options = PaymentIslandOptions(sizeDp = 160f, offsetXDp = 0f, offsetYDp = 0f),
            screenWidthPx = 1080,
            maxWidthPx = 1080,
            maxHeightPx = 1200,
            density = density,
            anchorXPx = 540f,
            anchorYPx = 60f,
            windowTopPx = 24,
            compactHeightPx = 144,
            cameraGapPx = 9,
            cameraLeftPx = 500,
            cameraRightPx = 580,
            cameraBottomPx = 110,
        )
        assertEquals(480, basePlacement.sidePx)
        assertEquals(540f, basePlacement.centerXPx, 0.01f)
        assertEquals(0, basePlacement.topPx)
        assertTrue("Camera clearance needed when overlapping punch hole", basePlacement.cameraClearancePx > 0)

        val loweredPlacement = resolvePaymentPlacement(
            options = PaymentIslandOptions(sizeDp = 160f, offsetXDp = 120f, offsetYDp = 80f),
            screenWidthPx = 1080,
            maxWidthPx = 1080,
            maxHeightPx = 1200,
            density = density,
            anchorXPx = 540f,
            anchorYPx = 60f,
            windowTopPx = 24,
            compactHeightPx = 144,
            cameraGapPx = 9,
            cameraLeftPx = 500,
            cameraRightPx = 580,
            cameraBottomPx = 110,
        )
        assertEquals(240, loweredPlacement.topPx)
        assertEquals("No camera clearance when shifted below camera", 0, loweredPlacement.cameraClearancePx)
        assertTrue("Center clamped within horizontal screen margin", loweredPlacement.centerXPx + loweredPlacement.sidePx / 2f <= 1080f - 30f + 0.5f)
    }

    @Test fun cameraIslandExitSucksConcentricallyIntoPunchHoleCenter() {
        val density = 3f
        val placement = resolvePaymentPlacement(
            options = PaymentIslandOptions(sizeDp = 180f, offsetXDp = 0f, offsetYDp = 0f),
            screenWidthPx = 1200,
            maxWidthPx = 1200,
            maxHeightPx = 1400,
            density = density,
            anchorXPx = 600f,
            anchorYPx = 26f,
            windowTopPx = 30,
            baseTopOffsetPx = 0,
            compactHeightPx = 83,
            cameraGapPx = 9,
            cameraLeftPx = 552,
            cameraTopPx = 0,
            cameraRightPx = 648,
            cameraBottomPx = 112,
        )
        assertTrue("Exit scale shrinks inside punch hole", placement.exitScale.x <= 0.24f && placement.exitScale.y <= 0.24f)

        val exitStart = 2800f
        // Never poke above the punch hole top (y = 0) at any frame of the exit animation.
        for (step in 0..20) {
            val t = exitStart + CameraIslandExitMillis * (step / 20f)
            val s = cameraIslandExitState(t, exitStart, CameraIslandExitMillis, placement.exitOrigin, placement.exitScale)
            assertTrue("Top edge must not poke above punch hole at step=$step (y=${placement.topPx + s.translationY})",
                placement.topPx + s.translationY >= -0.5f)
        }

        val start = cameraIslandExitState(exitStart + CameraIslandExitMillis * 0.10f, exitStart, CameraIslandExitMillis, placement.exitOrigin, placement.exitScale)
        assertTrue("Island begins contracting without expanding", start.scaleX < 1f && start.scaleY < 1f)
        assertEquals("Container stays opaque as contraction begins", 1f, start.containerAlpha, 0.0001f)
        assertEquals("No blur as contraction begins", 0f, start.blurFraction, 0.0001f)

        val mid = cameraIslandExitState(exitStart + CameraIslandExitMillis * 0.72f, exitStart, CameraIslandExitMillis, placement.exitOrigin, placement.exitScale)
        assertEquals("Container stays opaque until it nears the punch hole", 1f, mid.containerAlpha, 0.0001f)
        assertTrue("Container blurs smoothly during late suction (${mid.blurFraction})", mid.blurFraction > 0.25f)
        assertTrue("Shape morphs toward circle (${mid.cornerMorph})", mid.cornerMorph > 0.5f)
        assertEquals("Inner content fades out before collapsing to pixels", 0f, mid.contentAlpha, 0.0001f)
        assertTrue("Width pinches ahead of height as contraction begins", start.scaleX < start.scaleY)

        val end = cameraIslandExitState(exitStart + CameraIslandExitMillis, exitStart, CameraIslandExitMillis, placement.exitOrigin, placement.exitScale)
        assertEquals(0f, end.containerAlpha, 0.0001f)
        assertEquals(1f, end.blurFraction, 0.0001f)
        assertEquals(1f, end.cornerMorph, 0.0001f)
        val finalCenterX = placement.centerXPx + end.translationX
        val finalCenterY = placement.topPx + end.translationY + (placement.sidePx * end.scaleY) / 2f
        val expectedHoleCenterY = (112f - 30f) / 2f
        assertEquals(600f, finalCenterX, 0.5f)
        assertEquals(expectedHoleCenterY, finalCenterY, 0.5f)
    }

    @Test fun bluetoothModelMakesOneSmoothDeceleratingTurnAcrossAtlasFrames() {
        assertEquals(144, BluetoothModelAtlasFrames)
        assertEquals(BluetoothModelAtlasFrames.toFloat(), bluetoothModelContinuousFrame(0f), 0.0001f)
        assertEquals(0f, bluetoothModelContinuousFrame(BluetoothModelSpinMillis), 0.0001f)
        val samples = (0..BluetoothModelSpinMillis.toInt() step 50).map { bluetoothModelContinuousFrame(it.toFloat()) }
        val deltas = samples.zipWithNext { earlier, later -> earlier - later }
        assertTrue("Every step rotates forward smoothly", deltas.all { it > 0f })
        deltas.zipWithNext().forEach { (earlier, later) ->
            assertTrue("Rotation decelerates smoothly ($earlier -> $later)", later <= earlier + 0.001f)
        }
        // Mid-to-late visibility window (400ms..900ms) keeps high frame density instead of stalling.
        val visibleWindowFrames = bluetoothModelContinuousFrame(400f) - bluetoothModelContinuousFrame(900f)
        assertTrue("Visible rotation window advances at least 50 frames ($visibleWindowFrames)", visibleWindowFrames >= 50f)
    }
}
