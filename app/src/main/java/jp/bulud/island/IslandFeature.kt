package jp.bulud.island

internal enum class IslandFeature(val label: String, val labelRes: Int, val clock: ClockKind? = null) {
    Live("ライブ", R.string.live_island),
    Charging("充電", R.string.charging),
    Navigation("マップ", R.string.maps),
    Timer("タイマー", R.string.timer, ClockKind.Timer),
    Call("通話", R.string.call),
    Music("音楽", R.string.music),
    Stopwatch("ストップウォッチ", R.string.stopwatch, ClockKind.Stopwatch),
}

internal data class IslandFeatures(
    val regular: List<IslandFeature>,
    val charging: Boolean,
) {
    fun primary(preferred: IslandFeature?): IslandFeature? = when {
        charging -> IslandFeature.Charging
        preferred in regular -> preferred
        else -> regular.firstOrNull()
    }

    fun companion(preferred: IslandFeature?, previous: IslandFeature? = null): IslandFeature? {
        if (charging) return IslandFeature.Music.takeIf { it in regular }
        val main = primary(preferred)
        return previous?.takeIf { it in regular && it != main } ?: regular.firstOrNull { it != main }
    }
}

internal fun IslandState.activeFeatures(): IslandFeatures {
    val visibleCall = call?.takeIf {
        it.demo || !PlaybackMath.hideForSource(it.sourcePackage, foregroundPackage)
    }
    val ringing = visibleCall?.phase == CallPhase.Ringing
    val regular = buildList<IslandFeature> {
        if (ringing) add(IslandFeature.Call)
        if (navigation.active && (preview != null || !PlaybackMath.hideForSource(navigation.packageName, foregroundPackage))) {
            add(IslandFeature.Navigation)
        }
        val showClock = preview != null || foregroundPackage != ClockNotification.PACKAGE
        if (showClock && clocks.any { it.kind == ClockKind.Timer }) add(IslandFeature.Timer)
        if (visibleCall != null && !ringing) add(IslandFeature.Call)
        val music = playing || local || sourcePackage.isNotBlank() || preview?.music != null
        if (music && (chargingBanner != null || preview != null || !PlaybackMath.hideForSource(sourcePackage, foregroundPackage))) {
            add(IslandFeature.Music)
        }
        if (showClock && clocks.any { it.kind == ClockKind.Stopwatch }) add(IslandFeature.Stopwatch)
        if (preview == null && (live.isNotEmpty() || tools.isNotEmpty())) add(IslandFeature.Live)
    }
    val ordered = if (priority.isNotEmpty() && preview == null) regular.sortedBy {
        if (ringing && it == IslandFeature.Call) -1 else priority.indexOf(it.name).takeIf { i -> i >= 0 } ?: Int.MAX_VALUE
    } else regular
    return IslandFeatures(ordered, charging = chargingBanner != null && !ringing)
}
