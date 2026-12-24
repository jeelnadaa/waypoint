package io.github.jeelnadaa.waypoint.core.map

import android.graphics.Path
import android.graphics.RectF
import kotlin.math.min

/** A panel with the world's corners (UiTokens.CORNERS), for what is drawn on the map and on the car's buttons. */
object PanelPath {
    fun of(corners: String, rect: RectF, radius: Float): Path {
        val r = min(radius, min(rect.width(), rect.height()) / 2)
        if (corners == "round" || r <= 0f) return Path().apply { addRoundRect(rect, r, r, Path.Direction.CW) }
        return Path().apply {
            // Clockwise from the top left; each corner is given by its point and the way to the middle.
            corner(corners, rect.left, rect.top, 1f, 1f, r, fromSide = true, first = true)
            corner(corners, rect.right, rect.top, -1f, 1f, r, fromSide = false)
            corner(corners, rect.right, rect.bottom, -1f, -1f, r, fromSide = true)
            corner(corners, rect.left, rect.bottom, 1f, -1f, r, fromSide = false)
            close()
        }
    }

    /** [fromSide]: the outline comes along the left or right edge and leaves along the top or bottom one. */
    private fun Path.corner(style: String, x: Float, y: Float, dx: Float, dy: Float, r: Float, fromSide: Boolean, first: Boolean = false) {
        val side = x to y + dy * r
        val flat = x + dx * r to y
        val (from, to) = if (fromSide) side to flat else flat to side
        if (first) moveTo(from.first, from.second) else lineTo(from.first, from.second)
        when (style) {
            "pixel" -> {
                val s = r / 2
                val steps = listOf(x + dx * s to y + dy * r, x + dx * s to y + dy * s, x + dx * r to y + dy * s)
                (if (fromSide) steps else steps.reversed()).forEach { lineTo(it.first, it.second) }
                lineTo(to.first, to.second)
            }
            "notch" -> quadTo(x + dx * r, y + dy * r, to.first, to.second)
            else -> lineTo(to.first, to.second)
        }
    }
}
