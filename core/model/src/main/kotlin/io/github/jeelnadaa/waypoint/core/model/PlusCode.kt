package io.github.jeelnadaa.waypoint.core.model

import kotlin.math.floor

/** Open Location Codes ("7JFJ9QHG+PR"), and the short ones people share with a town ("9QHG+PR Indore"). */
object PlusCode {
    private const val DIGITS = "23456789CFGHJMPQRVWX"
    private val CODE = Regex("(?<![\\w+])([$DIGITS]{4}|[$DIGITS]{6}|[$DIGITS]{8})\\+([$DIGITS]{2,3})(?![\\w+])", RegexOption.IGNORE_CASE)
    private val STEPS = doubleArrayOf(20.0, 1.0, 0.05, 0.0025, 0.000125)

    /** The code in [text] and what stands around it (the town of a short code). */
    fun find(text: String): Pair<String, String>? = CODE.find(text)?.let { m ->
        m.value.uppercase() to (text.removeRange(m.range).trim(' ', ',', '\n'))
    }

    fun isShort(code: String): Boolean = code.indexOf('+') < 8

    /** Middle of the code's square. A short code needs [near], a place within about 40 km. */
    fun decode(code: String, near: GeoPoint? = null): GeoPoint? {
        val c = code.uppercase()
        val missing = 8 - c.indexOf('+')
        if (missing == 0) return middle(c.replace("+", ""))
        if (near == null || missing < 0) return null
        val p = middle(encode(near).take(missing) + c.replace("+", "")) ?: return null
        // The nearest square with these last digits may lie across the edge of the reference's own square.
        val size = STEPS[missing / 2 - 1]
        fun closest(v: Double, ref: Double) = when {
            v - ref > size / 2 -> v - size
            ref - v > size / 2 -> v + size
            else -> v
        }
        return GeoPoint(closest(p.lat, near.lat), closest(p.lon, near.lon))
    }

    /** The first ten digits, without the plus. */
    internal fun encode(p: GeoPoint): String = buildString {
        var lat = (p.lat + 90).coerceIn(0.0, 180 - 1e-9)
        var lon = (p.lon + 180).mod(360.0)
        for (s in STEPS) {
            val a = floor(lat / s + 1e-9).toInt().coerceIn(0, 19)
            val o = floor(lon / s + 1e-9).toInt().coerceIn(0, 19)
            append(DIGITS[a]).append(DIGITS[o])
            lat -= a * s
            lon -= o * s
        }
    }

    private fun middle(digits: String): GeoPoint? {
        if (digits.length < 10) return null
        var lat = -90.0
        var lon = -180.0
        for (i in STEPS.indices) {
            lat += DIGITS.indexOf(digits[2 * i]) * STEPS[i]
            lon += DIGITS.indexOf(digits[2 * i + 1]) * STEPS[i]
        }
        val half = STEPS.last() / 2
        return GeoPoint(lat + half, lon + half).takeIf { it.lat in -90.0..90.0 && it.lon in -180.0..180.0 }
    }
}
