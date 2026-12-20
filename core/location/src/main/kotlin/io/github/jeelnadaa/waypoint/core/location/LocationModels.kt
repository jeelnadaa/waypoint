package io.github.jeelnadaa.waypoint.core.location

import io.github.jeelnadaa.waypoint.core.model.GeoPoint

data class LocationFix(
    val point: GeoPoint,
    val accuracyMeters: Float,
    val bearingDeg: Double?,
    val speedMps: Double?,
    val altitude: Double,
    val timeMs: Long,
)

data class CompassReading(
    /** Degrees clockwise from magnetic north, already remapped for the display rotation. */
    val azimuthMagneticDeg: Double,
    /** Estimated error in degrees, null when unknown. */
    val accuracyDeg: Double?,
    val timeMs: Long,
)

/** Everything the map needs to draw the player arrow. */
data class PlayerState(
    val fix: LocationFix?,
    val heading: HeadingState,
)
