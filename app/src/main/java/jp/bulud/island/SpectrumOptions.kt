package jp.bulud.island

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.pow

data class SpectrumRange(val low: Float = 20f, val bassEnd: Float = 250f, val midEnd: Float = 2000f, val high: Float = 12000f) {
    fun valid() = listOf(low, bassEnd, midEnd, high).all { it.isFinite() } && low >= 10 && low < bassEnd && bassEnd < midEnd && midEnd < high && high <= 22000
    fun edges(): DoubleArray {
        require(valid())
        val boundaries = listOf(low, bassEnd, midEnd, high)
        return DoubleArray(10) { i ->
            if (i == 9) high.toDouble() else {
                val group = i / 3
                val t = (i % 3) / 3.0
                boundaries[group] * (boundaries[group + 1] / boundaries[group]).toDouble().pow(t)
            }
        }
    }
}

data class SpectrumOptions(val range: SpectrumRange = SpectrumRange())

object SpectrumPreferences {
    val options = MutableStateFlow(SpectrumOptions())
    private var preferences: SharedPreferences? = null
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, _ -> load(prefs) }
    fun bind(context: Context) {
        val prefs = context.getSharedPreferences("island", Context.MODE_PRIVATE)
        if (preferences !== prefs) {
            preferences?.unregisterOnSharedPreferenceChangeListener(listener)
            preferences = prefs
            prefs.registerOnSharedPreferenceChangeListener(listener)
        }
        load(prefs)
    }

    private fun load(prefs: SharedPreferences) {
        val range = SpectrumRange(
            prefs.getFloat("frequency_low", 20f),
            prefs.getFloat("frequency_bass", 250f),
            prefs.getFloat("frequency_mid", 2000f),
            prefs.getFloat("frequency_high", 12000f),
        )
        options.value = SpectrumOptions(if (range.valid()) range else SpectrumRange())
    }
}
