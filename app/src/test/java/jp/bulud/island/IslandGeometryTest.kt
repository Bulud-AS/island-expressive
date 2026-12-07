package jp.bulud.island

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IslandGeometryTest {
    @Test fun expandingAndClosingKeepBothPanelsAndTheCameraClear() {
        val left = Rect(95f, 0f, 164f, 27f)
        val right = Rect(220f, 0f, 289f, 27f)
        val camera = Rect(170f, 0f, 214f, 28f)
        val top = Rect(122f, 0f, 262f, 27f)
        val bottom = Rect(12f, 32f, 372f, 242f)
        for ((selected, companion) in listOf(left to right, right to left)) {
            assertEquals(selected, stackedPairPanelFrame(selected, bottom, 0f, detail = true))
            assertEquals(bottom, stackedPairPanelFrame(selected, bottom, 1f, detail = true))
            assertEquals(companion, stackedPairPanelFrame(companion, top, 0f, detail = false))
            assertEquals(top, stackedPairPanelFrame(companion, top, 1f, detail = false))
            for (frame in 0..100) {
                val progress = frame / 100f
                val detail = stackedPairPanelFrame(selected, bottom, progress, detail = true, clearanceTop = 30f)
                val other = stackedPairPanelFrame(companion, top, progress, detail = false)
                assertFalse(detail.overlaps(other))
                assertFalse(detail.overlaps(camera))
            }
        }
    }
    @Test fun closingKeepsMovingAndShrinkingThroughTheTurn() {
        val compact = Rect(95f, 0f, 164f, 27f)
        val expanded = Rect(12f, 32f, 372f, 242f)
        val frames = listOf(0.43f, 0.42f, 0.41f).map { progress ->
            stackedPairPanelFrame(compact, expanded, progress, detail = true, clearanceTop = 30f)
        }
        frames.zipWithNext().forEach { (previous, next) ->
            assertTrue(next.top < previous.top)
            assertTrue(next.height < previous.height)
        }
    }
    @Test fun anEndedCallWidensOnlyItsOwnSlot() {
        val gap = HorizontalBounds(168f, 216f)
        val original = requireNotNull(balancedIslandPair(384f, 10f, gap, 64f, 26f, true))
        val callPrimary = requireNotNull(balancedIslandPair(384f, 10f, gap, 64f, 26f, true, mainReadoutWidth = 92f))
        val callCompanion = requireNotNull(balancedIslandPair(384f, 10f, gap, 64f, 26f, false, companionReadoutWidth = 92f))
        assertEquals(original.detached, callPrimary.detached)
        assertEquals(original.right, callPrimary.right, 0f)
        assertEquals(92f, callPrimary.width, 0f)
        assertEquals(original.detached, HorizontalBounds(callCompanion.left, callCompanion.right))
        assertEquals(HorizontalBounds(callPrimary.left, callPrimary.right), callCompanion.detached)
    }
    @Test fun balancedPairKeepsBothSlotsWhenTheMainIslandChanges() {
        val gap = HorizontalBounds(84f, 132f)
        val leftMain = requireNotNull(balancedIslandPair(384f, 10f, gap, 94f, 26f, true))
        val rightMain = requireNotNull(balancedIslandPair(384f, 10f, gap, 94f, 26f, false))
        assertEquals(74f, leftMain.width, 0f)
        assertEquals(leftMain.width, rightMain.width, 0f)
        assertEquals(HorizontalBounds(leftMain.left, leftMain.right), rightMain.detached)
        assertEquals(HorizontalBounds(rightMain.left, rightMain.right), leftMain.detached)
    }
    @Test fun pairedIslandsLeaveTheCameraAndItsMarginsClear() {
        val camera = HorizontalBounds(174f, 210f)
        val pair = detachedIslandPair(384f, 10f, camera, 94f, 40f, 26f, true)
        assertEquals(CompactFrame(
            74f, 168f, contentPlacement = CompactContentPlacement.Left, detached = HorizontalBounds(216f, 256f),
        ), pair)
    }

    @Test fun offsetCameraGivesTheWiderIslandTheSideWithRoom() {
        val pair = detachedIslandPair(384f, 10f, HorizontalBounds(70f, 106f), 94f, 40f, 26f, true)
        assertEquals(CompactFrame(
            112f, 206f, contentPlacement = CompactContentPlacement.Right, detached = HorizontalBounds(24f, 64f),
        ), pair)
    }

    @Test fun stackedIslandResizesAsItMovesBetweenSlots() {
        val compact = Rect(146f, 0f, 238f, 26f)
        val details = Rect(12f, 31f, 372f, 163f)
        assertEquals(compact, stackedIslandFrame(compact, details, -0.01f))
        assertEquals(Rect(79f, 15.5f, 305f, 94.5f), stackedIslandFrame(compact, details, 0.5f))
        assertEquals(details, stackedIslandFrame(compact, details, 1.01f))
    }

    @Test fun compactSlotsStayOutsideTheCameraEvenWhenOneSideIsTooNarrow() {
        assertEquals(CompactContentBounds(10, 90, 130, 200), compactContentBounds(10, 200, 90, 130))
        assertEquals(CompactContentBounds(10, 20, 70, 200), compactContentBounds(10, 200, 20, 70))
    }

    @Test fun thePillRemainsCenteredOnAnOffsetCameraWhenIncreasingItsWidth() {
        val percent = centeredIslandFrame(384f, 10f, 190f, 100f, 30f, 38f, 32f)
        val watts = centeredIslandFrame(384f, 10f, 190f, 100f, 30f, 63f, 32f)
        assertEquals(CompactFrame(133f, 247f), percent)
        assertEquals(CompactFrame(108f, 272f), watts)
    }

    @Test fun widerLeadingContentExpandsBothSidesAndRespectsScreenInsets() {
        assertEquals(
            CompactFrame(10f, 170f),
            centeredIslandFrame(384f, 10f, 90f, 100f, 120f, 38f, 32f),
        )
    }

    @Test fun withoutACutoutTheFrameUsesTheConfiguredAnchorAndReusesTheMiddleGap() {
        assertEquals(
            CompactFrame(100.5f, 199.5f),
            centeredIslandFrame(384f, 10f, 150f, 80f, 40f, 56f),
        )
    }

    @Test fun mainAndCompanionShareAnAnchorWithoutMovingTheIconIntoTheCutout() {
        val pair = centeredIslandFrame(384f, 68f, 192f, 100f, 26f, 30f, 32f, attachmentWidth = 60f)
        assertEquals(CompactFrame(147f, 297f, 60f), pair)
        assertEquals(192f, (pair.left - pair.attachmentWidth + pair.right) / 2f, 0f)
    }

    @Test fun anOversizedCompanionDoesNotChangeTheStandaloneAnchor() {
        val frame = centeredIslandFrame(384f, 68f, 192f, 100f, 26f, 30f, 32f, attachmentWidth = 118f)
        assertEquals(CompactFrame(142f, 242f), frame)
    }

    @Test fun mapGroupsItsIconAndReadingOnTheRightWhenThatShortensTheWholeRow() {
        val map = compactFeaturePair(384f, 68f, 192f, 26f, 19f, 34f, 4f, 32f, 60f, CompactContentPlacement.Right)
        assertEquals(CompactFrame(173f, 271f, 60f, CompactContentPlacement.Right), map)
        assertEquals(3f, (192f - 16f) - map.left, 0f)
        assertEquals(192f, (map.left - map.attachmentWidth + map.right) / 2f, 0f)
    }

    @Test fun rightPackedContentKeepsTheWidthNeededForItsReading() {
        val map = compactFeaturePair(384f, 68f, 192f, 26f, 40f, 30f, 4f, 32f, 60f, CompactContentPlacement.Right)
        assertEquals(CompactFrame(164f, 280f, 60f, CompactContentPlacement.Right), map)
    }

    @Test fun mapKeepsItsIconOnTheLeftWhenTheRightReadingNeedsMoreRoom() {
        val map = compactFeaturePair(384f, 68f, 192f, 26f, 19f, 80f, 4f, 32f, 60f, CompactContentPlacement.Right)
        assertEquals(CompactFrame(153f, 291f, 60f), map)
    }

    @Test fun musicGroupsArtworkAndSpectrumOnTheLeftWhenTheCompanionWouldStretchIt() {
        val music = compactFeaturePair(384f, 68f, 192f, 26f, 23f, 33f, 5f, 32f, 52f, CompactContentPlacement.Left)
        assertEquals(CompactFrame(116f, 216f, -52f, CompactContentPlacement.Left), music)
    }

    @Test fun aWideLeftSideMovesTheCompanionToTheRightBeforePackingTheMainContents() {
        val frame = compactFeaturePair(384f, 68f, 192f, 26f, 80f, 19f, 4f, 32f, 60f, CompactContentPlacement.Right)
        assertEquals(CompactFrame(93f, 231f, -60f), frame)
    }

    @Test fun leadingIconsStayAnchoredToTheLeftEdgeEvenWhenTrailingContentIsWider() {
        val bounds = compactContentBounds(start = 18, end = 340, excludedStart = 148, excludedEnd = 210)
        val positions = compactSlotHorizontalPositions(bounds, leadingWidth = 48, trailingWidth = 110)
        assertEquals(18, positions.leadingX)
        assertEquals(230, positions.trailingX)
    }

    @Test fun chargingExitKeepsExistingCompanionOnItsSlotInsteadOfSwappingAcrossCutout() {
        assertEquals(
            IslandFeature.Navigation to IslandFeature.Music,
            preserveChargingCompanionSlot(
                primary = IslandFeature.Music,
                companion = IslandFeature.Navigation,
                previousCompanion = IslandFeature.Music,
            ),
        )
        assertEquals(
            null,
            preserveChargingCompanionSlot(
                primary = IslandFeature.Navigation,
                companion = IslandFeature.Music,
                previousCompanion = IslandFeature.Music,
            ),
        )
        assertEquals(
            null,
            preserveChargingCompanionSlot(
                primary = IslandFeature.Music,
                companion = null,
                previousCompanion = IslandFeature.Music,
            ),
        )
    }

    @Test fun chargingKeepsCompanionSideWhenPairSidesAreRecorded() {
        assertEquals(false, compactMainOnLeft(IslandFeature.Charging, IslandFeature.Music, IslandFeature.Music to IslandFeature.Navigation))
        assertEquals(true, compactMainOnLeft(IslandFeature.Charging, IslandFeature.Music, IslandFeature.Navigation to IslandFeature.Music))
    }
}
