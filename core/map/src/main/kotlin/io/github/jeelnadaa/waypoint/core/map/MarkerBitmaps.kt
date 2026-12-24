package io.github.jeelnadaa.waypoint.core.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.Shader
import kotlin.math.cos
import kotlin.math.sin

/** Draws the player arrow, heading cones, pins and route labels in each world's colours and shapes. Sizes are dp x [density]. */
internal object MarkerBitmaps {
    val CONE_WIDTHS = listOf(30, 45, 60, 75, 90, 105, 120)

    fun coneName(widthDeg: Double): String = "wp-cone-" + CONE_WIDTHS.minBy { kotlin.math.abs(it - widthDeg) }

    private inline fun draw(widthDp: Int, heightDp: Int, density: Float, block: Canvas.() -> Unit): Bitmap {
        val bmp = Bitmap.createBitmap((widthDp * density).toInt(), (heightDp * density).toInt(), Bitmap.Config.ARGB_8888)
        // The map sizes pictures by their own density; left alone that is the phone's, and on a car's screen they shrink.
        bmp.density = (density * 160).toInt()
        Canvas(bmp).apply { scale(density, density) }.block()
        return bmp
    }

    private fun fill(c: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c }
    private fun stroke(c: Int, w: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = c
        style = Paint.Style.STROKE
        strokeWidth = w
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }

    private fun polygon(vararg xy: Float) = Path().apply {
        moveTo(xy[0], xy[1])
        for (i in 2 until xy.size step 2) lineTo(xy[i], xy[i + 1])
        close()
    }

