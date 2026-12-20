package io.github.jeelnadaa.waypoint.core.nav

import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Maneuver
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteProgress
import io.github.jeelnadaa.waypoint.core.model.Units
import kotlin.math.max

enum class GuidanceEventType { DEPART, MANEUVER, ARRIVE_SOON, ARRIVED, ARRIVED_STOP, REROUTING, BACK_ON_ROUTE }

data class GuidanceEvent(
    val type: GuidanceEventType,
    val maneuver: Maneuver? = null,
    /** Spoken distance for MANEUVER announcements; null means "now". */
    val bucket: DistanceBuckets.Bucket? = null,
    /** 1-based stop number for ARRIVED_STOP. */
    val stopNumber: Int? = null,
) {
    val isNow: Boolean get() = type == GuidanceEventType.MANEUVER && bucket == null
}

data class UpcomingManeuver(val maneuver: Maneuver, val distanceMeters: Double)

data class GuidanceState(
    val next: UpcomingManeuver?,
    val then: Maneuver?,
    val distanceRemaining: Double,
    val secondsRemaining: Double,
    val offRoute: Boolean,
    val arrived: Boolean,
    val progress: RouteProgress?,
)

data class GuidanceUpdate(val state: GuidanceState, val events: List<GuidanceEvent>, val rerouteNeeded: Boolean)

/**
 * Decides what to announce and when (SPEC.md §7.1). Pure: the clock is injected, so tests replay
 * whole drives in milliseconds.
 */
