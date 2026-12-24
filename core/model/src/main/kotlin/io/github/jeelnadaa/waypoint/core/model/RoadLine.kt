package io.github.jeelnadaa.waypoint.core.model

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** A route line prepared for matching GPS fixes to it and for moving along it. All distances in metres. */
class RoadLine(val points: List<GeoPoint>) {
    init { require(points.size >= 2) { "a road needs at least 2 points" } }

    private val cumulative = DoubleArray(points.size).also { for (i in 1 until points.size) it[i] = it[i - 1] + Geo.distance(points[i - 1], points[i]) }
    val length: Double get() = cumulative.last()

    data class Match(
        val progress: RouteProgress,
        /** To the closest part of the line, whichever part was chosen. */
        val nearestDistance: Double,
        /** Direction of the road at the matched point. */
        val roadBearing: Double,
    )

    /**
     * Where on the line [position] is. With only a position, that is the closest point. A driving direction [courseDeg]
     * and the last place [near] on the line decide between roads that lie close together: the way there and the way
     * back on one street, a loop, the lower and the upper level of a flyover.
     */
    fun match(position: GeoPoint, courseDeg: Double? = null, near: Double? = null): Match {
        val cosLat = cos(Geo.toRad(position.lat))
        val metersPerDegree = Geo.toRad(1.0) * Geo.EARTH_RADIUS_M
        var bestScore = Double.MAX_VALUE
        var best = 0
        var bestT = 0.0
        var nearest = Double.MAX_VALUE
        for (i in 0 until points.lastIndex) {
            val a = points[i]
            val b = points[i + 1]
            val ax = (a.lon - position.lon) * cosLat * metersPerDegree
            val ay = (a.lat - position.lat) * metersPerDegree
            val dx = (b.lon - a.lon) * cosLat * metersPerDegree
            val dy = (b.lat - a.lat) * metersPerDegree
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
            val distance = hypot(ax + t * dx, ay + t * dy)
            nearest = min(nearest, distance)
            if (distance >= bestScore) continue
            var score = distance
            if (near != null) score += min(MAX_JUMP_PENALTY, max(0.0, abs(cumulative[i] + t * (cumulative[i + 1] - cumulative[i]) - near) - FREE_JUMP_M) * 0.05)
            if (courseDeg != null && len2 > 0.0) {
                val turn = abs(Geo.angleDelta(Geo.bearing(a, b), courseDeg))
                score += max(0.0, turn - 60) / 120 * MAX_TURN_PENALTY
            }
            if (score < bestScore) {
                bestScore = score
                best = i
                bestT = t
            }
        }
        val along = cumulative[best] + bestT * (cumulative[best + 1] - cumulative[best])
        val a = points[best]
        val b = points[best + 1]
        val snapped = GeoPoint(a.lat + (b.lat - a.lat) * bestT, a.lon + (b.lon - a.lon) * bestT)
        return Match(
            RouteProgress(along, (length - along).coerceAtLeast(0.0), Geo.distance(position, snapped), snapped, best),
            nearest, bearingAt(along),
        )
    }

    /** How far along the line its point number [index] is. */
    fun at(index: Int): Double = cumulative[index.coerceIn(0, points.lastIndex)]

    fun pointAt(along: Double): GeoPoint {
        val i = segmentAt(along)
        val span = cumulative[i + 1] - cumulative[i]
        val t = if (span <= 0.0) 0.0 else ((along - cumulative[i]) / span).coerceIn(0.0, 1.0)
        val a = points[i]
        val b = points[i + 1]
        return GeoPoint(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t)
    }

    /** Direction of the road around [along]; looking a few metres back and ahead turns corners into curves. */
    fun bearingAt(along: Double, reach: Double = 7.0): Double {
        val a = pointAt((along - reach).coerceAtLeast(0.0))
        val b = pointAt((along + reach).coerceAtMost(length))
        val i = segmentAt(along)
        return if (Geo.distance(a, b) < 0.5) Geo.bearing(points[i], points[i + 1]) else Geo.bearing(a, b)
    }

    /** The part between two places on the line; empty when [to] is not ahead of [from]. */
    fun slice(from: Double, to: Double): List<GeoPoint> {
        val a = from.coerceIn(0.0, length)
        val b = to.coerceIn(0.0, length)
        if (b - a < 0.1) return emptyList()
        return buildList {
            add(pointAt(a))
            for (i in points.indices) if (cumulative[i] > a && cumulative[i] < b) add(points[i])
            add(pointAt(b))
        }
    }

    /** The segment (index of its first point) that [along] lies on. */
    fun segmentAt(along: Double): Int =
        cumulative.binarySearch(along).let { if (it >= 0) it else -it - 2 }.coerceIn(0, points.size - 2)

    private companion object {
        /** Moving on this far between two fixes says nothing about being on another part of the line. */
        const val FREE_JUMP_M = 150.0
        const val MAX_JUMP_PENALTY = 35.0
        const val MAX_TURN_PENALTY = 35.0
    }
}
