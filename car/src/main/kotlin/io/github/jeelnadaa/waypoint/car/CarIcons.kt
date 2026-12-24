package io.github.jeelnadaa.waypoint.car

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.IconCompat
import io.github.jeelnadaa.waypoint.core.map.MapOverlayColors
import io.github.jeelnadaa.waypoint.core.map.PanelPath
import io.github.jeelnadaa.waypoint.core.themes.Contrast

/**
 * The car draws its buttons itself, the same for every app. What an app may bring is the picture on them, so each
 * picture is a small panel of the world: its colours, its corners. It carries its own ground and can be read on the
 * car's light and dark buttons alike.
 */
object CarIcons {
    /** Every picture is sent to the car with every screen: small ones keep that quick. */
    private const val SIZE = 72
    private const val KEPT = 80
    private val drawn = object : LinkedHashMap<Any, Bitmap>(KEPT, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Any, Bitmap>) = size > KEPT
    }

    /** The sign [res] on a panel of the world; before the world is known, in the car's own colour. */
    fun panel(ctx: Context, world: CarWorld, res: Int): CarIcon {
        if (world.id.isEmpty()) return CarTemplates.icon(ctx, res)
        val c = world.colors
        return icon(ctx, listOf(res, c.surface, c.accent, c.border, c.corners, c.radius), res, c, c.surface, Contrast.readable(c.surface, c.accent, c.onSurface), c.border)
    }

    /** A way in the colour it has on the map: the world's for the chosen one, grey for the others. */
    fun way(ctx: Context, world: CarWorld, chosen: Boolean): CarIcon {
        val res = R.drawable.ic_car_ways
        if (world.id.isEmpty()) return CarTemplates.icon(ctx, res)
        val c = world.colors
        val ground = if (chosen) c.route else c.routeAlt
        return icon(ctx, listOf(res, ground, c.corners, c.radius, chosen), res, c, ground, if (chosen) c.onRoute else Contrast.readable(ground, c.surface, c.onSurface), c.routeCasing)
    }

    /** The world's colour for the one button that matters most. */
    fun accent(world: CarWorld): CarColor? = world.colors.accent.takeIf { world.id.isNotEmpty() && it ushr 24 == 0xFF }?.let { CarColor.createCustom(it, it) }

    private fun icon(ctx: Context, key: Any, res: Int, c: MapOverlayColors, ground: Int, ink: Int, line: Int): CarIcon {
        val picture = synchronized(drawn) { drawn.getOrPut(key) { draw(ctx, res, c, ground, ink, line) } }
        return CarIcon.Builder(IconCompat.createWithBitmap(picture)).build()
    }

    private fun draw(ctx: Context, res: Int, c: MapOverlayColors, ground: Int, ink: Int, line: Int): Bitmap {
        val side = SIZE.toFloat()
        val width = side / 24
        val picture = createBitmap(SIZE, SIZE)
        val canvas = Canvas(picture)
        val corner = when (c.corners) {
            "round" -> (side * c.radius / 36).coerceIn(side / 12, side / 2)
            "pixel" -> side / 6
            else -> side / 5
        }
        val panel = PanelPath.of(c.corners, RectF(width, width, side - width, side - width), corner)
        canvas.drawPath(panel, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ground })
        canvas.drawPath(panel, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = line; style = Paint.Style.STROKE; strokeWidth = width })
        ContextCompat.getDrawable(ctx, res)?.mutate()?.apply {
            val edge = SIZE / 6
            setTint(ink)
            setBounds(edge, edge, SIZE - edge, SIZE - edge)
            draw(canvas)
        }
        return picture
    }
}
