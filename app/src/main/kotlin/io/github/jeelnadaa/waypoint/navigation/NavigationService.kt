package io.github.jeelnadaa.waypoint.navigation

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.car.app.notification.CarAppExtender
import androidx.car.app.notification.CarPendingIntent
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.jeelnadaa.waypoint.MainActivity
import io.github.jeelnadaa.waypoint.R
import io.github.jeelnadaa.waypoint.WaypointApp
import io.github.jeelnadaa.waypoint.car.WaypointCarAppService
import io.github.jeelnadaa.waypoint.core.model.Format
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps guidance running while navigating, also with the screen off (foreground service, type location).
 * Feeds GPS fixes to the [NavigationSession] and shows the next turn in its notification.
 */
class NavigationService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val graph = (application as WaypointApp).graph
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.nav_channel), NotificationManager.IMPORTANCE_LOW))
        ServiceCompat.startForeground(this, ID, notification(getString(R.string.navigating), null), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)

        scope.coroutineContext[kotlinx.coroutines.Job]?.children?.forEach { it.cancel() }
        scope.launch { graph.locationSource.fixes().collect { graph.navigation.onFix(it) } }
        scope.launch {
            graph.navigation.state.map { s ->
                if (s == null) null else {
                    val next = s.guidance?.next
                    val units = graph.unitsNow()
                    next?.let { "${Format.distance(it.distanceMeters, units)} · ${it.maneuver.streetNames.firstOrNull() ?: it.maneuver.instruction}" }
                        ?: getString(R.string.navigating)
                }
            }.distinctUntilChanged().collect { text ->
                if (text == null) {
                    ServiceCompat.stopForeground(this@NavigationService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else {
                    val sub = graph.navigation.state.value?.let { nav ->
                        val g = nav.guidance ?: return@let null
                        if (nav.remainingStops.size > 1) {
                            val units = graph.unitsNow()
                            val nextLabel = nav.remainingStops.first().name.ifBlank { getString(R.string.navigating) }
                            getString(
                                R.string.nav_notif_multistop,
                                Format.duration(g.nextStopSecondsRemaining),
                                Format.distance(g.nextStopDistanceRemaining, units),
                                nextLabel,
                                Format.duration(g.secondsRemaining),
                            )
                        } else {
                            Format.duration(g.secondsRemaining)
                        }
                    }
                    nm.notify(ID, notification(text, sub))
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun notification(title: String, subtitle: String?) = tripNotification(this, title, subtitle)

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "navigation"
        private const val ID = 2

        internal fun tripNotification(context: Context, title: String, subtitle: String?): Notification {
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
            // Android Auto shows the next turn beside other apps only for a notification made for the car.
            val openInCar = CarPendingIntent.getCarApp(context, 1, Intent().setComponent(ComponentName(context, WaypointCarAppService::class.java)), PendingIntent.FLAG_UPDATE_CURRENT)
            return NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_waypoint)
                .setContentTitle(title)
                .setContentText(subtitle)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
                .setContentIntent(open)
                .extend(CarAppExtender.Builder().setContentTitle(title).setContentIntent(openInCar).build())
                .build()
        }

        fun start(context: Context) = ContextCompat.startForegroundService(context, Intent(context, NavigationService::class.java))
        fun stop(context: Context) = context.stopService(Intent(context, NavigationService::class.java))
    }
}
