package io.github.jeelnadaa.waypoint.core.location

import io.github.jeelnadaa.waypoint.core.model.Geo
import kotlin.math.abs

enum class HeadingSource { NONE, COMPASS, GPS_COURSE }

data class HeadingState(
    /** Smoothed heading, degrees clockwise from true north, [0, 360). */
    val heading: Double,
    val source: HeadingSource,
    /** Full width of the heading cone in degrees: narrow when sure, wide when unsure. */
    val coneWidthDeg: Double,
    /** True when the compass has been unreliable for a while: show the "figure 8" hint. */
    val needsCalibration: Boolean,
    /** In a vehicle: the arrow shows the way it drives, however the phone lies. */
    val locked: Boolean = false,
)

/**
 * Decides where the player arrow points (SPEC.md §4.1).
 *
 * - On foot or standing: compass heading (true north), so the arrow follows the phone even when still. Trembling of a
 *   few degrees is not shown.
 * - In a vehicle ([vehicle], or driven at >= [enterGpsSpeedMps] just now): the way it drives, also while it waits at a
 *   light. The phone may lie upside down. Without a trip the compass comes back when the phone is turned by hand while
 *   standing, or after walking away from the car.
 * - A circular low-pass filter smooths every change, so 359 -> 1 degree never spins the long way round.
 *
 * Pure logic, no Android types: fully unit-testable.
 */
