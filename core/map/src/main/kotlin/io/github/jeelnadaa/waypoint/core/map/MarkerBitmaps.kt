package io.github.jeelnadaa.waypoint.core.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader

/** Draws the theme-coloured player arrow, heading cones and pins. Sizes are in px for [density]. */
internal object MarkerBitmaps {
    val CONE_WIDTHS = listOf(30, 45, 60, 75, 90, 105, 120)

    fun coneName(widthDeg: Double): String = "wp-cone-" + CONE_WIDTHS.minBy { kotlin.math.abs(it - widthDeg) }

    fun arrow(fill: Int, stroke: Int, density: Float): Bitmap {
        val s = (44 * density).toInt()
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val u = s / 44f
        val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(fill, 60) }
        c.drawCircle(s / 2f, s / 2f, 20 * u, halo)
        val path = Path().apply {
            moveTo(22 * u, 6 * u)
            lineTo(35 * u, 36 * u)
            lineTo(22 * u, 29 * u)
            lineTo(9 * u, 36 * u)
            close()
        }
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill; style = Paint.Style.FILL })
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = stroke; style = Paint.Style.STROKE; strokeWidth = 2.5f * u; strokeJoin = Paint.Join.ROUND
        })
        return bmp
    }

    /** A soft wedge pointing up, centred on the bitmap centre so it rotates around the player. */
    fun cone(color: Int, widthDeg: Int, density: Float): Bitmap {
        val r = 90 * density
        val s = (2 * r).toInt()
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(r, r, r, intArrayOf(withAlpha(color, 150), withAlpha(color, 0)), floatArrayOf(0.1f, 1f), Shader.TileMode.CLAMP)
        }
        c.drawArc(RectF(0f, 0f, 2 * r, 2 * r), -90f - widthDeg / 2f, widthDeg.toFloat(), true, paint)
        return bmp
    }

    fun pin(fill: Int, stroke: Int, density: Float): Bitmap {
        val w = (34 * density).toInt()
        val h = (46 * density).toInt()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val u = density
        val path = Path().apply {
            moveTo(17 * u, 44 * u); lineTo(3 * u, 18 * u); lineTo(17 * u, 2 * u); lineTo(31 * u, 18 * u); close()
        }
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill })
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = stroke; style = Paint.Style.STROKE; strokeWidth = 2.5f * u })
        c.drawCircle(17 * u, 18 * u, 5 * u, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = stroke })
        return bmp
    }

    fun dot(fill: Int, stroke: Int, density: Float, sizeDp: Int = 26): Bitmap {
        val s = (sizeDp * density).toInt()
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawCircle(s / 2f, s / 2f, s / 2f - 2 * density, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill })
        c.drawCircle(s / 2f, s / 2f, s / 2f - 2 * density, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = stroke; style = Paint.Style.STROKE; strokeWidth = 2.5f * density
        })
        return bmp
    }

    private fun withAlpha(color: Int, alpha: Int) = Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
}
