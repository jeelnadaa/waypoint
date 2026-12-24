package io.github.jeelnadaa.waypoint.core.location

import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.RoadLine
import io.github.jeelnadaa.waypoint.core.model.RoadSpot
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.abs
import kotlin.math.min

/**
 * Carries a trip on where there is no GPS (SPEC.md §4.1). In a tunnel the route goes on, and so do the distance to the
 * next turn and what the voice says: along the route at the speed last driven, up to the end of the tunnel and no
 * farther, as nobody knows of a queue in there. Outside a tunnel a gap is bridged for some seconds only. Never up to a
 * stop, so that a car park without GPS is not taken for the arrival. Pure logic.
 */
internal class BlindDrive(private val trip: () -> RoadKeeper.Trip?) {
    private var route: List<GeoPoint>? = null
    private var line: RoadLine? = null
    private var last: LocationFix? = null
    private var lastAt = 0L
    private var along: Double? = null
    private var speed = 0.0
    private var driving = false

    /** A position from the GPS; false when it is too vague to be worth more than what is known already. */
    fun seen(fix: LocationFix, now: Long): Boolean {
        val road = follow(trip()) ?: return true
        if (fix.accuracyMeters > VAGUE_M && driving && estimate(now, afterMs = 0) != null) return false
        val course = fix.bearingDeg?.takeIf { (fix.speedMps ?: 0.0) >= DRIVING_MPS }
        val m = road.match(fix.point, course, along)
        val onRoute = when (fix.road?.kind) {
            RoadSpot.Kind.ROUTE -> true
            null -> m.progress.offRouteDistance < ON_ROUTE_M && course != null && abs(Geo.angleDelta(m.roadBearing, course)) < ALIGNED_DEG
            else -> false
        }
        val v = fix.speedMps ?: 0.0
        speed = if (driving) speed + (v - speed) * 0.25 else v
        driving = onRoute && v >= DRIVING_MPS
        along = m.progress.distanceAlong.takeIf { onRoute }
        last = fix
        lastAt = now
        return true
    }

    /** Where the vehicle should be by now, while the GPS says nothing; null when that cannot be told. */
    fun estimate(now: Long, afterMs: Long = SILENT_MS): LocationFix? {
        val road = follow(trip()) ?: return null
        val from = along?.takeIf { driving } ?: return null
        val before = last ?: return null
        val silent = now - lastAt
        if (silent < afterMs) return null
        val end = tunnelEnd(road, from)
        val stop = stops.firstOrNull { it > from } ?: road.length
        val reach = min(end ?: (from + speed * OPEN_S), stop - BEFORE_STOP_M)
        val at = from + speed * silent / 1000.0
        val held = at >= reach
        // Outside a tunnel, or long after its end should have come, saying nothing is more honest.
        if (reach <= from || held && (end == null || (at - reach) / speed > WAIT_S)) return null
        val place = min(at, reach)
        return LocationFix(
            point = road.pointAt(place), accuracyMeters = min(MOST_VAGUE_M, 10 + (place - from) * 0.05).toFloat(), bearingDeg = road.bearingAt(place),
            speedMps = speed.takeIf { !held }, altitude = before.altitude, timeMs = before.timeMs + silent, atMs = now,
            road = RoadSpot(RoadSpot.Kind.ROUTE), estimated = true,
        )
    }

    private var tunnels: List<ClosedFloatingPointRange<Double>> = emptyList()
    private var stops: List<Double> = emptyList()
    private var known: RoadKeeper.Trip? = null

    private fun follow(trip: RoadKeeper.Trip?): RoadLine? {
        if (trip == null || !trip.vehicle || trip.route.size < 2) {
            route = null; line = null; along = null; driving = false; known = null
            return null
        }
        if (trip.route !== route) {
            // New times or speed limits make a new list of the same road.
            if (trip.route != route) {
                line = RoadLine(trip.route)
                // The new route starts where the vehicle is; the next position says where on it.
                along = null
                known = null
            }
            route = trip.route
        }
        val road = line!!
        if (trip.tunnels != known?.tunnels || trip.stops != known?.stops) {
            known = trip
            tunnels = trip.tunnels.map { road.at(it.first)..road.at(it.last) }
            stops = trip.stops.map(road::at)
        }
        return road
    }

    /** The far end of the tunnel [from] is in or right before; one that follows closely belongs to it. */
    private fun tunnelEnd(road: RoadLine, from: Double): Double? {
        var end: Double? = null
        for (t in tunnels) {
            if (t.endInclusive <= from) continue
            if (t.start - (end ?: from) > (if (end == null) PORTAL_M else BETWEEN_M)) break
            end = t.endInclusive
        }
        return end?.let { min(it + AFTER_TUNNEL_M, road.length) }
    }

    companion object {
        /** A fix a second is normal; this long without one is a gap. */
        const val SILENT_MS = 2_500L
        private const val VAGUE_M = 50f
        private const val MOST_VAGUE_M = 40.0
        private const val DRIVING_MPS = 4.0
        private const val ON_ROUTE_M = 25.0
        private const val ALIGNED_DEG = 40.0
        /** Without a tunnel: a bridge above, a street between towers. */
        private const val OPEN_S = 15.0
        /** The GPS is lost some way before the tunnel begins and found some way after its end. */
        private const val PORTAL_M = 250.0
        private const val BETWEEN_M = 200.0
        private const val AFTER_TUNNEL_M = 30.0
        private const val BEFORE_STOP_M = 80.0
        private const val WAIT_S = 120.0
    }
}

/** These positions, and in a gap between them the ones [blind] works out, once a second. */
internal fun Flow<LocationFix>.carriedOn(blind: BlindDrive, now: () -> Long): Flow<LocationFix> = channelFlow {
    val lock = Mutex()
    launch {
        while (true) {
            delay(1_000)
            lock.withLock { blind.estimate(now())?.let { send(it) } }
        }
    }
    collect { fix -> lock.withLock { if (blind.seen(fix, now())) send(fix) } }
}
