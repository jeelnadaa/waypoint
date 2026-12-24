package io.github.jeelnadaa.waypoint.core.location

import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.RoadSpot

data class LocationFix(
    val point: GeoPoint,
    val accuracyMeters: Float,
    val bearingDeg: Double?,
    val speedMps: Double?,
    val altitude: Double,
    val timeMs: Long,
    /** The road the vehicle is on, when [RoadKeeper] knows it. */
    val road: RoadSpot? = null,
    /** When this position was true, on the clock that runs since the phone was started; 0 = unknown. */
    val atMs: Long = 0,
    /** Worked out where the GPS says nothing, such as in a tunnel ([BlindDrive]). */
    val estimated: Boolean = false,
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
