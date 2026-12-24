package io.github.jeelnadaa.waypoint.core.nav

import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.LaneDirection
import io.github.jeelnadaa.waypoint.core.model.LaneInfo
import io.github.jeelnadaa.waypoint.core.model.Maneuver
import io.github.jeelnadaa.waypoint.core.model.RoadLine
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteAttributes
import io.github.jeelnadaa.waypoint.core.model.RouteProgress
import io.github.jeelnadaa.waypoint.core.model.RouteTraffic
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.core.model.timeline
import io.github.jeelnadaa.waypoint.core.model.withTraffic
import kotlin.math.max

enum class GuidanceEventType {
    DEPART,
    MANEUVER,
    ARRIVE_SOON,
    ARRIVED,
    ARRIVED_STOP,
    REROUTING,
    BACK_ON_ROUTE,
    SPEEDING,
    CHATTER,
}

data class GuidanceEvent(
    val type: GuidanceEventType,
    val maneuver: Maneuver? = null,
    /** Spoken distance for MANEUVER announcements; null means "now". */
    val bucket: DistanceBuckets.Bucket? = null,
    /** 1-based stop number for ARRIVED_STOP. */
    val stopNumber: Int? = null,
    /** Posted speed limit (km/h) for SPEEDING events. */
    val speedLimitKmh: Double? = null,
) {
    val isNow: Boolean get() = type == GuidanceEventType.MANEUVER && bucket == null
}

data class UpcomingManeuver(val maneuver: Maneuver, val distanceMeters: Double)

/** The next turn, or on the last stretch, where no turn is left, the stop itself. */
fun GuidanceState.upNext(stopName: String): UpcomingManeuver = next ?: UpcomingManeuver(
    Maneuver(type = 4, instruction = "", streetNames = listOf(stopName).filter { it.isNotBlank() }, lengthMeters = 0.0, timeSeconds = 0.0, beginShapeIndex = 0),
    nextStopDistanceRemaining,
)

/** The street being driven now: the one the last turn led onto. */
fun Route.streetNow(g: GuidanceState): String? {
    val turns = legs.getOrNull(g.currentLegIndex)?.maneuvers ?: return null
    val now = g.next?.let { turns.indexOf(it.maneuver) - 1 } ?: turns.indexOfLast { it.type !in 4..6 }
    return turns.getOrNull(now)?.streetNames?.firstOrNull()
}

data class GuidanceState(
    val next: UpcomingManeuver?,
    val then: Maneuver?,
    val distanceRemaining: Double,
    val secondsRemaining: Double,
    val offRoute: Boolean,
    val arrived: Boolean,
    val progress: RouteProgress?,
    val speedLimitKmh: Double? = null,
    val isSpeeding: Boolean = false,
    val overLimitKmh: Double = 0.0,
    val lanes: List<LaneInfo> = emptyList(),
    /** Active leg index (0-based) leading to the next stop or final destination. */
    val currentLegIndex: Int = 0,
    /** Remaining distance along the active leg until the next stop. */
    val nextStopDistanceRemaining: Double = distanceRemaining,
    /** Remaining time along the active leg until the next stop. */
    val nextStopSecondsRemaining: Double = secondsRemaining,
    /** What the route's own times say is left, without the pace of this trip: for comparing with other routes. */
    val plannedSecondsRemaining: Double = secondsRemaining,
)

