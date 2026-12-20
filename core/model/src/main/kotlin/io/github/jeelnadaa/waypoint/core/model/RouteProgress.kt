package io.github.jeelnadaa.waypoint.core.model

import kotlin.math.cos

/** Where a position is along a route line. All distances in metres. */
data class RouteProgress(
    val distanceAlong: Double,
    val distanceRemaining: Double,
    /** Distance from the position to the nearest point on the route. */
    val offRouteDistance: Double,
    val snapped: GeoPoint,
    val segmentIndex: Int,
) {
    companion object {
        /**
         * Projects [position] onto the polyline [points]. Uses a local equirectangular projection per
         * segment, which is accurate to well under a metre at street scale.
         */
        fun compute(points: List<GeoPoint>, position: GeoPoint): RouteProgress {
            require(points.size >= 2) { "a route needs at least 2 points" }
            val cumulative = DoubleArray(points.size)
            for (i in 1 until points.size) cumulative[i] = cumulative[i - 1] + Geo.distance(points[i - 1], points[i])
            val total = cumulative.last()

            var best = Double.MAX_VALUE
            var bestIndex = 0
            var bestT = 0.0
            val cosLat = cos(Geo.toRad(position.lat))
            for (i in 0 until points.size - 1) {
                val a = points[i]
                val b = points[i + 1]
                val ax = (a.lon - position.lon) * cosLat
                val ay = a.lat - position.lat
                val bx = (b.lon - position.lon) * cosLat
                val by = b.lat - position.lat
                val dx = bx - ax
                val dy = by - ay
                val len2 = dx * dx + dy * dy
                val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
                val px = ax + t * dx
                val py = ay + t * dy
                val d2 = px * px + py * py
                if (d2 < best) {
                    best = d2
                    bestIndex = i
                    bestT = t
                }
            }
            val a = points[bestIndex]
            val b = points[bestIndex + 1]
            val snapped = GeoPoint(a.lat + (b.lat - a.lat) * bestT, a.lon + (b.lon - a.lon) * bestT)
            val along = cumulative[bestIndex] + Geo.distance(a, snapped)
            return RouteProgress(
                distanceAlong = along,
                distanceRemaining = (total - along).coerceAtLeast(0.0),
                offRouteDistance = Geo.distance(position, snapped),
                snapped = snapped,
                segmentIndex = bestIndex,
            )
        }
    }
}
