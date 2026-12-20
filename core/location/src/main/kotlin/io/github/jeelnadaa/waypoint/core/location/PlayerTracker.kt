package io.github.jeelnadaa.waypoint.core.location

import android.hardware.GeomagneticField
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Merges GPS fixes and compass readings into one [PlayerState] stream.
 * Compass readings are converted from magnetic to true north using the local declination.
 */
class PlayerTracker(
    private val locations: LocationSource,
    private val compass: CompassSensor,
) {
    fun states(): Flow<PlayerState> = channelFlow {
        val fusion = HeadingFusion()
        val lock = Mutex()
        var lastFix: LocationFix? = null
        var declination = 0.0

        launch {
            locations.fixes().collect { fix ->
                lock.withLock {
                    lastFix = fix
                    declination = GeomagneticField(
                        fix.point.lat.toFloat(), fix.point.lon.toFloat(), fix.altitude.toFloat(), fix.timeMs,
                    ).declination.toDouble()
                    val heading = fusion.onGps(fix.bearingDeg, fix.speedMps, fix.timeMs)
                    send(PlayerState(fix, heading))
                }
            }
        }
        launch {
            compass.readings().collect { r ->
                lock.withLock {
                    val heading = fusion.onCompass(r.azimuthMagneticDeg + declination, r.accuracyDeg, r.timeMs)
                    send(PlayerState(lastFix, heading))
                }
            }
        }
    }
}
