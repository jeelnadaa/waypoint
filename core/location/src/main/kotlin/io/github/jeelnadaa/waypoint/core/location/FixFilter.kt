package io.github.jeelnadaa.waypoint.core.location

import io.github.jeelnadaa.waypoint.core.model.Geo
import kotlin.math.max
import kotlin.math.min

/**
 * Drops fixes that cannot be true: a reflection off a building "moves" the phone 80 m in a second, a cell-tower fix
 * lands a street away. Holds the position while standing, where GPS wanders. Pure logic, no Android types.
 */
class FixFilter {
    private var last: LocationFix? = null
    private var rejected = 0

    /** The fix to use, or null to ignore this one. */
    fun accept(fix: LocationFix): LocationFix? {
        val before = last ?: return take(fix)
        val seconds = (fix.timeMs - before.timeMs) / 1000.0
        // An older fix arriving late; far in the past means the clock was corrected.
        if (seconds < 0 && seconds > -60) return null
        if (seconds < 0 || seconds > SILENCE_S) return take(fix)

        val distance = Geo.distance(before.point, fix.point)
        val vague = fix.accuracyMeters > VAGUE_M && before.accuracyMeters <= VAGUE_M
        val fastest = max(before.speedMps ?: DEFAULT_SPEED, fix.speedMps ?: DEFAULT_SPEED) * 1.5 + 10
        val reachable = fastest * max(seconds, 0.5) + min(fix.accuracyMeters, 30f) + min(before.accuracyMeters, 30f)
        if (vague || distance > reachable) {
            // Several in a row that agree with each other are the truth, and the old position was wrong.
            if (++rejected <= MAX_REJECTED) return null
            return take(fix)
        }
        val standing = fix.speedMps != null && fix.speedMps < STANDING_MPS
        if (standing && distance < max(4.0, min(fix.accuracyMeters, 20f) * 0.8)) return take(fix.copy(point = before.point))
        return take(fix)
    }

    private fun take(fix: LocationFix): LocationFix {
        last = fix
        rejected = 0
        return fix
    }

    private companion object {
        const val VAGUE_M = 75f
        const val SILENCE_S = 8.0
        const val MAX_REJECTED = 5
        const val STANDING_MPS = 0.5
        const val DEFAULT_SPEED = 15.0
    }
}