/** What the downloaded roads say about where the vehicle is. */
enum class RoadSense {
    /** Nothing: guidance goes by the distance to the route alone. */
    UNKNOWN,
    ON_ROUTE,
    /** On another road, also one right beside the route: a new route is needed at once. */
    LEFT,
    /** On the wrong side of a road, and the route from there is known already: asking again would not change it. */
    WAIT,
}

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
    private val own: OwnPace? = null,
) {
    var route: Route = route
        private set

    private var cumulative = DoubleArray(0)
    private var timeline = DoubleArray(0)
    private var maneuvers: List<Pair<Maneuver, Int>> = emptyList()
    private var legEnds: List<Double> = emptyList()
    private val fired = HashSet<String>()
    private var road: RoadLine? = null
    private var lastAlong: Double? = null
    private var offSince: Long? = null
    private var offFrom: GeoPoint? = null
    private var offFixes = 0
    /** How far from the route the trip began (a car park, a courtyard); 0 once the route has been reached. */
    private var startDistance: Double? = null
    private var offRoute = false
    private var lastReroute = Long.MIN_VALUE / 2
    /** The farthest point of the route reached, and how many fixes in a row lie well behind it. */
    private var farthest: Double? = null
    private var backFixes = 0
    private var arriveSoonDone = false
    private var arrived = false
    private val stopsReached = HashSet<Int>()
    private val pending = ArrayList<GuidanceEvent>()
    private var speedingSince: Long? = null
    private var lastSpeedingEvent = Long.MIN_VALUE / 2
    private var lastChatterAt = Long.MIN_VALUE / 2
    private var lastGuidanceAt: Long = clock()
    private var attributes: RouteAttributes = route.attributes
    private val pace = TripPace { actual, planned -> learn(actual, planned) }

    init {
        load(route)
        if (announceDepart) pending += GuidanceEvent(GuidanceEventType.DEPART, maneuvers.firstOrNull()?.first)
    }

    /** Swap in a new route after a reroute or user route switch; announcements start fresh, no new "depart". */
    fun replaceRoute(newRoute: Route) {
        route = newRoute
        attributes = newRoute.attributes
        load(newRoute)
        fired.clear()
        stopsReached.clear()
        offSince = null
        offRoute = false
        arriveSoonDone = false
        speedingSince = null
        lastGuidanceAt = clock()
    }

    /** Forget where on the route the driver was: the next position alone decides. What was announced stays said. */
    fun rematch() {
        lastAlong = null
        startDistance = null
        farthest = null
        backFixes = 0
        offSince = null
    }

    /** Attach road attributes (speed limits, turn lanes) fetched asynchronously without resetting guidance. */
    fun updateAttributes(newAttributes: RouteAttributes) {
        attributes = newAttributes
        route = route.copy(attributes = newAttributes)
    }

    /** New live traffic for the same road: only the times change, announcements carry on. */
    fun updateTraffic(live: RouteTraffic) {
        route = route.withTraffic(live)
        timeline = route.timeline()
    }

    private fun load(r: Route) {
        val pts = r.points
        road = pts.takeIf { it.size >= 2 }?.let(::RoadLine)
        lastAlong = null
        startDistance = null
        farthest = null
        backFixes = 0
        cumulative = DoubleArray(pts.size)
        for (i in 1 until pts.size) cumulative[i] = cumulative[i - 1] + Geo.distance(pts[i - 1], pts[i])
        timeline = r.timeline()
        maneuvers = maneuverIndices(r)
        var offset = 0
        legEnds = r.legs.map { leg ->
            offset += (leg.points.size - 1).coerceAtLeast(0)
            cumulative.getOrElse(offset) { cumulative.lastOrNull() ?: 0.0 }
        }
    }

    /** [courseDeg] is the direction of travel, when moving. */
    fun update(position: GeoPoint, speedMps: Double?, accuracyMeters: Double, courseDeg: Double? = null, sense: RoadSense = RoadSense.UNKNOWN): GuidanceUpdate {
        val events = ArrayList<GuidanceEvent>(pending).also { pending.clear() }
        val now = clock()
        val road = road ?: return GuidanceUpdate(GuidanceState(null, null, 0.0, 0.0, false, true, null), events, false)
        val speed = speedMps ?: 0.0
        val course = courseDeg?.takeIf { speed >= COURSE_MIN_MPS }
        val match = road.match(position, course, lastAlong)
        val p = match.progress
        // A GPS jump far from the road also has a nearest point on it, often its very end. That is no arrival.
        val near = match.nearestDistance <= max(NEAR_M, 1.5 * accuracyMeters).coerceAtMost(NEAR_MAX_M)
        val previousAlong = lastAlong
        if (near || lastAlong == null) lastAlong = p.distanceAlong
        val total = cumulative.last()
        val remaining = (total - p.distanceAlong).coerceAtLeast(0.0)

        // Off route and rerouting.
        val back = !arrived && turnedBack(p.distanceAlong, previousAlong, near, course, accuracyMeters, now)
        val reroute = !arrived && when (sense) {
            RoadSense.WAIT -> false
            RoadSense.LEFT -> now - lastReroute >= REROUTE_EVERY_MS
            RoadSense.ON_ROUTE -> { offSince = null; startDistance = 0.0; back }
            RoadSense.UNKNOWN -> leftTheRoute(position, match, course, accuracyMeters, now) || back
        }
        if (reroute) {
            if (!offRoute) events += GuidanceEvent(GuidanceEventType.REROUTING)
            offRoute = true
            lastReroute = now
        } else if (offRoute && match.nearestDistance <= BACK_ON_ROUTE_M && offSince == null) {
            events += GuidanceEvent(GuidanceEventType.BACK_ON_ROUTE)
            offRoute = false
        }

        // Intermediate stops (every leg end except the last).
        legEnds.dropLast(1).forEachIndexed { i, end ->
            if (i !in stopsReached && p.distanceAlong >= end - ARRIVED_M && near && !offRoute) {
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

        if (!arriveSoonDone && near && remaining in ARRIVED_M..ARRIVE_SOON_M) {
            arriveSoonDone = true
            events += GuidanceEvent(GuidanceEventType.ARRIVE_SOON)
        }
        if (!arrived && remaining < ARRIVED_M && near && !offRoute) {
            arrived = true
            events += GuidanceEvent(GuidanceEventType.ARRIVED)
        }

        // Speed limit and lane guidance from attached trace_attributes (absent when unavailable).
        val currentEdge = if (!attributes.isEmpty) attributes.edgeAt(p.segmentIndex) else null
        val limitKmh = currentEdge?.speedLimitKmh
        val overKmh = if (limitKmh != null && speedMps != null) (speedMps * 3.6 - limitKmh).coerceAtLeast(0.0) else 0.0
        var isSpeeding = false
        if (limitKmh != null && overKmh > SPEEDING_TOLERANCE_KMH && !arrived) {
            val since = speedingSince ?: now.also { speedingSince = it }
            if (now - since >= SPEEDING_AFTER_MS) {
                isSpeeding = true
                if (now - lastSpeedingEvent >= SPEEDING_COOLDOWN_MS) {
                    lastSpeedingEvent = now
                    events += GuidanceEvent(GuidanceEventType.SPEEDING, speedLimitKmh = limitKmh)
                }
            }
        } else {
            speedingSince = null
        }

        val lanes = if (!attributes.isEmpty && !offRoute && !arrived) {
            resolveLanes(p.segmentIndex, next)
        } else emptyList()

        // Track last non-chatter event so chatter only plays on quiet long straights.
        if (events.isNotEmpty()) {
            lastGuidanceAt = now
        } else if (!offRoute && !arrived && speed >= CHATTER_MIN_SPEED_MPS &&
            next != null && next.distanceMeters >= CHATTER_MIN_AHEAD_M &&
            now - lastGuidanceAt >= CHATTER_AFTER_MS &&
            now - lastChatterAt >= CHATTER_COOLDOWN_MS
        ) {
            lastChatterAt = now
            events += GuidanceEvent(GuidanceEventType.CHATTER)
        }

        // Active leg & remaining time/distance both to the next stop and overall destination.
        val legIdx = if (legEnds.isEmpty()) 0 else {
            val firstAhead = legEnds.indices.firstOrNull { i -> i !in stopsReached && (i == legEnds.lastIndex || p.distanceAlong < legEnds[i] - ARRIVED_M) }
            (firstAhead ?: legEnds.lastIndex).coerceIn(0, (route.legs.size - 1).coerceAtLeast(0))
        }
        val nextStopEnd = legEnds.getOrElse(legIdx) { total }
        val nextStopDist = (nextStopEnd - p.distanceAlong).coerceAtLeast(0.0)
        val nowAt = timeAt(p.distanceAlong)
        pace.moved(now, nowAt.takeIf { near && !offRoute && !arrived }, speed)
        segment = p.segmentIndex
        val planned = ((timeline.lastOrNull() ?: 0.0) - nowAt).coerceAtLeast(0.0)
        val seconds = pace.adjust(planned)
        val nextStopSeconds = pace.adjust((timeAt(nextStopEnd) - nowAt).coerceAtLeast(0.0))
        return GuidanceUpdate(
            GuidanceState(
                next = next,
                then = then,
                distanceRemaining = remaining,
                secondsRemaining = seconds,
                offRoute = offRoute,
                arrived = arrived,
                progress = p,
                speedLimitKmh = limitKmh,
                isSpeeding = isSpeeding,
                overLimitKmh = overKmh,
                lanes = lanes,
                currentLegIndex = legIdx,
                nextStopDistanceRemaining = nextStopDist,
                nextStopSecondsRemaining = nextStopSeconds,
                plannedSecondsRemaining = planned,
            ),
            events,
            reroute,
        )
    }

    /**
     * True when the driver has really taken another way. One bad fix, standing still, a car park beside the route or a
     * service lane next to it is not that; a clear turn away is noticed within two seconds.
     */
    private fun leftTheRoute(position: GeoPoint, match: RoadLine.Match, course: Double?, accuracyMeters: Double, now: Long): Boolean {
        val distance = match.nearestDistance
        val turned = course?.let { kotlin.math.abs(Geo.angleDelta(match.roadBearing, it)) }
        val base = max(OFF_ROUTE_MIN_M, 1.5 * accuracyMeters)
        val limit = when {
            turned == null -> base
            turned >= TURNED_AWAY_DEG -> max(TURNED_AWAY_M, 1.5 * accuracyMeters)
            turned <= ALONGSIDE_DEG -> max(ALONGSIDE_M, base)
            else -> base
        }
        // Until the route is reached, only getting farther from it counts.
        if (distance <= base) startDistance = 0.0 else if (startDistance == null) startDistance = distance
        val backwards = turned != null && turned >= BACKWARDS_DEG && distance <= limit
        if (!backwards && distance <= limit + (startDistance ?: 0.0)) {
            offSince = null
            return false
        }
        val since = offSince
        if (since == null) {
            offSince = now
            offFrom = position
            offFixes = 1
            return false
        }
        offFixes++
        val patience = when {
            backwards -> BACKWARDS_AFTER_MS
            turned != null && turned >= TURNED_AWAY_DEG -> TURNED_AWAY_AFTER_MS
            else -> OFF_ROUTE_AFTER_MS
        }
        return offFixes >= 3 && now - since >= patience && now - lastReroute >= REROUTE_EVERY_MS &&
            Geo.distance(offFrom ?: position, position) >= MOVED_AWAY_M
    }

    /**
     * True when the way just travelled is being travelled back slowly, on foot or in a queue: too slow for a GPS
     * direction, which [leftTheRoute] goes by.
     */
    private fun turnedBack(along: Double, previous: Double?, near: Boolean, course: Double?, accuracyMeters: Double, now: Long): Boolean {
        if (!near) return false
        val top = farthest
        // A leap back is the other lane of the same street being matched, not a way walked.
        val leap = previous != null && previous - along > max(TURNED_BACK_M, 1.5 * accuracyMeters) * 0.8
        if (top == null || along >= top || course != null || leap) {
            farthest = along
            backFixes = 0
            return false
        }
        backFixes = if (top - along >= max(TURNED_BACK_M, 1.5 * accuracyMeters)) backFixes + 1 else 0
        return backFixes >= 3 && now - lastReroute >= REROUTE_EVERY_MS
    }

    private var segment = 0

    /** How long this driver takes; not with live traffic, whose times are not the usual ones. */
    private fun learn(actual: Double, planned: Double) {
        if (own == null || route.traffic != null || !RoadTimes.applies(route)) return
        val road = attributes.edgeAt(segment) ?: return
        own.drove(route.points[segment], road.urban, route.mode, actual, planned)
    }

    /** Seconds from the start of the route to [meters] along it. */
    private fun timeAt(meters: Double): Double {
        if (timeline.size < 2) return 0.0
        val i = cumulative.binarySearch(meters).let { if (it >= 0) it else -it - 1 }.coerceIn(1, cumulative.lastIndex)
        val span = cumulative[i] - cumulative[i - 1]
        val f = if (span > 0) ((meters - cumulative[i - 1]) / span).coerceIn(0.0, 1.0) else 1.0
        return timeline[i - 1] + (timeline[i] - timeline[i - 1]) * f
    }

    private fun resolveLanes(segmentIndex: Int, next: UpcomingManeuver?): List<LaneInfo> {
        val current = attributes.edgeAt(segmentIndex)?.lanes.orEmpty()
        val raw = when {
            next != null && next.distanceMeters <= LANE_LOOKAHEAD_M -> {
                val targetIdx = maneuvers.firstOrNull { it.first === next.maneuver }?.second ?: segmentIndex
                val nearTurn = attributes.edges
                    .filter { it.beginShapeIndex in segmentIndex..targetIdx && it.lanes.isNotEmpty() }
                    .lastOrNull()?.lanes
                nearTurn ?: current
            }
            else -> current
        }
        if (raw.isEmpty() || raw.any { it.active } || next == null) return raw
        val wanted = desiredLaneDirections(next.maneuver.type)
        return raw.map { lane -> lane.copy(active = lane.directions.any { it in wanted }) }
    }

    private fun desiredLaneDirections(maneuverType: Int): Set<LaneDirection> = when (maneuverType) {
        11 -> setOf(LaneDirection.SHARP_RIGHT, LaneDirection.RIGHT)
        10, 18, 20 -> setOf(LaneDirection.RIGHT, LaneDirection.SLIGHT_RIGHT)
        9, 23 -> setOf(LaneDirection.SLIGHT_RIGHT, LaneDirection.RIGHT, LaneDirection.THROUGH)
        14 -> setOf(LaneDirection.SHARP_LEFT, LaneDirection.LEFT)
        15, 19, 21 -> setOf(LaneDirection.LEFT, LaneDirection.SLIGHT_LEFT)
        16, 24 -> setOf(LaneDirection.SLIGHT_LEFT, LaneDirection.LEFT, LaneDirection.THROUGH)
        12, 13 -> setOf(LaneDirection.UTURN)
        else -> setOf(LaneDirection.THROUGH)
    }

    companion object {
        const val OFF_ROUTE_MIN_M = 40.0
        const val OFF_ROUTE_AFTER_MS = 4_000L
        /** Below this a GPS direction is noise. */
        const val COURSE_MIN_MPS = 3.0
        const val TURNED_AWAY_DEG = 50.0
        const val TURNED_AWAY_M = 25.0
        const val TURNED_AWAY_AFTER_MS = 2_000L
        /** Driving the same way next to the route: a service lane, or a flyover above it. */
        const val ALONGSIDE_DEG = 30.0
        const val ALONGSIDE_M = 65.0
        const val BACKWARDS_DEG = 140.0
        const val BACKWARDS_AFTER_MS = 5_000L
        const val MOVED_AWAY_M = 20.0
        const val TURNED_BACK_M = 30.0
        const val REROUTE_EVERY_MS = 6_000L
        const val BACK_ON_ROUTE_M = 25.0
        const val ARRIVED_M = 25.0
        /** Farther from the road than this, a place along it cannot be reached (more when the GPS is vague, up to the maximum). */
        const val NEAR_M = 65.0
        const val NEAR_MAX_M = 150.0
        const val ARRIVE_SOON_M = 300.0
        const val NOW_MIN_M = 30.0
        const val NOW_SECONDS = 4.0
        const val SPEEDING_TOLERANCE_KMH = 5.0
        const val SPEEDING_AFTER_MS = 4_000L
        const val SPEEDING_COOLDOWN_MS = 60_000L
        const val LANE_LOOKAHEAD_M = 400.0
        const val CHATTER_MIN_AHEAD_M = 3_000.0
        const val CHATTER_MIN_SPEED_MPS = 20.0 / 3.6
        const val CHATTER_AFTER_MS = 90_000L
        const val CHATTER_COOLDOWN_MS = 300_000L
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
