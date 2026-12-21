package io.github.jeelnadaa.waypoint.core.themes

import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Lightweight NOAA-style sunrise/sunset check for automatic day/night map styles (no network or database).
 * Falls back to 06:00–18:30 local time when no GPS position is available or in polar day/night.
 */
object SunTimes {
    private const val ZENITH_DEG = 90.833 // official sunrise/sunset including refraction

    fun isNight(nowMs: Long, position: GeoPoint?, zone: ZoneId = ZoneId.systemDefault()): Boolean {
        val zdt = Instant.ofEpochMilli(nowMs).atZone(zone)
        val localMinutes = zdt.hour * 60 + zdt.minute
        val range = if (position != null) daylightMinutesUtc(zdt.toLocalDate(), position) else null
        if (range == null) {
            return localMinutes < 6 * 60 || localMinutes >= 18 * 60 + 30
        }
        val offsetMinutes = zdt.offset.totalSeconds / 60.0
        val sunriseLocal = wrapDay(range.first + offsetMinutes)
        val sunsetLocal = wrapDay(range.second + offsetMinutes)
        val nowLocal = localMinutes.toDouble()
        return if (sunriseLocal < sunsetLocal) {
            nowLocal < sunriseLocal || nowLocal >= sunsetLocal
        } else {
            // Handles high-latitude offset wrapping past midnight UTC.
            nowLocal >= sunsetLocal && nowLocal < sunriseLocal
        }
    }

    /** Returns (sunriseUtcMinutes, sunsetUtcMinutes), or null for polar day/night. */
    internal fun daylightMinutesUtc(date: LocalDate, point: GeoPoint): Pair<Double, Double>? {
        val n = date.dayOfYear
        val gamma = 2.0 * Math.PI / 365.0 * (n - 1)
        val eqTime = 229.18 * (0.000075 + 0.001868 * cos(gamma) - 0.032077 * sin(gamma) -
            0.014615 * cos(2 * gamma) - 0.040849 * sin(2 * gamma))
        val decl = 0.006918 - 0.399912 * cos(gamma) + 0.070257 * sin(gamma) -
            0.006758 * cos(2 * gamma) + 0.000907 * sin(2 * gamma) -
            0.002697 * cos(3 * gamma) + 0.00148 * sin(3 * gamma)
        val latRad = Math.toRadians(point.lat.coerceIn(-89.0, 89.0))
        val cosHa = cos(Math.toRadians(ZENITH_DEG)) / (cos(latRad) * cos(decl)) - tan(latRad) * tan(decl)
        if (cosHa !in -1.0..1.0) return null
        val haDeg = Math.toDegrees(acos(cosHa))
        val sunrise = 720.0 - 4.0 * (point.lon + haDeg) - eqTime
        val sunset = 720.0 - 4.0 * (point.lon - haDeg) - eqTime
        return sunrise to sunset
    }

    private fun wrapDay(minutes: Double): Double {
        var m = minutes % 1440.0
        if (m < 0) m += 1440.0
        return m
    }
}
