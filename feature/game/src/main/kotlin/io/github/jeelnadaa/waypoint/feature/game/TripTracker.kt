package io.github.jeelnadaa.waypoint.feature.game

import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.GeoPoint

/** Accumulates one trip: distance travelled and how much of it was new ground. */
class TripTracker(private val cells: ExploredCells, private val startMs: Long) {
    private var last: GeoPoint? = null
    /** Cells first explored during this trip: steps inside them all count as new ground. */
    private val newThisTrip = HashSet<Long>()
    var meters = 0.0
        private set
    var newGroundMeters = 0.0
        private set
    var stopsReached = 0
    var speedLimitSeen = false
        private set
    var speedingViolations = 0
    val heat = HeatMeter()

    /** Updates heat meter and Clean record eligibility from a live speed-limit comparison. */
    fun onSpeedSample(speedMps: Double?, limitKmh: Double?, nowMs: Long): Int {
        if (limitKmh != null) speedLimitSeen = true
        val speedKmh = speedMps?.let { it * 3.6 }
        return heat.update(speedKmh, limitKmh, nowMs)
    }

    /** Ignores poor fixes and GPS jumps so standing still does not earn distance. */
    fun onFix(p: GeoPoint, accuracyMeters: Double, speedMps: Double?) {
        if (accuracyMeters > MAX_ACCURACY_M) return
        val prev = last
        if (prev == null) {
            last = p
            if (cells.visit(p)) newThisTrip += Cells.id(p)
            return
        }
        val d = Geo.distance(prev, p)
        if (d < MIN_STEP_M && (speedMps ?: 0.0) < 1.0) return
        if (d > MAX_STEP_M) {
            last = p
            return
        }
        meters += d
        val id = Cells.id(p)
        if (cells.visit(p)) newThisTrip += id
        if (id in newThisTrip) newGroundMeters += d
        last = p
    }

    fun summary(arrived: Boolean, nowMs: Long) = TripSummary(
        meters, newGroundMeters, (nowMs - startMs) / 1000, stopsReached, arrived, nowMs,
        speedLimitSeen = speedLimitSeen, speedingViolations = speedingViolations,
    )

    private companion object {
        const val MAX_ACCURACY_M = 40.0
        const val MIN_STEP_M = 5.0
        const val MAX_STEP_M = 500.0
    }
}
