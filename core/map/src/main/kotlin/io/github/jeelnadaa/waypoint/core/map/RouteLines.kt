package io.github.jeelnadaa.waypoint.core.map

import io.github.jeelnadaa.waypoint.core.model.Format
import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.JamLevel
import io.github.jeelnadaa.waypoint.core.model.RoadLine
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.TrafficIncident
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.core.nav.GuidanceState
import io.github.jeelnadaa.waypoint.core.nav.RouteAlternatives
import io.github.jeelnadaa.waypoint.core.nav.RouteLabels

/** Turns routes into what the map draws. Shared by the phone and Android Auto. */
object RouteLines {
    /** This much quicker is worth telling the driver about. */
    const val WORTH_SWITCHING_S = -90.0
    /** A fix comes every second; a late one still finds line ahead. */
    private const val LEAD_S = 1.6
    private const val INCIDENT_NEAR_M = 60.0

    /** Routes to choose from: the selected one solid, the others tappable with their live time difference. */
    fun planning(routes: List<Route>, selected: Int, units: Units = Units.METRIC): List<MapRoute> {
        val ref = routes.getOrNull(selected) ?: return emptyList()
        val labels = RouteLabels.spread(routes.map { it.points })
        return routes.mapIndexed { i, r ->
            MapRoute(
                points = r.points, primary = i == selected, index = i,
                callout = RouteAlternatives.calloutLabel(r.durationSeconds, r.distanceMeters, units, (r.durationSeconds - ref.durationSeconds).takeIf { i != selected }),
                calloutPoint = labels[i],
                faster = i != selected && RouteAlternatives.isFaster(r, ref),
                jams = jams(r, 0, r.points.lastIndex),
            )
        }
    }

    /**
     * Where the labels of a trip stand: the route itself first, then [alternatives]. While following, just after each
     * fork; with the whole trip in view ([overview]), spread over what is still ahead of [here]. Takes a moment for a
     * long route, so ask again only when one of these changes.
     */
    fun labelPoints(route: Route, alternatives: List<Route>, overview: Boolean, here: GeoPoint? = null): List<GeoPoint?> {
        if (!overview) return listOf(null) + RouteLabels.atForks(route.points, alternatives.map { it.points })
        return RouteLabels.spread((listOf(route) + alternatives).map { r ->
            if (here == null || r.points.size < 2) r.points else RoadLine(r.points).let { it.slice(it.match(here).progress.distanceAlong, it.length) }
        })
    }

    /** Signs at accidents and road works, only those on [routes]: the others are noise while a way is shown. */
    fun incidentsOn(routes: List<List<GeoPoint>>, all: List<TrafficIncident>): List<TrafficIncident> {
        if (all.isEmpty()) return all
        val roads = routes.filter { it.size >= 2 }.map { r ->
            val margin = 0.001
            RoadLine(r) to doubleArrayOf(r.minOf { it.lat } - margin, r.maxOf { it.lat } + margin, r.minOf { it.lon } - margin, r.maxOf { it.lon } + margin)
        }
        return all.filter { i ->
            roads.any { (road, box) -> i.point.lat in box[0]..box[1] && i.point.lon in box[2]..box[3] && road.match(i.point).nearestDistance <= INCIDENT_NEAR_M }
        }
    }