class GuidanceEngine(
    route: Route,
    private val units: Units,
    private val clock: () -> Long,
    announceDepart: Boolean = true,
) {
    var route: Route = route
        private set

    private var cumulative = DoubleArray(0)
    private var maneuvers: List<Pair<Maneuver, Int>> = emptyList()
    private var legEnds: List<Double> = emptyList()
    private val fired = HashSet<String>()
    private var offSince: Long? = null
    private var offRoute = false
    private var lastReroute = Long.MIN_VALUE / 2
    private var arriveSoonDone = false
    private var arrived = false
    private val stopsReached = HashSet<Int>()
    private val pending = ArrayList<GuidanceEvent>()

    init {
        load(route)
        if (announceDepart) pending += GuidanceEvent(GuidanceEventType.DEPART, maneuvers.firstOrNull()?.first)
    }

    /** Swap in a new route after a reroute; announcements start fresh, no new "depart". */
    fun replaceRoute(newRoute: Route) {
        route = newRoute
        load(newRoute)
        fired.clear()
        offSince = null
        offRoute = false
        arriveSoonDone = false
    }

    private fun load(r: Route) {
        val pts = r.points
        cumulative = DoubleArray(pts.size)
        for (i in 1 until pts.size) cumulative[i] = cumulative[i - 1] + Geo.distance(pts[i - 1], pts[i])
        maneuvers = maneuverIndices(r)
        var offset = 0
        legEnds = r.legs.map { leg ->
            offset += (leg.points.size - 1).coerceAtLeast(0)
            cumulative.getOrElse(offset) { cumulative.lastOrNull() ?: 0.0 }
        }
    }

    fun update(position: GeoPoint, speedMps: Double?, accuracyMeters: Double): GuidanceUpdate {
        val events = ArrayList<GuidanceEvent>(pending).also { pending.clear() }
        val now = clock()
        val pts = route.points
        if (pts.size < 2) return GuidanceUpdate(GuidanceState(null, null, 0.0, 0.0, false, true, null), events, false)
        val p = RouteProgress.compute(pts, position)
        val total = cumulative.last()
        val remaining = (total - p.distanceAlong).coerceAtLeast(0.0)
        val speed = speedMps ?: 0.0

        // Off route and rerouting.
        var reroute = false
        val offLimit = max(OFF_ROUTE_MIN_M, 1.5 * accuracyMeters)
        if (p.offRouteDistance > offLimit) {
            val since = offSince ?: now.also { offSince = it }
            if (now - since >= OFF_ROUTE_AFTER_MS && now - lastReroute >= REROUTE_EVERY_MS) {
                offRoute = true
                lastReroute = now
                reroute = true
                events += GuidanceEvent(GuidanceEventType.REROUTING)
            }
        } else if (p.offRouteDistance <= BACK_ON_ROUTE_M) {
            if (offRoute) events += GuidanceEvent(GuidanceEventType.BACK_ON_ROUTE)
            offSince = null
            offRoute = false
        }

        // Intermediate stops (every leg end except the last).
        legEnds.dropLast(1).forEachIndexed { i, end ->
            if (i !in stopsReached && p.distanceAlong >= end - ARRIVED_M && !offRoute) {
                stopsReached += i
                events += GuidanceEvent(GuidanceEventType.ARRIVED_STOP, stopNumber = i + 1)
            }
        }

        // Next maneuver ahead (skip departure types and stop/destination markers handled above).
        val ahead = maneuvers.filter { (m, idx) -> idx > p.segmentIndex && m.type !in DEPART_TYPES && m.type !in ARRIVE_TYPES }
        val next = ahead.firstOrNull()?.let { (m, idx) -> UpcomingManeuver(m, (cumulative[idx.coerceAtMost(cumulative.lastIndex)] - p.distanceAlong).coerceAtLeast(0.0)) }
        val then = ahead.getOrNull(1)?.first

        if (next != null && !offRoute && !arrived) {
            val key = "${next.maneuver.beginShapeIndex}:${next.maneuver.type}:${next.maneuver.instruction.hashCode()}"
            val points = announcementPoints(speed)
            val nowDistance = max(NOW_MIN_M, speed * NOW_SECONDS)
            if (next.distanceMeters <= nowDistance) {
                if (fired.add("$key:now")) {
                    points.forEach { fired += "$key:$it" }
                    events += GuidanceEvent(GuidanceEventType.MANEUVER, next.maneuver, bucket = null)
                }
            } else {
                // Fire only the closest point we are inside; farther ones are skipped, never replayed late.
                val inside = points.filter { next.distanceMeters <= it }
                val closest = inside.minOrNull()
                if (closest != null && "$key:$closest" !in fired) {
                    inside.forEach { fired += "$key:$it" }
                    events += GuidanceEvent(GuidanceEventType.MANEUVER, next.maneuver, bucket = DistanceBuckets.snap(next.distanceMeters, units))
                }
            }
        }

        if (!arriveSoonDone && remaining in ARRIVED_M..ARRIVE_SOON_M) {
            arriveSoonDone = true
            events += GuidanceEvent(GuidanceEventType.ARRIVE_SOON)
        }
        if (!arrived && remaining < ARRIVED_M && !offRoute) {
            arrived = true
            events += GuidanceEvent(GuidanceEventType.ARRIVED)
        }

        val seconds = if (route.distanceMeters > 0) route.durationSeconds * remaining / route.distanceMeters else 0.0
        return GuidanceUpdate(GuidanceState(next, then, remaining, seconds, offRoute, arrived, p), events, reroute)
    }

    companion object {
        const val OFF_ROUTE_MIN_M = 40.0
        const val OFF_ROUTE_AFTER_MS = 5_000L
        const val REROUTE_EVERY_MS = 10_000L
        const val BACK_ON_ROUTE_M = 25.0
        const val ARRIVED_M = 25.0
        const val ARRIVE_SOON_M = 300.0
        const val NOW_MIN_M = 30.0
        const val NOW_SECONDS = 4.0
        /** Valhalla maneuver types: 1-3 start, 4-6 destination. */
        val DEPART_TYPES = setOf(1, 2, 3)
        val ARRIVE_TYPES = setOf(4, 5, 6)

        fun announcementPoints(speedMps: Double): List<Double> = when {
            speedMps >= 80 / 3.6 -> listOf(2000.0, 500.0)
            speedMps >= 30 / 3.6 -> listOf(500.0, 200.0)
            else -> listOf(200.0, 50.0)
        }

        /** Each maneuver with its index in the joined route geometry. */
        fun maneuverIndices(route: Route): List<Pair<Maneuver, Int>> {
            var offset = 0
            return route.legs.flatMap { leg ->
                val list = leg.maneuvers.map { it to (it.beginShapeIndex + offset) }
                offset += (leg.points.size - 1).coerceAtLeast(0)
                list
            }
        }
    }
}
