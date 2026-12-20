package io.github.jeelnadaa.waypoint.core.nav

import io.github.jeelnadaa.waypoint.core.model.Units
import kotlin.math.abs

/** Spoken distances (SPEC.md §6.2). Every announcement snaps to one of these, so each can be a pre-recorded sentence. */
object DistanceBuckets {
    data class Bucket(val key: String, val meters: Double)

    private const val FT = 0.3048
    private const val MI = 1609.344

    val METRIC = listOf(50, 100, 200, 300, 500, 800, 1000, 1500, 2000, 3000, 5000).map {
        Bucket(if (it < 1000) "${it}m" else "${it / 1000.0}".removeSuffix(".0") + "km", it.toDouble())
    }

    val IMPERIAL = listOf(
        Bucket("100ft", 100 * FT), Bucket("300ft", 300 * FT), Bucket("500ft", 500 * FT), Bucket("1000ft", 1000 * FT),
        Bucket("0.25mi", 0.25 * MI), Bucket("0.5mi", 0.5 * MI), Bucket("0.75mi", 0.75 * MI), Bucket("1mi", MI),
        Bucket("2mi", 2 * MI), Bucket("3mi", 3 * MI), Bucket("5mi", 5 * MI),
    )

    fun of(units: Units) = if (units == Units.METRIC) METRIC else IMPERIAL

    fun snap(meters: Double, units: Units): Bucket = of(units).minBy { abs(it.meters - meters) }
}
