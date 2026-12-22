package io.github.jeelnadaa.waypoint.core.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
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
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flow

/** GPS fixes from the fused provider, falling back to the platform LocationManager without Play services. */
class LocationSource(private val context: Context) {

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Positions to show and navigate by: impossible jumps and standing-still drift are taken out ([FixFilter]). */
    fun fixes(intervalMs: Long = 1_000): Flow<LocationFix> = flow {
        val filter = FixFilter()
        rawFixes(intervalMs).collect { raw -> filter.accept(raw)?.let { emit(it) } }
    }

    @SuppressLint("MissingPermission")
    private fun rawFixes(intervalMs: Long): Flow<LocationFix> = callbackFlow {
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
                    lm.getLastKnownLocation(provider)?.let { trySend(it.toFix()) }
                    lm.requestLocationUpdates(provider, intervalMs, 0f, listener, Looper.getMainLooper())
                }
        }

        if (fused != null) {
            fused.lastLocation.addOnSuccessListener { it?.let { loc -> trySend(loc.toFix()) } }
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
        )
    }
}
