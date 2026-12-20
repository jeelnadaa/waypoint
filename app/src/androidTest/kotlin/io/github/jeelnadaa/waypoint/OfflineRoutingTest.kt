package io.github.jeelnadaa.waypoint

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.RouteStop
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.core.nav.ValhallaClient
import io.github.jeelnadaa.waypoint.core.routing.OnDeviceRouter
import io.github.jeelnadaa.waypoint.core.routing.RoutingAreaInstaller
import io.github.jeelnadaa.waypoint.core.routing.RoutingCatalog
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Offline routing end to end on a real Android system (SPEC.md §7.2): the published catalog, the verified
 * download of the Monaco test region, the native Valhalla engine on the device, and parsing its route.
 */
@RunWith(AndroidJUnit4::class)
class OfflineRoutingTest {
    @Test fun routesMonacoWithTheEngineOnTheDevice() = runBlocking<Unit> {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val http = OkHttpClient()
        val monaco = RoutingCatalog(http, BuildConfig.ROUTING_URL).fetch().first { it.id == "monaco" }
        val dir = File(context.cacheDir, "routing-test").apply { deleteRecursively() }
        val installer = RoutingAreaInstaller(http, dir)
        installer.install(monaco)
        val area = installer.installed().single()

        val stops = listOf(RouteStop(GeoPoint(43.7384, 7.4246)), RouteStop(GeoPoint(43.7311, 7.4197), "Port"))
        val request = ValhallaClient("http://unused", http).requestJson(stops, TravelMode.DRIVE, Units.METRIC)
        val routes = OnDeviceRouter(context, area.tilesPath, "monaco-test").use { ValhallaClient.parse(it.routeJson(request), TravelMode.DRIVE) }

        val main = routes.first()
        check(main.distanceMeters in 300.0..10_000.0) { "unexpected route length ${main.distanceMeters} m" }
        check(main.legs.single().maneuvers.size >= 2) { "route has no turn-by-turn steps" }
        dir.deleteRecursively()
    }
}
