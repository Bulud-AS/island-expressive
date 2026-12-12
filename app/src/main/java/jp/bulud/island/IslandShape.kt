package jp.bulud.island

import android.os.Build
import android.view.RoundedCorner
import android.view.WindowManager
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection

internal fun WindowManager.topRadiusPx(): Float? {
    if (Build.VERSION.SDK_INT < 31) return null
    val insets = currentWindowMetrics.windowInsets
    return listOf(RoundedCorner.POSITION_TOP_LEFT, RoundedCorner.POSITION_TOP_RIGHT)
        .mapNotNull { insets.getRoundedCorner(it)?.radius?.takeIf { r -> r > 0 } }
        .minOrNull()?.toFloat()
}

internal fun islandShape(radius: Float, continuous: Boolean): Shape =
    if (continuous && radius > 0f) ContinuousCorners(radius) else RoundedCornerShape(radius)

internal data class ContinuousCorners(val radius: Float, val bottomRadius: Float = radius) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val w = size.width
        val h = size.height
        val limit = size.minDimension / 2f
        val r = radius.coerceIn(0f, limit)
        val lower = bottomRadius.coerceIn(0f, limit)
        // Two mirrored cubics per corner. Collinear controls give zero curvature at the straight edges.
        return Outline.Generic(Path().apply {
            val a = r * 0.42f
            val b = r * 0.16f
            val c = r * 0.32f
            val d = lower * 0.42f
            val e = lower * 0.16f
            val f = lower * 0.32f
            moveTo(r, 0f)
            lineTo(w - r, 0f)
            cubicTo(w - a, 0f, w - c, 0f, w - b, b)
            cubicTo(w, c, w, a, w, r)
            lineTo(w, h - lower)
            cubicTo(w, h - d, w, h - f, w - e, h - e)
            cubicTo(w - f, h, w - d, h, w - lower, h)
            lineTo(lower, h)
            cubicTo(d, h, f, h, e, h - e)
            cubicTo(0f, h - f, 0f, h - d, 0f, h - lower)
            lineTo(0f, r)
            cubicTo(0f, a, 0f, c, b, b)
            cubicTo(c, 0f, a, 0f, r, 0f)
            close()
        })
    }
}
