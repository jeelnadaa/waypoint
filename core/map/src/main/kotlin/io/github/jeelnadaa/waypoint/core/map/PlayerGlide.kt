package io.github.jeelnadaa.waypoint.core.map

import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.RoadLine
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Moves the arrow between GPS fixes. A fix comes once a second; in between, the arrow carries on at the speed driven, so
 * it never stops and starts. During a trip it follows the road itself, round every bend, and small GPS errors to the
 * side disappear. What a new fix corrects is blended in, never jumped to. Pure logic: one call per screen frame.
 */
class PlayerGlide {
    private var fix: PlayerMarker? = null
    private var age = 0.0
    private var speed = 0.0
    private var shown: GeoPoint? = null
    private var heading = 0.0

    private var road: RoadLine? = null
    private var onRoad = false
    private var strayed = 0
    private var fixAlong = 0.0
    private var along = 0.0
    private var alongError = 0.0
    private var held = false

    /** Metres between what is shown and where the arrow belongs; melts away. */
    private var east = 0.0
    private var north = 0.0

    /** Nothing moves any more, so no frames are needed until the next fix. */
    val settled: Boolean
        get() {
            val f = fix ?: return true
            val coasting = speed > 0.3 && age < coastLimit()
            return !coasting && hypot(east, north) < 0.15 && (held || abs(alongError) < 0.15) && abs(Geo.angleDelta(heading, wantedHeading(f))) < 0.4
        }

    /** The road under the arrow and how far along it is; null when it is not on one. */
    val onLine: Pair<RoadLine, Double>? get() = road?.takeIf { onRoad }?.let { it to along }

    fun retarget(marker: PlayerMarker, roadPoints: List<GeoPoint>?) {
        val before = fix
        val moved = before == null || before.timeMs != marker.timeMs || before.point != marker.point
        val roadChanged = roadPoints !== road?.points
        fix = marker
        if (!moved && !roadChanged) return // only the compass turned

        if (moved) {
            speed = marker.speedMps ?: if (before != null && marker.timeMs > before.timeMs) {
                (Geo.distance(before.point, marker.point) / ((marker.timeMs - before.timeMs) / 1000.0)).coerceAtMost(60.0)
            } else 0.0
            age = 0.0
        }
        if (roadChanged) road = roadPoints?.takeIf { it.size >= 2 }?.let(::RoadLine)
        val wasOnRoad = onRoad && !roadChanged
        onRoad = matchRoad(marker, wasOnRoad)

        val from = shown
        if (from == null) heading = wantedHeading(marker)
        if (from == null || Geo.distance(from, marker.point) > JUMP_M) {
            along = fixAlong
            alongError = 0.0
            east = 0.0
            north = 0.0
        } else if (onRoad && wasOnRoad) {
            alongError = along - fixAlong - speed * age
        } else {
            along = if (onRoad) (fixAlong + speed * min(age, coastLimit())).coerceAtMost(road!!.length) else 0.0
            alongError = 0.0
            offsetFrom(from, target(marker))
        }
    }

    private fun matchRoad(m: PlayerMarker, wasOnRoad: Boolean): Boolean {
        val r = road ?: return false
        val course = m.courseDeg?.takeIf { speed > 3 }
        val match = r.match(m.point, course, fixAlong.takeIf { wasOnRoad })
        val far = match.progress.offRouteDistance > (if (wasOnRoad) 35.0 else 25.0) + min(m.accuracyMeters, 20f)
        // One fix that points elsewhere is a bend; two are another road.
        strayed = if (course != null && abs(Geo.angleDelta(match.roadBearing, course)) > 55) strayed + 1 else 0
        if (far || strayed >= 2) return false
        fixAlong = match.progress.distanceAlong
        return true
    }

    /** Advances by [dt] seconds and returns what to draw. */
    fun frame(dt: Double): PlayerMarker? {
        val f = fix ?: return null
        age += dt
        held = false
        alongError *= exp(-dt / CORRECTION_S)
        val melt = exp(-dt / (if (onRoad) TO_ROAD_S else CORRECTION_S))
        east *= melt
        north *= melt
        if (onRoad) {
            val next = fixAlong + speed * min(age, coastLimit()) + alongError
            // Cars do not roll backwards when a fix says the arrow was a little early.
            held = next < along && along - next <= MAX_HOLD_M
            if (held) alongError += along - next else along = next
            along = along.coerceIn(0.0, road!!.length)
        }
        val p = offset(target(f), east, north)
        shown = p
        heading = Geo.normalizeDegrees(heading + (1 - exp(-dt / (if (speed > 2) TURN_DRIVING_S else TURN_STILL_S))) * Geo.angleDelta(heading, wantedHeading(f)))
        return f.copy(point = p, headingDeg = heading, accuracyMeters = if (onRoad) 0f else f.accuracyMeters)
    }

    /** Where the arrow belongs now, before corrections. */
    private fun target(f: PlayerMarker): GeoPoint {
        if (onRoad) return road!!.pointAt(along)
        val course = f.courseDeg ?: return f.point
        val d = speed * min(age, coastLimit())
        return offset(f.point, d * kotlin.math.sin(Geo.toRad(course)), d * cos(Geo.toRad(course)))
    }

    private fun wantedHeading(f: PlayerMarker): Double = if (onRoad && speed > 1.5) road!!.bearingAt(along) else f.headingDeg

    /** On a known road the arrow can carry on through a tunnel; without one, a guess is good for a moment only. */
    private fun coastLimit() = if (onRoad) 10.0 else 1.5

    private fun offsetFrom(shown: GeoPoint, target: GeoPoint) {
        north = (shown.lat - target.lat) * METERS_PER_DEGREE
        east = (shown.lon - target.lon) * METERS_PER_DEGREE * cos(Geo.toRad(target.lat))
    }

    private fun offset(p: GeoPoint, east: Double, north: Double): GeoPoint = if (east == 0.0 && north == 0.0) p else GeoPoint(
        (p.lat + north / METERS_PER_DEGREE).coerceIn(-90.0, 90.0),
        (p.lon + east / (METERS_PER_DEGREE * max(0.01, cos(Geo.toRad(p.lat))))).coerceIn(-180.0, 180.0),
    )

    private companion object {
        const val METERS_PER_DEGREE = 111_195.08
        const val JUMP_M = 250.0
        const val MAX_HOLD_M = 25.0
        const val CORRECTION_S = 0.8
        const val TO_ROAD_S = 0.35
        const val TURN_DRIVING_S = 0.28
        const val TURN_STILL_S = 0.12
    }
}
