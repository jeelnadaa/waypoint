package io.github.jeelnadaa.waypoint.core.location

import io.github.jeelnadaa.waypoint.core.model.Geo

enum class HeadingSource { NONE, COMPASS, GPS_COURSE }

data class HeadingState(
    /** Smoothed heading, degrees clockwise from true north, [0, 360). */
    val heading: Double,
    val source: HeadingSource,
    /** Full width of the heading cone in degrees: narrow when sure, wide when unsure. */
    val coneWidthDeg: Double,
    /** True when the compass has been unreliable for a while: show the "figure 8" hint. */
    val needsCalibration: Boolean,
)

/**
 * Decides where the player arrow points (SPEC.md §4.1).
 *
 * - Slow or standing: compass heading (true north), so the arrow follows the phone even when still.
 * - Moving at >= [enterGpsSpeedMps] with a GPS bearing: GPS course. Back to compass below [exitGpsSpeedMps].
 * - A circular low-pass filter smooths every change, so 359 -> 1 degree never spins the long way round.
 *
 * Pure logic, no Android types: fully unit-testable.
 */
class HeadingFusion(
    private val enterGpsSpeedMps: Double = 10.0 / 3.6,
    private val exitGpsSpeedMps: Double = 7.0 / 3.6,
    private val smoothing: Double = 0.25,
    /** GPS speaks once a second, the compass 16 times: smoothing it as much would turn the arrow seconds late. */
    private val gpsSmoothing: Double = 0.8,
    private val unreliableAccuracyDeg: Double = 45.0,
    private val calibrationHintAfterMs: Long = 4_000,
) {
    private var smoothed: Double? = null
    private var usingGps = false
    private var lastCompassAccuracy: Double? = null
    private var unreliableSince: Long? = null
    private var lastGpsBearing: Double? = null

    var state = HeadingState(0.0, HeadingSource.NONE, DEFAULT_CONE, false)
        private set

    /** [azimuthTrueDeg] is already corrected for declination and display rotation. */
    fun onCompass(azimuthTrueDeg: Double, accuracyDeg: Double?, timeMs: Long): HeadingState {
        lastCompassAccuracy = accuracyDeg
        val unreliable = accuracyDeg == null || accuracyDeg > unreliableAccuracyDeg
        unreliableSince = if (unreliable) (unreliableSince ?: timeMs) else null
        if (!usingGps) apply(azimuthTrueDeg, HeadingSource.COMPASS, timeMs)
        else state = state.copy(needsCalibration = calibrationNeeded(timeMs))
        return state
    }

    fun onGps(bearingDeg: Double?, speedMps: Double?, timeMs: Long): HeadingState {
        val speed = speedMps ?: 0.0
        usingGps = when {
            bearingDeg == null -> false
            usingGps -> speed >= exitGpsSpeedMps
            else -> speed >= enterGpsSpeedMps
        }
        lastGpsBearing = bearingDeg
        if (usingGps && bearingDeg != null) apply(bearingDeg, HeadingSource.GPS_COURSE, timeMs)
        return state
    }

    private fun apply(target: Double, source: HeadingSource, timeMs: Long) {
        val t = Geo.normalizeDegrees(target)
        val next = smoothed?.let { Geo.normalizeDegrees(it + (if (source == HeadingSource.GPS_COURSE) gpsSmoothing else smoothing) * Geo.angleDelta(it, t)) } ?: t
        smoothed = next
        state = HeadingState(
            heading = next,
            source = source,
            coneWidthDeg = coneWidth(source),
            needsCalibration = source == HeadingSource.COMPASS && calibrationNeeded(timeMs),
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
        const val MIN_CONE = 30.0
        const val DEFAULT_CONE = 60.0
        const val MAX_CONE = 120.0
    }
}