    /** The player, 48 dp, pointing up. [kind] is one of MapTokens.ARROWS. */
    fun arrow(kind: String, color: Int, outline: Int, density: Float): Bitmap = draw(48, 48, density) {
        // Soft shadow under every arrow: it lifts off busy streets.
        drawCircle(24f, 25f, 21f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(24f, 25f, 21f, intArrayOf(Color.argb(95, 0, 0, 0), Color.TRANSPARENT), floatArrayOf(0.35f, 1f), Shader.TileMode.CLAMP)
        })
        when (kind) {
            "pixel" -> {
                // An arrow built from blocks, outline first.
                val cells = listOf("...XX...", "..XXXX..", ".XXXXXX.", "XXXXXXXX", "XX.XX.XX", "X..XX..X", "...XX...", "...XX...")
                for (pass in 0..1) cells.forEachIndexed { y, row ->
                    row.forEachIndexed { x, ch ->
                        if (ch == 'X') {
                            val l = 10f + x * 3.5f
                            val t = 8f + y * 3.9f
                            if (pass == 0) drawRect(l - 2f, t - 2f, l + 5.5f, t + 5.9f, fill(outline)) else drawRect(l, t, l + 3.6f, t + 4f, fill(color))
                        }
                    }
                }
            }
            "chevron" -> {
                val p = polygon(24f, 7f, 38f, 37f, 24f, 28f, 10f, 37f)
                drawPath(p, stroke(outline, 5.5f))
                drawPath(p, fill(color))
                drawPath(polygon(24f, 14f, 30.5f, 29f, 24f, 24.5f), fill(withAlpha(Color.WHITE, 80)))
                drawPath(Path().apply { moveTo(13f, 42f); lineTo(24f, 34.5f); lineTo(35f, 42f) }, stroke(color, 2.6f))
            }
            "needle" -> {
                // A compass: disc, rose ticks and a two-tone needle.
                drawCircle(24f, 24f, 17f, fill(outline))
                drawCircle(24f, 24f, 17f, stroke(color, 2.4f))
                for (i in 0 until 8) {
                    val a = Math.toRadians(i * 45.0)
                    val r = if (i % 2 == 0) 12.5f else 14f
                    drawLine(24f + r * sin(a).toFloat(), 24f - r * cos(a).toFloat(), 24f + 15.4f * sin(a).toFloat(), 24f - 15.4f * cos(a).toFloat(), stroke(withAlpha(color, 160), 1.2f))
                }
                drawPath(polygon(24f, 3f, 30.5f, 25f, 17.5f, 25f), stroke(outline, 3f))
                drawPath(polygon(24f, 3f, 30.5f, 25f, 17.5f, 25f), fill(color))
                drawPath(polygon(24f, 41f, 28.5f, 25f, 19.5f, 25f), fill(withAlpha(color, 110)))
                drawCircle(24f, 25f, 2.6f, fill(outline))
            }
            "blade" -> {
                val p = polygon(24f, 3f, 29f, 24f, 40f, 38f, 26.5f, 33f, 24f, 44f, 21.5f, 33f, 8f, 38f, 19f, 24f)
                drawPath(p, stroke(withAlpha(color, 70), 9f))
                drawPath(p, stroke(outline, 3.6f))
                drawPath(p, fill(color))
                drawPath(polygon(24f, 9f, 26.5f, 26f, 24f, 37f, 21.5f, 26f), fill(withAlpha(Color.WHITE, 130)))
            }
            else -> {
                drawCircle(24f, 24f, 18f, fill(withAlpha(color, 55)))
                val p = polygon(24f, 7f, 37f, 38f, 24f, 31f, 11f, 38f)
                drawPath(p, stroke(outline, 5f))
                drawPath(p, fill(color))
                drawPath(polygon(24f, 7f, 24f, 31f, 11f, 38f), fill(withAlpha(Color.WHITE, 60)))
            }
        }
    }

    /** A soft wedge pointing up, centred on the bitmap centre so it rotates around the player. */
    fun cone(color: Int, widthDeg: Int, density: Float): Bitmap = draw(180, 180, density) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(90f, 90f, 90f, intArrayOf(withAlpha(color, 150), withAlpha(color, 0)), floatArrayOf(0.1f, 1f), Shader.TileMode.CLAMP)
        }
        drawArc(RectF(0f, 0f, 180f, 180f), -90f - widthDeg / 2f, widthDeg.toFloat(), true, paint)
    }

    /** Destination pin, 40 x 52 dp, its tip at the bottom centre. [shape] is one of MapTokens.POI_SHAPES. */
    fun pin(shape: String, color: Int, outline: Int, density: Float): Bitmap = draw(40, 52, density) {
        drawOval(RectF(12f, 46f, 28f, 51f), fill(Color.argb(70, 0, 0, 0)))
        val body = when (shape) {
            "pixel" -> polygon(8f, 4f, 32f, 4f, 32f, 8f, 36f, 8f, 36f, 26f, 32f, 26f, 32f, 32f, 26f, 32f, 26f, 40f, 22f, 40f, 22f, 48f, 18f, 48f, 18f, 40f, 14f, 40f, 14f, 32f, 8f, 32f, 8f, 26f, 4f, 26f, 4f, 8f, 8f, 8f)
            "square" -> polygon(5f, 4f, 35f, 4f, 35f, 34f, 26f, 34f, 20f, 48f, 14f, 34f, 5f, 34f)
            "hex" -> polygon(20f, 3f, 36f, 12f, 36f, 28f, 20f, 48f, 4f, 28f, 4f, 12f)
            "diamond" -> polygon(20f, 2f, 37f, 20f, 20f, 48f, 3f, 20f)
            else -> Path().apply {
                moveTo(20f, 48f)
                cubicTo(16f, 38f, 4f, 31f, 4f, 19f)
                arcTo(RectF(4f, 3f, 36f, 35f), 180f, 180f)
                cubicTo(36f, 31f, 24f, 38f, 20f, 48f)
                close()
            }
        }
        drawPath(body, stroke(outline, 4.5f))
        drawPath(body, fill(color))
        val cy = if (shape == "diamond") 20f else 19f
        if (shape == "pixel") drawRect(14f, cy - 6f, 26f, cy + 6f, fill(outline)) else drawCircle(20f, cy, 6.2f, fill(outline))
    }

    fun dot(shape: String, color: Int, outline: Int, density: Float, sizeDp: Int = 26): Bitmap = draw(sizeDp, sizeDp, density) {
        val s = sizeDp.toFloat()
        val c = s / 2
        val r = c - 2f
        val path = when (shape) {
            "pixel", "square" -> Path().apply { addRoundRect(RectF(2f, 2f, s - 2, s - 2), if (shape == "pixel") 0f else 4f, if (shape == "pixel") 0f else 4f, Path.Direction.CW) }
            "hex" -> polygon(c, 2f, c + r * 0.9f, c - r / 2, c + r * 0.9f, c + r / 2, c, s - 2, c - r * 0.9f, c + r / 2, c - r * 0.9f, c - r / 2)
            "diamond" -> polygon(c, 1.5f, s - 1.5f, c, c, s - 1.5f, 1.5f, c)
            else -> Path().apply { addCircle(c, c, r, Path.Direction.CW) }
        }
        drawPath(path, fill(color))
        drawPath(path, stroke(outline, 2.5f))
    }

    /** Head of the turn arrow drawn on the road, pointing up. */
    fun turnHead(color: Int, outline: Int, density: Float): Bitmap = draw(26, 26, density) {
        val p = polygon(13f, 3f, 23f, 18f, 3f, 18f)
        drawPath(p, stroke(outline, 5f))
        drawPath(p, fill(color))
    }

    /** Time and length of a route: the first line of [text] large in the world's own font, the rest small below it. */
    fun routeCallout(text: String, world: MapOverlayColors, font: Typeface, bgColor: Int, textColor: Int, borderColor: Int, density: Float): Bitmap {
        val lines = text.split('\n')
        val large = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = textColor; textSize = 17f * world.fontScale.coerceIn(0.6f, 1.1f); typeface = font }
        val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = textColor; textSize = 12f; isFakeBoldText = true }
        val paints = lines.indices.map { if (it == 0) large else small }
        val heights = paints.map { it.fontMetrics.run { descent - ascent } }
        val w = lines.indices.maxOf { paints[it].measureText(lines[it]) } + 22
        val h = heights.sum() + 12
        return draw(w.toInt() + 1, h.toInt() + 1, density) {
            val panel = PanelPath.of(world.corners, RectF(1.5f, 1.5f, w - 1.5f, h - 1.5f), if (world.corners == "pixel") 6f else world.radius.coerceIn(2f, 11f))
            drawPath(panel, fill(bgColor))
            drawPath(panel, stroke(borderColor, 1.8f))
            var y = 6f
            lines.forEachIndexed { i, line ->
                drawText(line, (w - paints[i].measureText(line)) / 2, y - paints[i].fontMetrics.ascent, paints[i])
                y += heights[i]
            }
        }
    }

    private fun withAlpha(color: Int, alpha: Int) = Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
}
