package io.github.jeelnadaa.waypoint.ui.home

import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.Maneuver
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteProgress

data class NextManeuver(val maneuver: Maneuver, val distanceMeters: Double)

/** Pure trip helpers (unit-tested). */
object TripMath {
    /** Index of each maneuver in the joined route geometry ([Route.points]). */
    fun globalIndices(route: Route): List<Pair<Maneuver, Int>> {
        var offset = 0
        return route.legs.flatMapIndexed { i, leg ->
            val list = leg.maneuvers.map { it to (it.beginShapeIndex + offset) }
            offset += (leg.points.size - 1).coerceAtLeast(0)
            list
        }
    }

    /** The first maneuver ahead of the current position, with the distance to it along the route. */
    fun next(route: Route, progress: RouteProgress): NextManeuver? {
        val pts = route.points
        if (pts.size < 2) return null
        val ahead = globalIndices(route).firstOrNull { (_, idx) -> idx > progress.segmentIndex } ?: return null
        var d = Geo.distance(progress.snapped, pts[progress.segmentIndex + 1])
        for (i in progress.segmentIndex + 1 until ahead.second.coerceAtMost(pts.lastIndex)) d += Geo.distance(pts[i], pts[i + 1])
        return NextManeuver(ahead.first, d)
    }

    /** Remaining time, scaling the route's duration by the share of distance left. */
    fun remainingSeconds(route: Route, progress: RouteProgress): Double =
        if (route.distanceMeters <= 0) 0.0 else route.durationSeconds * (progress.distanceRemaining / route.distanceMeters)

    /** Valhalla maneuver types that turn left, right or go straight, for the arrow icon. */
    fun direction(type: Int): Int = when (type) {
        9, 10, 11, 12 -> 1 // slight, normal, sharp, u-turn right
        13, 14, 15, 16 -> -1 // u-turn, sharp, normal, slight left
        18, 20, 23, 37 -> 1 // ramp, exit, keep, merge right
        19, 21, 24, 38 -> -1 // ramp, exit, keep, merge left
        else -> 0
    }
}
