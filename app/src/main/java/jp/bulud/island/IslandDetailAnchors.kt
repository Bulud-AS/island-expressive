package jp.bulud.island

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned

internal class IslandDetailAnchors(visibility: () -> Float) {
    private var panel: LayoutCoordinates? = null
    private var leadingElement: LayoutCoordinates? = null
    private var trailingElement: LayoutCoordinates? = null

    var leading by mutableStateOf<Rect?>(null)
        private set
    var trailing by mutableStateOf<Rect?>(null)
        private set

    val panelModifier = Modifier.onGloballyPositioned {
        panel = it
        updateBounds()
    }
    val leadingModifier = Modifier.graphicsLayer { alpha = visibility() }.onGloballyPositioned {
        leadingElement = it
        updateBounds()
    }
    val trailingModifier = Modifier.graphicsLayer { alpha = visibility() }.onGloballyPositioned {
        trailingElement = it
        updateBounds()
    }

    private fun sameRect(a: Rect?, b: Rect?): Boolean {
        if (a === b) return true
        if (a == null || b == null) return false
        return kotlin.math.abs(a.left - b.left) < 0.5f &&
            kotlin.math.abs(a.top - b.top) < 0.5f &&
            kotlin.math.abs(a.right - b.right) < 0.5f &&
            kotlin.math.abs(a.bottom - b.bottom) < 0.5f
    }

    private fun updateBounds() {
        val root = panel?.takeIf { it.isAttached } ?: return
        fun boundsOf(element: LayoutCoordinates?): Rect? {
            val source = element?.takeIf { it.isAttached } ?: return null
            val half = Offset(source.size.width / 2f, source.size.height / 2f)
            val center = root.localPositionOf(source, half)
            return Rect(center - half, center + half)
        }
        val nextLeading = boundsOf(leadingElement)
        val nextTrailing = boundsOf(trailingElement)
        if (!sameRect(leading, nextLeading)) leading = nextLeading
        if (!sameRect(trailing, nextTrailing)) trailing = nextTrailing
    }
}
