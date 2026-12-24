package io.github.jeelnadaa.waypoint.core.location

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * How far the GPS is off at the moment, in metres east and north. The error of a phone's GPS changes slowly, over a
 * minute or so. A road that is surely being driven shows the part of it across that road; after a few bends all of it
 * is known. A Kalman filter with two values.
 */
class GpsDrift {
    var east = 0.0
        private set
    var north = 0.0
        private set
    private var pee = TYPICAL_M * TYPICAL_M
    private var pnn = pee
    private var pen = 0.0

    /** Time passes: what was learned is worth less and less. */
    fun pass(seconds: Double) {
        val keep = exp(-seconds.coerceAtLeast(0.0) / CHANGES_AFTER_S)
        val fresh = TYPICAL_M * TYPICAL_M * (1 - keep * keep)
        east *= keep
        north *= keep
        pee = pee * keep * keep + fresh
        pnn = pnn * keep * keep + fresh
        pen *= keep * keep
    }

    /** The GPS was [meters] off in the direction ([e], [n]), a unit vector across the road. */
    fun seen(meters: Double, e: Double, n: Double) {
        val ge = pee * e + pen * n
        val gn = pen * e + pnn * n
        val spread = e * ge + n * gn + LANE_M * LANE_M
        val surprise = meters - (e * east + n * north)
        // A leap is another lane or another road, not drift.
        if (abs(surprise) > 2 * sqrt(spread)) return
        east += ge / spread * surprise
        north += gn / spread * surprise
        pee -= ge * ge / spread
        pnn -= gn * gn / spread
        pen -= ge * gn / spread
    }

    private companion object {
        const val TYPICAL_M = 4.0
        const val CHANGES_AFTER_S = 60.0
        /** A car is not on the line in the middle of its road. */
        const val LANE_M = 3.0
    }
}
