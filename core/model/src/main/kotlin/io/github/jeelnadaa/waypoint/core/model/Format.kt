package io.github.jeelnadaa.waypoint.core.model

import kotlin.math.roundToInt
import kotlin.math.roundToLong

object Format {
    private const val METERS_PER_MILE = 1609.344
    private const val FEET_PER_METER = 3.28084

    fun distance(meters: Double, units: Units): String = when (units) {
        Units.METRIC -> when {
            meters < 1000 -> "${roundTo(meters, if (meters < 100) 10 else 50)} m"
            meters < 10_000 -> "${oneDecimal(meters / 1000)} km"
            else -> "${(meters / 1000).roundToLong()} km"
        }
        Units.IMPERIAL -> {
            val miles = meters / METERS_PER_MILE
            when {
                miles < 0.1 -> "${roundTo(meters * FEET_PER_METER, 50)} ft"
                miles < 10 -> "${oneDecimal(miles)} mi"
                else -> "${miles.roundToLong()} mi"
            }
        }
    }

    fun duration(seconds: Double): String {
        val totalMin = (seconds / 60).roundToInt().coerceAtLeast(1)
        val h = totalMin / 60
        val m = totalMin % 60
        return when {
            h == 0 -> "$m min"
            m == 0 -> "$h h"
            else -> "$h h $m min"
        }
    }

    private fun roundTo(value: Double, step: Int): Int = ((value / step).roundToInt() * step).coerceAtLeast(step)

    private fun oneDecimal(v: Double): String {
        val tenths = (v * 10).roundToLong()
        return "${tenths / 10}.${tenths % 10}"
    }
}