class HeadingFusion(
    private val enterGpsSpeedMps: Double = 10.0 / 3.6,
    private val smoothing: Double = 0.25,
    /** GPS speaks once a second, the compass 16 times: smoothing it as much would turn the arrow seconds late. */
    private val gpsSmoothing: Double = 0.8,
    private val unreliableAccuracyDeg: Double = 45.0,
    private val calibrationHintAfterMs: Long = 4_000,
) {
    private var smoothed: Double? = null
    /** On a trip by car, motorbike or bicycle, or shown on a car's screen. */
    var vehicle = false
    /** Driven just now, by the GPS alone. */
    private var driving = false
    private var courseKnown = false
    private val locked get() = driving || (vehicle && courseKnown)
    private var slowSince: Long? = null
    private var standing = false
    /** Where the phone pointed when the vehicle stopped, and since when it has pointed elsewhere. */
    private var pointed: Double? = null
    private var turnedSince: Long? = null
    private var backwards = 0
    /** The compass is followed until it has been reached, then small changes are left out. */
    private var turning = true
    private var steady = 0.0
    private var usingGps = false
    private var lastCompassAccuracy: Double? = null
    private var unreliableSince: Long? = null
    /** The last GPS directions while on foot, newest last: one alone is noise, several that agree are the way walked. */
    private val walked = ArrayDeque<Double>()
    private var lastCompass: Double? = null
    /** When the compass first spoke after the last fix (GPS time is another clock); null right after one. */
    private var gpsSince: Long? = null

    var state = HeadingState(0.0, HeadingSource.NONE, DEFAULT_CONE, false)
        private set

    /** [azimuthTrueDeg] is already corrected for declination and display rotation. */
    fun onCompass(azimuthTrueDeg: Double, accuracyDeg: Double?, timeMs: Long): HeadingState {
        lastCompassAccuracy = accuracyDeg
        lastCompass = Geo.normalizeDegrees(azimuthTrueDeg)
        // Without news from the GPS the compass takes over again.
        val since = gpsSince ?: timeMs.also { gpsSince = it }
        if (usingGps && timeMs - since > GPS_SILENT_MS) usingGps = false
        // A tunnel is no reason to look at the compass; a minute without any news is.
        if (driving && !vehicle && (timeMs - since > DRIVEN_SILENT_MS || turnedByHand(timeMs))) park()
        if (locked) {
            state = state.copy(needsCalibration = false, locked = true)
            return state
        }
        val unreliable = accuracyDeg == null || accuracyDeg > unreliableAccuracyDeg
        unreliableSince = if (unreliable) (unreliableSince ?: timeMs) else null
        if (!usingGps) followCompass(timeMs)
        else state = state.copy(needsCalibration = calibrationNeeded(timeMs))
        return state
    }

    fun onGps(bearingDeg: Double?, speedMps: Double?, timeMs: Long): HeadingState {
        val speed = speedMps ?: 0.0
        gpsSince = null
        if (bearingDeg != null && speed >= enterGpsSpeedMps) driving = true
        if (speed < STANDING_MPS != standing) {
            standing = !standing
            pointed = null
            turnedSince = null
        }
        if (driving && !vehicle) {
            slowSince = if (speed >= WALKING_MPS && speed < enterGpsSpeedMps) slowSince ?: timeMs else if (speed >= enterGpsSpeedMps) null else slowSince
            if (slowSince?.let { timeMs - it > ON_FOOT_AFTER_MS } == true) park()
        }
        if (driving || vehicle) {
            usingGps = false
            walked.clear()
            if (bearingDeg != null && speed >= ROLLING_MPS && !rollsBack(bearingDeg, speed)) {
                courseKnown = true
                apply(bearingDeg, HeadingSource.GPS_COURSE, timeMs)
            }
            return state
        }
        usingGps = walking(bearingDeg, speed)
        if (usingGps && bearingDeg != null) apply(bearingDeg, HeadingSource.GPS_COURSE, timeMs)
        return state
    }

    /** Out of the car: the compass counts again. */
    private fun park() {
        driving = false
        courseKnown = false
        slowSince = null
        turning = true
    }

    /** Someone took the phone and turned it to see what lies which way. Only while standing: a turning car turns the phone too. */
    private fun turnedByHand(timeMs: Long): Boolean {
        val now = lastCompass ?: return false
        if (!standing) return false
        val from = pointed ?: now.also { pointed = it }
        if (abs(Geo.angleDelta(from, now)) < BY_HAND_DEG) turnedSince = null
        else if (turnedSince == null) turnedSince = timeMs
        return turnedSince?.let { timeMs - it >= BY_HAND_MS } == true
    }

    /** Reversing out of a parking space: the car still points the other way. Several fixes that say so are a U-turn. */
    private fun rollsBack(bearingDeg: Double, speed: Double): Boolean {
        val now = smoothed?.takeIf { courseKnown } ?: return false
        backwards = if (speed < enterGpsSpeedMps && abs(Geo.angleDelta(now, bearingDeg)) > 120) backwards + 1 else 0
        return backwards in 1..4
    }

    private fun followCompass(timeMs: Long) {
        val to = lastCompass ?: return
        if (!turning && abs(Geo.angleDelta(steady, to)) > STEADY_DEG) turning = true
        apply(if (turning) to else steady, HeadingSource.COMPASS, timeMs)
        if (turning && abs(Geo.angleDelta(smoothed ?: to, to)) < 0.5) {
            turning = false
            steady = to
        }
    }

    /**
     * On foot the compass leads, so the arrow turns with the phone. It is wrong near metal, uncalibrated or in a pocket:
     * then steady walking one way for a few seconds corrects it.
     */
    private fun walking(bearingDeg: Double?, speed: Double): Boolean {
        if (bearingDeg == null || speed < WALKING_MPS) {
            walked.clear()
            return false
        }
        walked.addLast(bearingDeg)
        while (walked.size > WALKED_FIXES) walked.removeFirst()
        if (walked.size < WALKED_FIXES || walked.any { abs(Geo.angleDelta(it, bearingDeg)) > WALKED_SPREAD_DEG }) return false
        val compass = lastCompass ?: return true
        val unsure = unreliableSince != null
        return unsure || abs(Geo.angleDelta(compass, bearingDeg)) > (if (usingGps) COMPASS_AGREES_DEG else COMPASS_WRONG_DEG)
    }

    private fun apply(target: Double, source: HeadingSource, timeMs: Long) {
        val t = Geo.normalizeDegrees(target)
        val next = smoothed?.let { Geo.normalizeDegrees(it + (if (source == HeadingSource.GPS_COURSE) gpsSmoothing else smoothing) * Geo.angleDelta(it, t)) } ?: t
        smoothed = next
        state = HeadingState(
            heading = next,
            source = source,
            coneWidthDeg = coneWidth(source),
            needsCalibration = source == HeadingSource.COMPASS && !vehicle && calibrationNeeded(timeMs),
            locked = driving || vehicle,
        )
    }

    private fun coneWidth(source: HeadingSource): Double = when (source) {
        HeadingSource.GPS_COURSE -> MIN_CONE
        HeadingSource.NONE -> DEFAULT_CONE
        HeadingSource.COMPASS -> (lastCompassAccuracy?.times(2.0) ?: DEFAULT_CONE).coerceIn(MIN_CONE, MAX_CONE)
    }

    private fun calibrationNeeded(timeMs: Long): Boolean =
        unreliableSince?.let { timeMs - it >= calibrationHintAfterMs } ?: false

    companion object {
        const val WALKING_MPS = 0.7
        const val STANDING_MPS = 0.5
        /** Slower than this the direction of the GPS is noise. */
        const val ROLLING_MPS = 1.5
        const val ON_FOOT_AFTER_MS = 25_000L
        const val BY_HAND_DEG = 35.0
        const val BY_HAND_MS = 400L
        const val STEADY_DEG = 8.0
        const val DRIVEN_SILENT_MS = 60_000L
        const val WALKED_FIXES = 4
        const val WALKED_SPREAD_DEG = 35.0
        const val COMPASS_WRONG_DEG = 50.0
        const val COMPASS_AGREES_DEG = 25.0
        const val GPS_SILENT_MS = 5_000L
        const val MIN_CONE = 30.0
        const val DEFAULT_CONE = 60.0
        const val MAX_CONE = 120.0
    }
}
