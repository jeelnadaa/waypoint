package io.github.jeelnadaa.waypoint.core.map

import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.JamLevel
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.nav.GuidanceState
import io.github.jeelnadaa.waypoint.core.nav.RouteAlternatives

/** Turns routes into what the map draws. Shared by the phone and Android Auto. */
object RouteLines {
    /** This much quicker is worth telling the driver about. */
    const val WORTH_SWITCHING_S = -90.0

    /** Routes to choose from: the selected one solid, the others tappable with their live time difference. */
    fun planning(routes: List<Route>, selected: Int): List<MapRoute> {
        val ref = routes.getOrNull(selected) ?: return emptyList()
        return routes.mapIndexed { i, r ->
            MapRoute(
                points = r.points, primary = i == selected, index = i,
                callout = RouteAlternatives.calloutLabel(r, ref, isPrimary = i == selected),
                calloutPoint = RouteAlternatives.calloutPoint(r, routes.filterIndexed { j, _ -> j != i }),
                faster = i != selected && RouteAlternatives.isFaster(r, ref),
                jams = jams(r, 0, r.points.lastIndex),
            )
        }
    }

    /**
     * An active trip: the road already driven disappears behind the player, the leg to the next stop is solid with its
     * jams, later legs are dashed, and other ways carry how much time they would cost or save from here.
     */
    fun trip(route: Route, guidance: GuidanceState?, alternatives: List<Route>, deltas: List<Double>): List<MapRoute> = buildList {
        val pts = route.points
        if (pts.size < 2) return@buildList
        val progress = guidance?.progress?.takeIf { !guidance.offRoute }
        val from = (progress?.segmentIndex ?: 0).coerceIn(0, pts.lastIndex - 1)
        val leg = (guidance?.currentLegIndex ?: 0).coerceIn(0, (route.legs.size - 1).coerceAtLeast(0))
        val split = if (leg < route.legs.lastIndex) {
            route.legs.take(leg + 1).sumOf { (it.points.size - 1).coerceAtLeast(0) }.coerceIn(from + 1, pts.lastIndex)
        } else pts.lastIndex
        val start = progress?.snapped ?: pts[from]
        add(MapRoute(listOf(start) + pts.subList(from + 1, split + 1), primary = true, index = 0, jams = jams(route, from, split)))
        if (split < pts.lastIndex) add(MapRoute(pts.subList(split, pts.size), primary = false, index = -1, futureLeg = true))
        alternatives.forEachIndexed { i, alt ->
            val delta = deltas.getOrElse(i) { alt.durationSeconds - route.durationSeconds }
            add(MapRoute(
                points = alt.points, primary = false, index = i + 1, callout = RouteAlternatives.deltaLabel(delta),
                calloutPoint = RouteAlternatives.calloutPoint(alt, listOf(route)), faster = delta <= WORTH_SWITCHING_S,
            ))
        }
    }

    /** The bend of the next turn, drawn as an arrow on the road once it is near. */
    fun turnArrow(route: Route, guidance: GuidanceState?, showWithinMeters: Double = 400.0): List<GeoPoint> {
        val next = guidance?.next ?: return emptyList()
        if (guidance.offRoute || guidance.arrived || next.distanceMeters > showWithinMeters) return emptyList()
        val pts = route.points
        var offset = 0
        val at = route.legs.firstNotNullOfOrNull { leg ->
            (offset + next.maneuver.beginShapeIndex).takeIf { leg.maneuvers.any { it === next.maneuver } }.also { offset += (leg.points.size - 1).coerceAtLeast(0) }
        } ?: return emptyList()
        if (at !in 1 until pts.lastIndex) return emptyList()
        return walk(pts, at, -1, 28.0).reversed() + pts[at] + walk(pts, at, 1, 34.0)
    }

    /** Points up to [meters] away from [at] along the line, ending exactly there. */
    private fun walk(pts: List<GeoPoint>, at: Int, step: Int, meters: Double): List<GeoPoint> = buildList {
        var left = meters
        var i = at
        while (i + step in pts.indices && left > 0) {
            val a = pts[i]
            val b = pts[i + step]
            val d = Geo.distance(a, b)
            if (d > left) {
                val f = left / d
                add(GeoPoint(a.lat + (b.lat - a.lat) * f, a.lon + (b.lon - a.lon) * f))
                return@buildList
            }
            add(b)
            left -= d
            i += step
        }
    }

    private fun jams(route: Route, from: Int, to: Int): List<JamLine> = route.traffic?.jams.orEmpty().mapNotNull { j ->
        val a = j.begin.coerceAtLeast(from)
        val b = j.end.coerceAtMost(to)
        if (b <= a) null else JamLine(route.points.subList(a, b + 1), j.level)
    }
}

/** A slow stretch drawn over a route. */
data class JamLine(val points: List<GeoPoint>, val level: JamLevel)