    /**
     * An active trip: the road already driven disappears behind the player, the leg to the next stop is solid with its
     * jams, later legs are dashed, and other ways carry how much time they would cost or save from here.
     * While moving, the line starts where the player will be shortly; [MapRoute.head] fills the way there.
     */
    fun trip(
        route: Route,
        guidance: GuidanceState?,
        alternatives: List<Route>,
        deltas: List<Double>,
        speedMps: Double = 0.0,
        units: Units = Units.METRIC,
        overview: Boolean = false,
        labels: List<GeoPoint?> = labelPoints(route, alternatives, overview),
    ): List<MapRoute> = buildList {
        val pts = route.points
        if (pts.size < 2) return@buildList
        val progress = guidance?.progress?.takeIf { !guidance.offRoute }
        val from = (progress?.segmentIndex ?: 0).coerceIn(0, pts.lastIndex - 1)
        val leg = (guidance?.currentLegIndex ?: 0).coerceIn(0, (route.legs.size - 1).coerceAtLeast(0))
        val split = if (leg < route.legs.lastIndex) {
            route.legs.take(leg + 1).sumOf { (it.points.size - 1).coerceAtLeast(0) }.coerceIn(from + 1, pts.lastIndex)
        } else pts.lastIndex
        val road = progress?.let { RoadLine(pts) }
        val left = guidance?.secondsRemaining ?: route.durationSeconds
        val label = labels.firstOrNull()?.let { RouteAlternatives.calloutLabel(left, guidance?.distanceRemaining ?: route.distanceMeters, units) }
        val lead = if (road != null && speedMps > 0.5) progress.distanceAlong + speedMps * LEAD_S else null
        // Close to the end of a leg the rest is short enough to redraw as a whole.
        if (road != null && lead != null && road.segmentAt(lead) < split && lead < road.length) {
            val seg = road.segmentAt(lead)
            val level = route.traffic?.jams.orEmpty().firstOrNull { seg >= it.begin && seg < it.end }?.level
            add(MapRoute(listOf(road.pointAt(lead)) + pts.subList(seg + 1, split + 1), primary = true, index = 0,
                jams = jams(route, seg, split, road.pointAt(lead)), head = RouteHead(progress.distanceAlong, lead, level),
                callout = label, calloutPoint = labels.firstOrNull()))
        } else {
            val start = progress?.snapped ?: pts[from]
            add(MapRoute(listOf(start) + pts.subList(from + 1, split + 1), primary = true, index = 0, jams = jams(route, from, split, start), callout = label, calloutPoint = labels.firstOrNull()))
        }
        if (split < pts.lastIndex) add(MapRoute(pts.subList(split, pts.size), primary = false, index = -1, futureLeg = true))
        alternatives.forEachIndexed { i, alt ->
            val delta = deltas.getOrElse(i) { alt.durationSeconds - route.durationSeconds }
            // Only the way still ahead: the road already driven is behind on every route.
            val here = if (road != null && lead != null) road.pointAt(lead) else progress?.snapped
            val whole = alt.points.takeIf { it.size >= 2 }?.let(::RoadLine) ?: return@forEachIndexed
            val passed = here?.let { whole.match(it).progress }
            val ahead = passed?.let { whole.slice(it.distanceAlong, whole.length) } ?: alt.points
            if (ahead.size < 2) return@forEachIndexed
            val meters = alt.distanceMeters * (1 - (passed?.distanceAlong ?: 0.0) / whole.length.coerceAtLeast(1.0))
            add(MapRoute(
                points = ahead, primary = false, index = i + 1,
                callout = if (overview) RouteAlternatives.calloutLabel((left + delta).coerceAtLeast(60.0), meters, units, delta)
                else RouteAlternatives.deltaLabel(delta) + "\n" + Format.distance(meters, units),
                calloutPoint = labels.getOrNull(i + 1), faster = delta <= WORTH_SWITCHING_S,
                jams = jams(alt, passed?.segmentIndex ?: 0, alt.points.lastIndex, ahead.first()),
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

    /** Jams between two points of the route; one that has begun already starts at [start]. */
    private fun jams(route: Route, from: Int, to: Int, start: GeoPoint? = null): List<JamLine> = route.traffic?.jams.orEmpty().mapNotNull { j ->
        val a = j.begin.coerceAtLeast(from)
        val b = j.end.coerceAtMost(to)
        if (b <= a) null else JamLine(if (a == from && start != null) listOf(start) + route.points.subList(a + 1, b + 1) else route.points.subList(a, b + 1), j.level)
    }
}

/** A slow stretch drawn over a route. */
data class JamLine(val points: List<GeoPoint>, val level: JamLevel)
