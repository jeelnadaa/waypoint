package io.github.jeelnadaa.waypoint

import android.app.Application
import android.os.StrictMode
import io.github.jeelnadaa.waypoint.update.UpdateWorker
import org.maplibre.android.MapLibre

open class WaypointApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) {
            StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.Builder().detectNetwork().penaltyLog().build())
        }
        graph = AppGraph(this)
        initNative()
        if (!BuildConfig.DEBUG) UpdateWorker.schedule(this)
    }

    /** Native map engine. Overridden in JVM tests, where the native library cannot load. */
    protected open fun initNative() {
        MapLibre.getInstance(this)
        graph.offline.configure()
    }
}
