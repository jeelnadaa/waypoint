package io.github.jeelnadaa.waypoint.ui

import io.github.jeelnadaa.waypoint.core.location.HeadingSource
import io.github.jeelnadaa.waypoint.core.location.PlayerState
import io.github.jeelnadaa.waypoint.core.map.PlayerMarker

/** The arrow for this position; null while there is none. */
fun PlayerState.toMarker(): PlayerMarker? = fix?.let { f ->
    PlayerMarker(
        f.point, f.accuracyMeters, heading.heading, heading.coneWidthDeg,
        speedMps = f.speedMps, courseDeg = f.bearingDeg.takeIf { heading.source == HeadingSource.GPS_COURSE }, timeMs = f.timeMs,
        locked = heading.locked, road = f.road?.line, atMs = f.atMs,
    )
}
