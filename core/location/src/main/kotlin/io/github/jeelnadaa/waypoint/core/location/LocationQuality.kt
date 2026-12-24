package io.github.jeelnadaa.waypoint.core.location

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.IntentSender
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.tasks.await

/** What on this phone keeps the position from being as good as it can be (SPEC.md §4.1). */
sealed interface PositionProblem {
    /** The whole phone's location switch is off. */
    data object SwitchedOff : PositionProblem
    /** Only the approximate position is allowed: a circle of some kilometres, useless for finding a turn. */
    data object Approximate : PositionProblem
    /** GPS alone: Wi-Fi and mobile masts, which help between tall buildings, are not used. [fix] is the phone's own question about it. */
    data class NoHelp(val fix: IntentSender) : PositionProblem
}

class LocationQuality(private val context: Context) {
    suspend fun problem(): PositionProblem? {
        fun allowed(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
        val fine = allowed(Manifest.permission.ACCESS_FINE_LOCATION)
        if (!fine && !allowed(Manifest.permission.ACCESS_COARSE_LOCATION)) return null
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        if (!LocationManagerCompat.isLocationEnabled(manager)) return PositionProblem.SwitchedOff
        if (!fine) return PositionProblem.Approximate
        return try {
            val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1_000).build()
            LocationServices.getSettingsClient(context).checkLocationSettings(LocationSettingsRequest.Builder().addLocationRequest(request).build()).await()
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: ResolvableApiException) {
            PositionProblem.NoHelp(e.resolution.intentSender)
        } catch (_: Exception) {
            // No Play services, or nothing that could be changed.
            null
        }
    }

    /** Something about the phone's location settings was changed. */
    fun changes(): Flow<Unit> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) { trySend(Unit) }
        }
        val filter = IntentFilter(LocationManager.PROVIDERS_CHANGED_ACTION).apply { addAction(LocationManager.MODE_CHANGED_ACTION) }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        awaitClose { context.unregisterReceiver(receiver) }
    }.conflate()
}
