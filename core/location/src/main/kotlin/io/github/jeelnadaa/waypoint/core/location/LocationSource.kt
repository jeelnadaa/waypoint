package io.github.jeelnadaa.waypoint.core.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** GPS fixes from the fused provider, falling back to the platform LocationManager without Play services. */
class LocationSource(private val context: Context, private val roads: RoadKeeper? = null) {

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Positions to show and navigate by: impossible jumps and standing-still drift are taken out ([FixFilter]), cars are kept on their road ([RoadKeeper]) and carried on through tunnels ([BlindDrive]). */
    fun fixes(intervalMs: Long = 1_000): Flow<LocationFix> = steadyFixes(_recalibrations, SilenceWatch.LIMITS_MS) { fresh -> rawFixes(intervalMs, fresh) }
        .map { roads?.place(it) ?: it }
        .carriedOn(BlindDrive { roads?.trip?.invoke() }, SystemClock::elapsedRealtime)

    private val _recalibrations = MutableStateFlow(0)

    /** Counts up with every [recalibrate]; the compass starts over with it. */
    val recalibrations: StateFlow<Int> = _recalibrations.asStateFlow()

    /** Forget every position so far and ask the GPS anew. */
    fun recalibrate() {
        roads?.startOver()
        _recalibrations.update { it + 1 }
    }

    @SuppressLint("MissingPermission")
    private fun rawFixes(intervalMs: Long, fresh: Boolean): Flow<LocationFix> = callbackFlow {
        if (!hasPermission()) {
            close()
            return@callbackFlow
        }
        val fused = runCatching { LocationServices.getFusedLocationProviderClient(context) }.getOrNull()
        var platformListener: LocationListener? = null
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let { trySend(it.toFix()) }
            }
        }
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, intervalMs)
            .setMinUpdateIntervalMillis(intervalMs / 2)
            .setWaitForAccurateLocation(false)
            .build()

        fun startPlatform() {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val listener = LocationListener { trySend(it.toFix()) }
            platformListener = listener
            listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
                .forEach { provider ->
                    if (!fresh) lm.getLastKnownLocation(provider)?.let { trySend(it.toFix()) }
                    lm.requestLocationUpdates(provider, intervalMs, 0f, listener, Looper.getMainLooper())
                }
        }

        if (fused != null) {
            // The last known position is a quick start, but exactly what a new beginning must not trust.
            if (!fresh) fused.lastLocation.addOnSuccessListener { it?.let { loc -> trySend(loc.toFix()) } }
            fused.requestLocationUpdates(request, callback, Looper.getMainLooper())
                .addOnFailureListener { startPlatform() }
        } else {
            startPlatform()
        }
        awaitClose {
            fused?.removeLocationUpdates(callback)
            platformListener?.let { (context.getSystemService(Context.LOCATION_SERVICE) as LocationManager).removeUpdates(it) }
        }
    }.conflate()

    companion object {
        fun Location.toFix() = LocationFix(
            point = GeoPoint(latitude, longitude),
            accuracyMeters = if (hasAccuracy()) accuracy else 50f,
            bearingDeg = if (hasBearing()) bearing.toDouble() else null,
            speedMps = if (hasSpeed()) speed.toDouble() else null,
            altitude = if (hasAltitude()) altitude else 0.0,
            timeMs = time,
            atMs = elapsedRealtimeNanos / 1_000_000,
        )
    }
}
