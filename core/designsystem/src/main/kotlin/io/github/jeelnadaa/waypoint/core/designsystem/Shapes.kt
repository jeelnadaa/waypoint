package io.github.jeelnadaa.waypoint.core.designsystem

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp

/** A corner of [size] in the world's own style (UiTokens.CORNERS). [bottom] = false squares the lower corners (sheets). */
fun cornerShape(style: String, size: Dp, bottom: Boolean = true): Shape {
    val low = if (bottom) size else 0.dp
    return when (style) {
        "cut" -> CutCornerShape(topStart = size, topEnd = size, bottomEnd = low, bottomStart = low)
        "pixel" -> CornerPathShape(size.coerceAtLeast(4.dp), bottom, ::pixelCorner)
        "notch" -> CornerPathShape(size.coerceAtLeast(5.dp), bottom, ::notchCorner)
        else -> RoundedCornerShape(topStart = size, topEnd = size, bottomEnd = low, bottomStart = low)
    }
}

@Composable
fun wpShape(radius: Dp = Wp.tokens.radius): Shape {
    val style = Wp.tokens.corners
    return remember(style, radius) { cornerShape(style, radius) }
}

/** Floating buttons: circles in round worlds, small themed tiles everywhere else. */
@Composable
fun fabShape(): Shape {
    val t = Wp.tokens
    return remember(t.corners, t.radius) { if (t.corners == "round" && t.pillOrSquare) CircleShape else cornerShape(t.corners, t.radius.coerceAtLeast(6.dp)) }
}

/** Two stair steps, the way old consoles drew a round corner. */
private fun pixelCorner(p: Path, corner: Offset, into: Offset, r: Float) {
    val s = r / 2
    // Walks from the vertical edge to the horizontal one.
    p.lineTo(corner.x, corner.y + into.y * r)
    p.lineTo(corner.x + into.x * s, corner.y + into.y * r)
    p.lineTo(corner.x + into.x * s, corner.y + into.y * s)
    p.lineTo(corner.x + into.x * r, corner.y + into.y * s)
    p.lineTo(corner.x + into.x * r, corner.y)
}

/** A scooped corner, like an old ticket or a parchment label. */
private fun notchCorner(p: Path, corner: Offset, into: Offset, r: Float) {
    p.lineTo(corner.x, corner.y + into.y * r)
    p.quadraticTo(corner.x + into.x * r, corner.y + into.y * r, corner.x + into.x * r, corner.y)
}

private class CornerPathShape(
    private val size: Dp,
    private val bottom: Boolean,
    private val corner: (Path, Offset, Offset, Float) -> Unit,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = with(density) { this@CornerPathShape.size.toPx() }.coerceAtMost(minOf(size.width, size.height) / 2)
        if (r <= 0f) return Outline.Rectangle(Rect(Offset.Zero, size))
        val (w, h) = size
        // Each corner is described from its vertical edge to its horizontal one; the right and lower-left ones are
        // drawn the other way round so the whole outline runs clockwise.
        fun turned(at: Offset, into: Offset, p: Path) {
            val points = ArrayList<Offset>()
            when (corner) {
                ::pixelCorner -> {
                    val s = r / 2
                    points += Offset(at.x + into.x * r, at.y)
                    points += Offset(at.x + into.x * r, at.y + into.y * s)
                    points += Offset(at.x + into.x * s, at.y + into.y * s)
                    points += Offset(at.x + into.x * s, at.y + into.y * r)
                    points += Offset(at.x, at.y + into.y * r)
                    points.forEach { p.lineTo(it.x, it.y) }
                }
                else -> {
                    p.lineTo(at.x + into.x * r, at.y)
                    p.quadraticTo(at.x + into.x * r, at.y + into.y * r, at.x, at.y + into.y * r)
                }
            }
        }
        val path = Path().apply {
            moveTo(0f, if (bottom) h - r else h)
            corner(this, Offset.Zero, Offset(1f, 1f), r)
            turned(Offset(w, 0f), Offset(-1f, 1f), this)
            if (bottom) {
                corner(this, Offset(w, h), Offset(-1f, -1f), r)
                turned(Offset(0f, h), Offset(1f, -1f), this)
            } else {
                lineTo(w, h)
            }
            close()
        }
        return Outline.Generic(path)
    }
}
