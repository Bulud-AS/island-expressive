package jp.bulud.island

import org.junit.Assert.*
import org.junit.Test

class AlbumPaletteTest {
    @Test fun singleColorAlbumProducesSingleSpectrumColor() {
        val blue = 0xFF1E88E5.toInt()
        val pixels = IntArray(32 * 32) { blue }
        val palette = AlbumPalette.fromPixels(pixels)
        assertTrue(palette.isSingleColor)
        assertEquals(palette.spectrumStart, palette.spectrumEnd)
        assertTrue(palette.primary.red > 0.4f && palette.primary.blue > 0.8f) // pastel blue
    }

    @Test fun twoColorAlbumProducesTwoDistinctSpectrumColors() {
        val coral = 0xFFFF5252.toInt()
        val teal = 0xFF00BFA5.toInt()
        val pixels = IntArray(32 * 32) { i -> if (i % 2 == 0) coral else teal }
        val palette = AlbumPalette.fromPixels(pixels)
        assertFalse(palette.isSingleColor)
        assertNotEquals(palette.spectrumStart, palette.spectrumEnd)
        assertTrue(palette.backgroundBottom.red < 0.35f && palette.backgroundBottom.green < 0.35f)
    }
}
