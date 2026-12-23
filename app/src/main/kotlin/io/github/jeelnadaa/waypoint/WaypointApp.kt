package io.github.jeelnadaa.waypoint

import android.app.Application
import android.os.StrictMode
import io.github.jeelnadaa.waypoint.car.AppCarHost
import io.github.jeelnadaa.waypoint.car.CarHost
import io.github.jeelnadaa.waypoint.car.CarHostProvider
import io.github.jeelnadaa.waypoint.update.DataUpdateWorker
import io.github.jeelnadaa.waypoint.update.UpdateWorker

open class WaypointApp : Application(), CarHostProvider {
    lateinit var graph: AppGraph
        private set

    /** Android Auto talks to the app through this (created when a car connects). */
    override val carHost: CarHost by lazy { AppCarHost(this, graph) }

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) {
            StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.Builder().detectNetwork().penaltyLog().build())
        }
        graph = AppGraph(this, packsUrl(), routingUrl(), searchUrl(), valhallaUrl(), clock(), detailsUrl(), basemapUrl = basemapUrl(), buildingsUrl = buildingsUrl())
        io.github.jeelnadaa.waypoint.download.DownloadService.watch(this, graph)
        initNative()
        if (!BuildConfig.DEBUG && BuildConfig.SELF_UPDATE) UpdateWorker.schedule(this)
        if (!BuildConfig.DEBUG) DataUpdateWorker.schedule(this)
    }

    /** Where the pack catalog lives. Overridden in JVM tests, which must not use the network. */
    protected open fun packsUrl(): String = BuildConfig.PACKS_URL
    protected open fun routingUrl(): String = BuildConfig.ROUTING_URL
    protected open fun searchUrl(): String = BuildConfig.SEARCH_URL
    protected open fun basemapUrl(): String = BuildConfig.BASEMAP_URL
    protected open fun buildingsUrl(): String = BuildConfig.BUILDINGS_URL
    protected open fun detailsUrl(): String = BuildConfig.DETAILS_URL
    protected open fun valhallaUrl(): String = BuildConfig.VALHALLA_URL
    protected open fun clock(): () -> Long = System::currentTimeMillis

    /** Native map engine. Overridden in JVM tests, where the native library cannot load. */
    protected open fun initNative() {
        io.github.jeelnadaa.waypoint.core.map.MapEngine.start(this, graph.mapHttp) { graph.tiles.refresh() }
        graph.tiles.refresh()
        graph.offline.configure()
    }
}
