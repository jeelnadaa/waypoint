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
    /** Fixes in a row that lie behind the arrow, and that say it moves against the road. */
    private var behind = 0
    private var against = 0
    /** Turned around: the arrow moves and points the other way along the road. */
    private val goingBack get() = against >= 2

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

    /** [lateS]: a position is already some tenths of a second old when it arrives, at 100 km/h worth ten metres. */
    fun retarget(marker: PlayerMarker, roadPoints: List<GeoPoint>?, lateS: Double = 0.0) {
        val before = fix
        val moved = before == null || before.timeMs != marker.timeMs || before.point != marker.point
        val roadChanged = roadPoints !== road?.points
        fix = marker
        if (!moved && !roadChanged) return // only the compass turned

        if (moved) {
            speed = marker.speedMps ?: if (before != null && marker.timeMs > before.timeMs) {
                (Geo.distance(before.point, marker.point) / ((marker.timeMs - before.timeMs) / 1000.0)).coerceAtMost(60.0)
            } else 0.0
            age = lateS.coerceIn(0.0, MOST_LATE_S)
        }
        if (roadChanged) road = roadPoints?.takeIf { it.size >= 2 }?.let(::RoadLine)
        // The same road, known a little further with every fix: the arrow goes on from where it is.
        val carriedOn = shown?.takeIf { onRoad && roadChanged }?.let { at -> road?.match(at)?.takeIf { it.nearestDistance < SAME_ROAD_M }?.progress?.distanceAlong }
        if (carriedOn != null) {
            along = carriedOn
            against = 0
        }
        val wasOnRoad = onRoad && (!roadChanged || carriedOn != null)
        onRoad = matchRoad(marker, wasOnRoad, near = if (roadChanged) carriedOn else fixAlong)

        val from = shown
        if (from == null || Geo.distance(from, marker.point) > JUMP_M) {
            along = fixAlong
            alongError = 0.0
            east = 0.0
            north = 0.0
            behind = 0
        } else if (onRoad && wasOnRoad) {
            if (moved) behind = if (along - fixAlong - pace() * age > (marker.accuracyMeters * 0.5).coerceIn(4.0, 10.0)) behind + 1 else 0
            alongError = along - fixAlong - pace() * age
        } else {
            behind = 0
            along = if (onRoad) (fixAlong + pace() * min(age, coastLimit())).coerceIn(0.0, road!!.length) else 0.0
            alongError = 0.0
            offsetFrom(from, target(marker))
        }
        // Once the place on the road is known: the road there points another way than where the trip began.
        if (from == null) heading = wantedHeading(marker)
    }

    private fun matchRoad(m: PlayerMarker, wasOnRoad: Boolean, near: Double?): Boolean {
        val r = road ?: return false
        if (!wasOnRoad) against = 0
        val course = m.courseDeg?.takeIf { speed > 3 }
        val match = r.match(m.point, course, near.takeIf { wasOnRoad })
        val far = match.progress.offRouteDistance > (if (wasOnRoad) 35.0 else 25.0) + min(m.accuracyMeters, 20f)
        // One fix that points elsewhere is a bend; two are another road.
        strayed = if (course != null && abs(Geo.angleDelta(match.roadBearing, course)) > 55) strayed + 1 else 0
        if (far || strayed >= 2) return false
        fixAlong = match.progress.distanceAlong
        // On foot the direction of travel says little about the road, but much about which way along it.
        val turned = m.courseDeg?.takeIf { speed > WALKING_MPS }?.let { abs(Geo.angleDelta(match.roadBearing, it)) }
        if (turned != null) against = if (turned > AGAINST_DEG) against + 1 else 0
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
            val next = fixAlong + pace() * min(age, coastLimit()) + alongError
            // Cars do not roll backwards when a fix says the arrow was a little early. Several that say so mean it.
            held = next < along && along - next <= MAX_HOLD_M && behind < MAX_BEHIND && !goingBack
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

    private fun wantedHeading(f: PlayerMarker): Double = when {
        !onRoad || (speed <= 1.5 && !f.locked) -> f.headingDeg
        goingBack -> Geo.normalizeDegrees(road!!.bearingAt(along) + 180)
        else -> road!!.bearingAt(along)
    }

    /** Metres a second along the road; negative against it. */
    private fun pace() = if (goingBack) -speed else speed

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
        const val MOST_LATE_S = 1.5
        const val MAX_HOLD_M = 25.0
        const val SAME_ROAD_M = 5.0
        const val MAX_BEHIND = 3
        const val WALKING_MPS = 0.6
        const val AGAINST_DEG = 120.0
        const val CORRECTION_S = 0.8
        const val TO_ROAD_S = 0.35
        const val TURN_DRIVING_S = 0.28
        const val TURN_STILL_S = 0.12
    }
}
