package jp.bulud.island
import kotlin.math.roundToInt

/** Accessibility events may be delivered after the user has already acted on the next screen. */
internal class ForegroundTimeline {
    var latestTime: Long = -1
        private set
    fun accept(packageName: String, time: Long): Boolean {
        if (packageName.isBlank() || time < latestTime) return false
        latestTime = time
        return true
    }
}
internal data class DismissRequest(val time: Long, val reason: String = "appChanged")
internal fun shouldDismiss(requestTime: Long, openedTime: Long) = requestTime > openedTime
internal data class TouchFrame(val left: Int, val top: Int, val width: Int, val height: Int)
internal fun islandTouchFrame(screenWidth: Int, centerOffset: Float, top: Int, width: Float, height: Float, minimum: Int): TouchFrame {
    val w = kotlin.math.max(minimum, width.roundToInt()).coerceAtMost(screenWidth)
    val h = kotlin.math.max(minimum, height.roundToInt())
    val left = (screenWidth / 2f + centerOffset - w / 2f).roundToInt().coerceIn(0, screenWidth - w)
    return TouchFrame(left, top, w, h)
}
