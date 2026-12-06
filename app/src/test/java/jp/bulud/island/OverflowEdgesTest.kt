package jp.bulud.island

import org.junit.Assert.*
import org.junit.Test

class OverflowEdgesTest {
    @Test fun fittingTextHasNoFadedEdges() { assertEquals(false to false, clippedTextEdges(listOf(0f), 80f, 100f)) }
    @Test fun theBeginningOnlyFadesOnTheRight() { assertEquals(false to true, clippedTextEdges(listOf(0f), 300f, 100f)) }
    @Test fun scrolledTextClipsBothEdges() { assertEquals(true to true, clippedTextEdges(listOf(-40f), 300f, 100f)) }
    @Test fun theEndingOnlyFadesOnTheLeft() { assertEquals(true to false, clippedTextEdges(listOf(-200f), 300f, 100f)) }
    @Test fun theGapDoesNotFadeAnUncutLeftEdge() { assertEquals(false to true, clippedTextEdges(listOf(-310f, 18f), 300f, 100f)) }
}
