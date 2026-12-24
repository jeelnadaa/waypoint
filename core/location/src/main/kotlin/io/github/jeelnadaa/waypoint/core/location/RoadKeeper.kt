package io.github.jeelnadaa.waypoint.core.location

import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.RoadLine
import io.github.jeelnadaa.waypoint.core.model.RoadMatch
import io.github.jeelnadaa.waypoint.core.model.RoadSpot
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Finds out which road a vehicle is really on (SPEC.md §4.1). GPS is off by some metres, about as much as the two sides
 * of a divided road or a service lane are apart. So one position decides nothing: the last ones together are laid onto
 * the downloaded roads, the slow drift of the GPS is learned and taken out, and only when another road has fitted
 * clearly better several times in a row is it believed. Measured on 30 simulated drives in Delhi: the other side of the
 * road is noticed in about 5 seconds, with fewer than one false alarm in two hours at a GPS error of 5 m.
 *
 * One for the whole app: phone, car and guidance see the same position.
 */
class RoadKeeper(
    /** Lays positions onto the roads; [free] also against one-way roads. Null without downloaded roads. */
    private val match: suspend (trace: List<GeoPoint>, free: Boolean) -> RoadMatch?,
    internal val trip: () -> Trip? = { null },
) {
    /** The running trip; on foot nobody keeps to roads. */
    data class Trip(
        val route: List<GeoPoint>,
        val vehicle: Boolean,
        /** Points of [route] (first and last) between which it runs through a tunnel. */
        val tunnels: List<IntRange> = emptyList(),
        /** Points of [route] that are stops or the destination. */
        val stops: List<Int> = emptyList(),
    )

    private val lock = Mutex()
    private var drift = GpsDrift()
    private var given: Pair<LocationFix, LocationFix>? = null
    /** Positions as the GPS gave them, some metres apart. */
    private val trace = ArrayDeque<GeoPoint>()
    private var evidence = 0.0
    private var hits = 0
    private var decided = false
    private var route: List<GeoPoint>? = null
    private var road: RoadLine? = null
    private var along: Double? = null
    private var driving = false
    private var fast = 0
    private var slowSince: Long? = null

    @Volatile private var over = false

    /** Forget the drift and the road: the next position is the first. */
    fun startOver() { over = true }

    private fun clear() {
        drift = GpsDrift()
        given = null
        driving = false
        fast = 0
        slowSince = null
        forgetRoad()
    }

    private fun forgetRoad() {
        trace.clear()
        evidence = 0.0
        hits = 0
        decided = false
        along = null
    }

    /** [fix] with the drift taken out and the road it is on, where that is known. */
    suspend fun place(fix: LocationFix): LocationFix = lock.withLock {
        if (over) { over = false; clear() }
        val before = given
        if (before != null && before.first.timeMs == fix.timeMs) return before.second
        val seconds = if (before == null) 0.0 else (fix.timeMs - before.first.timeMs) / 1000.0
        if (seconds < 0 || seconds > LOST_S) clear()
        locate(fix, before?.second, seconds.coerceAtLeast(0.0)).also { given = fix to it }
    }

    private suspend fun locate(fix: LocationFix, before: LocationFix?, seconds: Double): LocationFix {
        drift.pass(seconds)
        val trip = trip()
        updateDriving(fix, trip)
        if (!driving || trip?.vehicle == false) {
            forgetRoad()
            return fix
        }
        val planned = trip?.route
        // New times or speed limits make a new list of the same road.
        var known = before?.road
        if (planned !== route && planned != route) {
            // On the wrong side still, whatever the new route is.
            val wrong = decided && known?.against == true
            if (!wrong) known = null
            route = planned
            road = route?.takeIf { it.size >= 2 }?.let(::RoadLine)
            along = null
            evidence = 0.0
            hits = 0
            decided = wrong
        }
        val last = trace.lastOrNull()
        if (last != null && (Geo.distance(last, fix.point) < STEP_M || (fix.speedMps ?: STEP_M) < CREEPING_MPS)) {
            // Standing at a light: nothing new to learn, and nothing that should move.
            return if (before != null && known != null) fix.copy(point = before.point, road = known) else fix.copy(point = corrected(fix.point))
        }
        trace.addLast(fix.point)
        while (trace.size > TRACE) trace.removeFirst()
        val course = fix.bearingDeg?.takeIf { (fix.speedMps ?: 0.0) >= COURSE_MPS }
        val here = corrected(fix.point)
        return road?.let { onTrip(it, fix, here, course) } ?: onAnyRoad(fix, here, course)
    }

    private fun updateDriving(fix: LocationFix, trip: Trip?) {
        val speed = fix.speedMps ?: return
        when {
            speed >= DRIVING_MPS -> { fast++; slowSince = null }
            speed >= WALKING_MPS -> { fast = 0; if (slowSince == null) slowSince = fix.timeMs }
            else -> fast = 0
        }
        if (fast >= 3 || (trip?.vehicle == true && speed >= COURSE_MPS)) driving = true
        // Walking pace for a while: got out, unless it is a queue on a trip.
        if (trip?.vehicle != true && slowSince?.let { fix.timeMs - it > ON_FOOT_AFTER_MS } == true) driving = false
    }

    private suspend fun onTrip(road: RoadLine, fix: LocationFix, here: GeoPoint, course: Double?): LocationFix {
        val onRoute = road.match(here, course, along)
        val aligned = course == null || abs(Geo.angleDelta(onRoute.roadBearing, course)) < ALIGNED_DEG
        val away = onRoute.progress.offRouteDistance
        if (away < SAME_ROAD_M && aligned) {
            along = onRoute.progress.distanceAlong
            settle()
            learn(fix.point, onRoute.progress.snapped, onRoute.roadBearing)
            return fix.copy(point = here, road = RoadSpot(RoadSpot.Kind.ROUTE))
        }
        val found = if (trace.size >= 3) match(trace.map(::corrected), true) else null
        val spot = found?.spots?.lastOrNull() ?: return fix.copy(point = here)
        val beside = road.match(spot.point, course, along).progress.offRouteDistance
        val gain = away - spot.distance
        when {
            beside > SAME_ROAD_M && gain > CLEARLY_M -> suspect(min(gain, MOST_M))
            // The same road, but the other way along it.
            beside <= SAME_ROAD_M && abs(Geo.angleDelta(onRoute.roadBearing, spot.headingDeg)) > TURNED_DEG -> suspect(MOST_M * 0.7)
            beside <= SAME_ROAD_M && !spot.against -> {
                settle()
                learn(fix.point, spot.point, spot.headingDeg)
                return fix.copy(point = here, road = RoadSpot(RoadSpot.Kind.ROUTE))
            }
            !decided -> { evidence = 0.0; hits = 0 }
        }
        if (!decided) return fix.copy(point = here)
        if (spot.distance < SAME_ROAD_M) learn(fix.point, spot.point, spot.headingDeg)
        return fix.copy(point = here, road = RoadSpot(RoadSpot.Kind.OTHER, spot.point, ahead(found.line, spot), spot.against))
    }

    private suspend fun onAnyRoad(fix: LocationFix, here: GeoPoint, course: Double?): LocationFix {
        if (trace.size < 3) return fix.copy(point = here)
        val positions = trace.map(::corrected)
        val legal = match(positions, false)
        var found = legal
        var spot = legal?.spots?.lastOrNull()
        val away = spot?.distance ?: FAR_M
        if (away >= SAME_ROAD_M) {
            val free = match(positions, true)
            val other = free?.spots?.lastOrNull()
            if (other != null && away - other.distance > CLEARLY_M) suspect(min(away - other.distance, MOST_M)) else settle()
            if (decided && other != null) { found = free; spot = other }
        } else settle()
        if (found == null || spot == null || spot.distance > FAR_M) return fix.copy(point = here)
        // In the middle of a turn the road left behind can still be the nearest.
        if (course != null && abs(Geo.angleDelta(spot.headingDeg, course)) > ALIGNED_DEG) return fix.copy(point = here)
        if (spot.distance < SAME_ROAD_M) learn(fix.point, spot.point, spot.headingDeg)
        return fix.copy(point = here, road = RoadSpot(RoadSpot.Kind.ROAD, spot.point, ahead(found.line, spot), spot.against))
    }

    private fun suspect(meters: Double) {
        evidence += meters
        hits++
        if (hits >= 2 && evidence >= ENOUGH_M) decided = true
    }

    private fun settle() {
        evidence = 0.0
        hits = 0
        decided = false
    }

    /** Only the error across the road shows; along it one place is as good as another. */
    private fun learn(gps: GeoPoint, onRoad: GeoPoint, headingDeg: Double) {
        val h = Geo.toRad(headingDeg)
        val e = cos(h)
        val n = -sin(h)
        val north = (gps.lat - onRoad.lat) * METERS_PER_DEGREE
        val east = (gps.lon - onRoad.lon) * METERS_PER_DEGREE * cos(Geo.toRad(onRoad.lat))
        drift.seen(east * e + north * n, e, n)
    }

    private fun corrected(p: GeoPoint) = moved(p, -drift.east, -drift.north)

    /** The road goes on after the last position: the arrow needs somewhere to glide until the next one. */
    private fun ahead(line: List<GeoPoint>, spot: RoadMatch.Spot): List<GeoPoint> {
        val h = Geo.toRad(spot.headingDeg)
        return line + moved(line.last(), AHEAD_M * sin(h), AHEAD_M * cos(h))
    }

    private fun moved(p: GeoPoint, east: Double, north: Double) =
        if (east == 0.0 && north == 0.0) p else GeoPoint(p.lat + north / METERS_PER_DEGREE, p.lon + east / (METERS_PER_DEGREE * cos(Geo.toRad(p.lat))))

    private companion object {
        const val METERS_PER_DEGREE = 111_195.08
        const val TRACE = 8
        const val STEP_M = 4.0
        /** Closer than this to a road's line is on that road. */
        const val SAME_ROAD_M = 5.0
        /** Another road has to fit this much better to count, and this much better in all to be believed. */
        const val CLEARLY_M = 4.0
        const val MOST_M = 12.0
        const val ENOUGH_M = 24.0
        /** No road this near: a car park, a yard, a road nobody mapped. */
        const val FAR_M = 15.0
        const val ALIGNED_DEG = 50.0
        const val TURNED_DEG = 130.0
        const val AHEAD_M = 60.0
        const val DRIVING_MPS = 4.0
        const val COURSE_MPS = 2.5
        const val WALKING_MPS = 0.7
        const val CREEPING_MPS = 1.0
        const val ON_FOOT_AFTER_MS = 25_000L
        const val LOST_S = 30.0
    }
}
