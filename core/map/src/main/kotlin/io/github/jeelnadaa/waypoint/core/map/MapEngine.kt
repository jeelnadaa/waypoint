package io.github.jeelnadaa.waypoint.core.map

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import okhttp3.OkHttpClient
import org.maplibre.android.MapLibre
import org.maplibre.android.module.http.HttpRequestUtil

/** Starts the native map engine with all its requests going through [http] (see [TileServer]). */
object MapEngine {
    fun start(context: Context, http: OkHttpClient, onNetworkBack: () -> Unit = {}) {
        MapLibre.getInstance(context)
        HttpRequestUtil.setOkHttpClient(http)
        // Without internet the engine would not even ask for tiles, and downloaded countries could not answer.
        MapLibre.setConnected(true)
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                // "Off and on again" makes it repeat right away what failed meanwhile.
                MapLibre.setConnected(false)
                MapLibre.setConnected(true)
                onNetworkBack()
            }
        }
        try { cm.registerDefaultNetworkCallback(callback, Handler(Looper.getMainLooper())) } catch (_: RuntimeException) { }
    }
}
