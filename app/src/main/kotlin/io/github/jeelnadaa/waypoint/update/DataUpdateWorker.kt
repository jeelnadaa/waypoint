package io.github.jeelnadaa.waypoint.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.jeelnadaa.waypoint.MainActivity
import io.github.jeelnadaa.waypoint.R
import io.github.jeelnadaa.waypoint.WaypointApp
import io.github.jeelnadaa.waypoint.download.DownloadService
import io.github.jeelnadaa.waypoint.ui.DataUpdates
import io.github.jeelnadaa.waypoint.ui.names
import java.util.concurrent.TimeUnit

/** Runs [DataUpdater] on Wi-Fi while the phone charges. Android may stop it after some minutes and start it again: downloads carry on. */
class DataUpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val result = DataUpdater((ctx as WaypointApp).graph, { ctx.filesDir.usableSpace }) { DownloadService.running && onWifi() }.run()
        if (result.done.items.isNotEmpty()) notify(ctx, result.done)
        return if (result.again) Result.retry() else Result.success()
    }

    private fun onWifi(): Boolean {
        val cm = applicationContext.getSystemService(ConnectivityManager::class.java)
        return cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
    }

    companion object {
        private const val CHANNEL = "data-updates"
        private const val ID = 4

        fun request(): PeriodicWorkRequest = PeriodicWorkRequestBuilder<DataUpdateWorker>(12, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).setRequiresCharging(true).setRequiresStorageNotLow(true).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.MINUTES)
            .build()

        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("data-update", ExistingPeriodicWorkPolicy.UPDATE, request())
        }

        /** "Your downloads are up to date: Map, Places" */
        fun notify(ctx: Context, done: DataUpdates) {
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
            ctx.getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.data_updates_title), NotificationManager.IMPORTANCE_LOW))
            val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            NotificationManagerCompat.from(ctx).notify(
                ID,
                NotificationCompat.Builder(ctx, CHANNEL)
                    .setSmallIcon(R.drawable.ic_stat_waypoint)
                    .setContentTitle(ctx.getString(R.string.data_updated))
                    .setContentText(done.names(ctx))
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build(),
            )
        }
    }
}
