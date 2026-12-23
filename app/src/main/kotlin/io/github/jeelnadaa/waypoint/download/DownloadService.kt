package io.github.jeelnadaa.waypoint.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.jeelnadaa.waypoint.AppGraph
import io.github.jeelnadaa.waypoint.MainActivity
import io.github.jeelnadaa.waypoint.R
import io.github.jeelnadaa.waypoint.WaypointApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

/** Keeps the app alive while maps, buildings, roads or places are downloaded, also with the screen off; shows how far it is. */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var awake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val graph = (application as WaypointApp).graph
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.offline_maps), NotificationManager.IMPORTANCE_LOW))
        try {
            ServiceCompat.startForeground(this, ID, notification(0), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } catch (_: IllegalStateException) {
            // Started a moment too late, from the background: the download itself goes on as long as the app lives.
            stopSelf()
            return START_NOT_STICKY
        }
        running = true
        if (awake == null) {
            awake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "waypoint:download").apply { acquire(MAX_MS) }
            scope.launch {
                progress(graph).collect { p ->
                    if (p == null) end() else nm.notify(ID, notification(p))
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun end() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Android gives a download six hours a day; what is here stays, and the rest goes on next time. */
    override fun onTimeout(startId: Int, fgsType: Int) = end()

    private fun notification(percent: Int): Notification = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_stat_waypoint)
        .setContentTitle(getString(R.string.offline_maps))
        .setContentText(getString(R.string.downloading, percent))
        .setProgress(100, percent, false)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE))
        .build()

    override fun onDestroy() {
        running = false
        scope.cancel()
        awake?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }

    companion object {
        /** Whether the app is kept alive for a download right now. */
        @Volatile var running = false
            private set

        private const val CHANNEL = "downloads"
        private const val ID = 3
        private const val MAX_MS = 6 * 3600 * 1000L

        /** Percent of everything being downloaded right now; null when nothing is. */
        fun progress(graph: AppGraph): Flow<Int?> = combine(graph.tiles.state, graph.routingAreas.state, graph.searchAreas.state) { tiles, roads, places ->
            val running = roads.entries.mapNotNull { e -> e.progress?.let { it to e.area.downloadSize } } +
                places.entries.mapNotNull { e -> e.progress?.let { it to e.area.downloadSize } }
            val queued = tiles.queue.sumOf { it.size }
            if (queued == 0L && running.isEmpty()) return@combine null
            // Against everything of the same kind, so the bar does not start over with every file.
            val kinds = tiles.queue.mapTo(HashSet()) { it.file.substringBefore('-') }
            val all = (tiles.maps.flatMap { it.parts } + tiles.buildings.flatMap { it.cells }).filter { it.file.substringBefore('-') in kinds && (it.file in tiles.files || it in tiles.queue) }
            val total = all.sumOf { it.size } + running.sumOf { it.second }
            val done = all.sumOf { it.size } - queued + tiles.current + running.sumOf { (it.first * it.second).toLong() }
            if (total <= 0) 0 else (done * 100 / total).toInt().coerceIn(0, 100)
        }.distinctUntilChanged()

        /** Starts the service whenever a download begins, whichever button started it. */
        fun watch(context: Context, graph: AppGraph) {
            progress(graph).map { it != null }.distinctUntilChanged().onEach { busy ->
                if (busy) runCatching { ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java)) }
            }.launchIn(graph.appScope)
        }
    }
}
