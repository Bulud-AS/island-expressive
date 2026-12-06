package jp.bulud.island

internal object DisplayPolicy {
    const val PAYPAY = "jp.ne.paypay.android.app"
    fun paymentForeground(packageName: String) = packageName == PAYPAY
    fun enabled(state: IslandState) = state.overlay && !paymentForeground(state.foregroundPackage)

    fun show(display: IslandState): Boolean {
        if (!enabled(display)) return false
        if (display.nfc != null || display.bluetoothNotice != null) return true
        val features = display.activeFeatures()
        return features.charging || features.regular.isNotEmpty()
    }
}
