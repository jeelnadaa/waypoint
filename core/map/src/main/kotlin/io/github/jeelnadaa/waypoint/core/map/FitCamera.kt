package io.github.jeelnadaa.waypoint.core.map

import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.min
import kotlin.math.sinh
import kotlin.math.tan

/** The camera that shows all points in the free part of the map: a car's panel often covers half of it. */
internal object FitCamera {
    /** The map is this many dp wide at zoom 0. */
    private const val WORLD_DP = 512.0
    private const val CLOSEST = 16.5
    /** Room for the labels that stand on the routes. */
    private const val SIDE_DP = 64.0
    private const val TOP_DP = 48.0

    /** [width] and [height] of the free part in dp. The map must have the covered part set as its padding. */
    fun of(points: List<GeoPoint>, width: Double, height: Double): Pair<GeoPoint, Double>? {
        if (points.isEmpty() || width <= 0 || height <= 0) return null
        val west = points.minOf { it.lon }
        val east = points.maxOf { it.lon }
        val top = points.minOf { y(it.lat) }
        val bottom = points.maxOf { y(it.lat) }
        val w = width - 2 * min(SIDE_DP, width * 0.18)
        val h = height - 2 * min(TOP_DP, height * 0.18)
        val scale = min(w / ((east - west) / 360).coerceAtLeast(1e-9), h / (bottom - top).coerceAtLeast(1e-9)) / WORLD_DP
        val middle = (top + bottom) / 2
        return GeoPoint(Math.toDegrees(atan(sinh(PI * (1 - 2 * middle)))), (west + east) / 2) to log2(scale).coerceIn(1.0, CLOSEST)
    }

    /** Web Mercator, 0 at the top and 1 at the bottom. */
    internal fun y(lat: Double): Double = Math.toRadians(lat.coerceIn(-85.0, 85.0)).let { (1 - ln(tan(it) + 1 / cos(it)) / PI) / 2 }
}
