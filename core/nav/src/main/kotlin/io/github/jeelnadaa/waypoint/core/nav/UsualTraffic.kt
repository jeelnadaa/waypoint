package io.github.jeelnadaa.waypoint.core.nav

import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import java.util.TimeZone
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** How much quicker (above 1) or slower than on average a road is driven. */
fun interface Traffic {
    /** At [place], in a town or city if [urban], [afterSeconds] from now. */
    fun speedup(place: GeoPoint, urban: Boolean, mode: TravelMode, afterSeconds: Double): Double

    companion object {
        val AVERAGE = Traffic { _, _, _, _ -> 1.0 }
    }
}

/**
 * The traffic one can expect in India at this hour and weekday, without a traffic service (SPEC.md §7.5): at three in
 * the morning a city is driven at twice the speed of half past six in the evening. The course of the day is the mean
 * of ten Indian cities (TomTom Traffic Index 2025). With it and the city's own level their average speeds in every hour
 * of the week are met within 4 %, for a city that was left out within 10 %; before, they were 21 % off. Small towns hardly slow down (Akbar, Couture, Duranton, Storeygard: "Mobility and
 * Congestion in Urban India", 154 cities). [own] is what this driver's trips have taught.
 */
class UsualTraffic(
    private val now: () -> Long,
    private val zone: () -> TimeZone = TimeZone::getDefault,
    private val own: (GeoPoint, Boolean, TravelMode) -> Double = { _, _, _ -> 1.0 },
) : Traffic {
    override fun speedup(place: GeoPoint, urban: Boolean, mode: TravelMode, afterSeconds: Double): Double {
        val city = CITIES.firstOrNull { it.covers(place) }
        val swing = (city?.swing ?: TOWN_SWING) * (if (urban) 1.0 else COUNTRY_SWING)
        // Between the cars a motorbike gets through; it loses about half as much.
        val rides = if (mode == TravelMode.MOTORBIKE) 0.6 else 1.0
        val level = if (urban && city != null) city.level else 1.0
        return hour(now() + (afterSeconds * 1000).toLong()).pow(swing * rides) * level * own(place, urban, mode)
    }

    /** Speed at this time as a part of the day's average, in a large city. */
    internal fun hour(ms: Long): Double {
        // Each value stands for the middle of its hour; 1970-01-01 was a Thursday.
        val hours = (ms + zone().getOffset(ms)) / 3_600_000.0 - 0.5
        val h = floor(hours).toLong()
        val f = hours - h
        return at(h) * (1 - f) + at(h + 1) * f
    }

    private fun at(hour: Long): Double {
        val day = Math.floorMod(Math.floorDiv(hour, 24L) + 3, 7L).toInt() // 0 = Monday
        return (if (day < 5) WEEKDAY else if (day == 5) SATURDAY else SUNDAY)[Math.floorMod(hour, 24L).toInt()]
    }

    private class City(val center: GeoPoint, millions: Double, measured: Double?) {
        private val radius = (7_000 * sqrt(millions)).coerceAtMost(30_000.0)
        /** Large cities are slower than their roads: the measured ones by 17 % on average. */
        val level = measured ?: (1 - 0.17 * min(1.0, sqrt(millions / 5)))
        val swing = TOWN_SWING + (1 - TOWN_SWING) * min(1.0, sqrt(millions / 4))
        fun covers(p: GeoPoint) = kotlin.math.abs(p.lat - center.lat) < 0.3 && Geo.distance(center, p) < radius
    }

    private companion object {
        const val TOWN_SWING = 0.4
        const val COUNTRY_SWING = 0.5

        private val WEEKDAY = doubleArrayOf(1.46, 1.52, 1.57, 1.61, 1.56, 1.44, 1.37, 1.23, 1.10, 0.97, 0.93, 0.91, 0.92, 0.94, 0.95, 0.93, 0.90, 0.83, 0.80, 0.87, 0.99, 1.11, 1.23, 1.35)
        private val SATURDAY = doubleArrayOf(1.45, 1.52, 1.58, 1.61, 1.55, 1.42, 1.37, 1.27, 1.17, 1.07, 0.99, 0.93, 0.90, 0.91, 0.91, 0.90, 0.87, 0.83, 0.81, 0.85, 0.95, 1.04, 1.16, 1.29)
        private val SUNDAY = doubleArrayOf(1.41, 1.49, 1.55, 1.59, 1.56, 1.48, 1.43, 1.34, 1.26, 1.20, 1.15, 1.09, 1.08, 1.09, 1.08, 1.06, 1.03, 0.99, 0.96, 0.98, 1.05, 1.12, 1.24, 1.38)

        /**
         * The cities of the subcontinent with 700,000 people or more: latitude, longitude, millions (Natural Earth, public
         * domain), and for ten of them their measured speed as a part of what [RoadTimes] says for trips in them.
         */
        private val CITIES = ("""
            19.02,72.86,19.0,0.80 28.67,77.23,15.9,1.07 22.50,88.32,14.8,0.70 23.73,90.41,12.8 24.87,66.99,12.1 13.09,80.28,7.2,0.83 12.97,77.56,6.8,0.73 31.56,74.35,6.6 17.40,78.48,6.4,0.73
            23.03,72.58,5.4,0.90 18.53,73.85,4.7,0.80 22.33,91.80,4.5 21.20,72.84,3.8 26.46,80.32,3.2 26.92,75.81,2.9,0.92 26.86,80.91,2.7 31.41,73.11,2.6 21.17,79.09,2.5
            25.63,85.13,2.2 22.72,75.86,2.0 33.60,73.04,1.9 22.31,73.18,1.8 23.25,77.41,1.7 11.00,76.95,1.7 30.93,75.87,1.6 27.17,78.01,1.6 19.25,73.16,1.6
            22.84,89.56,1.6 17.73,83.30,1.5 30.20,71.45,1.5 10.02,76.22,1.5,0.84 32.16,74.18,1.5 20.00,73.78,1.5 25.38,68.37,1.5 29.00,77.70,1.4 28.44,77.31,1.4
            25.33,83.00,1.4 28.66,77.41,1.3 23.69,86.98,1.3 34.01,71.53,1.3 22.79,86.20,1.3 9.92,78.12,1.3 23.18,79.95,1.3 22.31,70.80,1.3 23.80,86.42,1.2
            31.64,74.87,1.2 18.01,79.58,1.2 25.46,81.84,1.2 34.15,73.20,1.2 34.10,74.81,1.1 16.52,80.63,1.1 19.90,75.32,1.1 21.22,81.43,1.1 17.67,75.90,1.1
            23.37,85.33,1.0 26.29,73.01,1.0 26.16,91.77,1.0 30.72,76.78,1.0 26.23,78.18,1.0 8.50,76.95,1.0 11.25,75.77,1.0 10.81,78.69,1.0 27.72,85.31,0.9
            15.36,75.12,0.9 12.31,76.66,0.9 21.24,81.63,0.9 11.67,78.18,0.9 31.34,75.57,0.9 20.27,85.83,0.8 25.18,75.83,0.8 25.45,78.56,0.8 28.35,79.42,0.8
            24.38,88.60,0.8 27.89,78.06,0.8 19.35,73.13,0.8 32.71,74.84,0.8 28.84,78.75,0.8 33.70,73.16,0.8 12.90,74.85,0.8 30.22,67.02,0.8 16.70,74.22,0.8
            20.95,77.77,0.7 30.32,78.05,0.7
        """).trim().split(Regex("\\s+")).map { c -> c.split(',').map(String::toDouble).let { City(GeoPoint(it[0], it[1]), it[2], it.getOrNull(3)) } }
    }
}
