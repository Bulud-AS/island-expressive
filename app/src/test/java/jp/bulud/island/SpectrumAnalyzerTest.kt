package jp.bulud.island

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class SpectrumAnalyzerTest {
    @Test fun customFrequencyRangeIsUsedAndUpdatesLive() {
        var range = SpectrumRange()
        val analyzer = SpectrumAnalyzer(range = { range })
        assertEquals(4, analyzer.pcm(tone(750.0), 48000).let { values -> values.indices.maxBy { values[it] } })
        range = SpectrumRange(20f, 1000f, 4000f, 16000f)
        assertEquals(2, analyzer.pcm(tone(750.0), 48000).let { values -> values.indices.maxBy { values[it] } })
        assertTrue(range.edges().toList().zipWithNext().all { (a, b) -> a < b })
        assertFalse(SpectrumRange(1000f, 100f, 2000f, 4000f).valid())
    }
    private fun tone(hz: Double, rate: Int = 48000) = ShortArray(4096) { (sin(2 * PI * hz * it / rate) * 12000).toInt().toShort() }
    @Test fun silenceIsActuallySilent() { assertTrue(SpectrumAnalyzer().pcm(ShortArray(4096), 48000).all { it == 0f }) }
    @Test fun lowMidHighStayInTheirPositions() {
        for ((hz, expected) in listOf(100.0 to 1, 750.0 to 4, 6000.0 to 7)) {
            val bars = SpectrumAnalyzer().pcm(tone(hz), 48000)
            assertEquals("Tone $hz: $bars", expected, bars.indices.maxBy { bars[it] })
            val otherGroups = bars.filterIndexed { i, _ -> i / 3 != expected / 3 }
            assertTrue("Cross-band leakage $hz: $bars", otherGroups.max() < bars[expected] * 0.3f)
        }
    }
    @Test fun sampleRateChangesPreserveFrequencyMapping() {
        for (rate in listOf(44100, 48000)) assertEquals(4, SpectrumAnalyzer().pcm(tone(750.0, rate), rate).let { b -> b.indices.maxBy { b[it] } })
    }
    @Test fun quieterAudioProducesLowerBars() {
        val loud = tone(750.0); val quiet = ShortArray(4096) { (loud[it] / 20).toShort() }
        assertTrue(SpectrumAnalyzer().pcm(loud, 48000)[4] > SpectrumAnalyzer().pcm(quiet, 48000)[4])
    }
    @Test fun visualizerSignedComplexBinsMapCorrectly() {
        val data = ByteArray(1024); data[2 * 128] = -64; data[2 * 128 + 1] = 32
        val bars = SpectrumAnalyzer().visualizer(data, 48000)
        assertEquals(7, bars.indices.maxBy { bars[it] })
        assertTrue(bars.filterIndexed { i, _ -> i != 7 }.all { it == 0f })
    }
    @Test fun visualizerQuantizationNoiseDoesNotAnimateTreble() {
        val data = ByteArray(1024) { if (it % 2 == 0) 1 else -1 }
        data[4] = 35; data[5] = -20
        val bars = SpectrumAnalyzer().visualizer(data, 48000)
        assertTrue(bars[1] > 0f)
        assertTrue(bars.drop(3).all { it == 0f })
    }
    @Test fun strongAudioStillLeavesHeadroomAndHasWideVariation() {
        val loud = tone(750.0); val quiet = ShortArray(4096) { (loud[it] / 10).toShort() }
        val a = SpectrumAnalyzer().pcm(loud, 48000)[4]
        val b = SpectrumAnalyzer().pcm(quiet, 48000)[4]
        assertTrue(a < 0.95f)
        assertTrue(a > b * 3)
    }
    @Test fun visualizerSubBassBandIsActive() {
        val data = ByteArray(1024); data[2] = 64
        val bars = SpectrumAnalyzer().visualizer(data, 48000)
        assertTrue(bars[0] > 0f)
    }
    @Test fun visualizerVolumeAndBluetoothAreUnified() {
        val data = ByteArray(1024); data[2 * 16] = 64
        val analyzer = SpectrumAnalyzer()
        val fullVol = analyzer.visualizer(data, 48000, rmsMb = -2000, outputVolumeDb = 0f, softwareVolumeApplied = true)
        val lowVolSoftware = analyzer.visualizer(data, 48000, rmsMb = -4000, outputVolumeDb = -20f, softwareVolumeApplied = true)
        val bluetoothAbsVol = analyzer.visualizer(data, 48000, rmsMb = -2000, outputVolumeDb = -20f, softwareVolumeApplied = false)
        assertEquals(fullVol[4], lowVolSoftware[4], 0.01f)
        assertEquals(fullVol[4], bluetoothAbsVol[4], 0.01f)
    }
    @Test fun adaptiveReferenceStabilizesLowVolumeSpeakerOutputAndPreservesSilence() {
        val data = ByteArray(1024); data[2 * 16] = 64
        val analyzer = SpectrumAnalyzer()
        val lowSpeaker = analyzer.visualizer(data, 48000, rmsMb = -5200, outputVolumeDb = -10f, softwareVolumeApplied = true, adaptiveReference = true)
        val highSpeaker = SpectrumAnalyzer().visualizer(data, 48000, rmsMb = -1400, outputVolumeDb = 0f, softwareVolumeApplied = true, adaptiveReference = true)
        assertEquals(highSpeaker[4], lowSpeaker[4], 0.02f)
        val silent = analyzer.visualizer(data, 48000, rmsMb = -9600, outputVolumeDb = -10f, softwareVolumeApplied = true, adaptiveReference = true)
        assertTrue(silent.all { it == 0f })
    }
    @Test fun hardwareVolumeLatchPreventsThresholdFlipping() {
        val data = ByteArray(1024); data[2 * 16] = 64
        val analyzer = SpectrumAnalyzer()
        val aboveThreshold = analyzer.visualizer(data, 48000, rmsMb = -1650, outputVolumeDb = -18f, softwareVolumeApplied = true)
        val slightlyBelow = analyzer.visualizer(data, 48000, rmsMb = -1750, outputVolumeDb = -18f, softwareVolumeApplied = true)
        assertTrue("Expected smooth decrease instead of +16dB jump: above=${aboveThreshold[4]} below=${slightlyBelow[4]}", slightlyBelow[4] <= aboveThreshold[4])
    }
}
