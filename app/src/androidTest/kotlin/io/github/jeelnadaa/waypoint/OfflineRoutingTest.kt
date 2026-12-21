package io.github.jeelnadaa.waypoint

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.RouteStop
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.core.nav.ValhallaClient
import io.github.jeelnadaa.waypoint.core.routing.OnDeviceRouter
import okhttp3.OkHttpClient
import org.junit.Assume
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The native Valhalla engine routes on a real Android system over published tiles (SPEC.md §7.2).
 * The emulator has no internet: CI fetches and verifies the Monaco test region's tiles into the test APK
 * first (tools/routing/fetch_test_tiles.py). Download and verification are covered by :core:routing unit tests.
 */
@RunWith(AndroidJUnit4::class)
class OfflineRoutingTest {
    @Test fun routesMonacoWithTheEngineOnTheDevice() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val testAssets = instrumentation.context.assets
        val present = ASSET in testAssets.list("").orEmpty()
        // CI passes requireRoutingTiles=true: there a missing tile file is a failure, not a skip.
        check(present || InstrumentationRegistry.getArguments().getString("requireRoutingTiles") != "true") { "test tiles missing from the test APK" }
        Assume.assumeTrue("run tools/routing/fetch_test_tiles.py first", present)
        val context = instrumentation.targetContext
        val tiles = File(context.cacheDir, "routing-test/tiles.tar").apply { parentFile!!.mkdirs() }
        testAssets.open(ASSET).use { input -> tiles.outputStream().use { input.copyTo(it) } }

        val stops = listOf(RouteStop(GeoPoint(43.7384, 7.4246)), RouteStop(GeoPoint(43.7311, 7.4197), "Port"))
        val request = ValhallaClient("http://unused", OkHttpClient()).requestJson(stops, TravelMode.DRIVE, Units.METRIC)
        val routes = OnDeviceRouter(context, tiles.absolutePath, "monaco-test").use { ValhallaClient.parse(it.routeJson(request), TravelMode.DRIVE) }

        val main = routes.first()
        check(main.distanceMeters in 300.0..10_000.0) { "unexpected route length ${main.distanceMeters} m" }
        check(main.legs.single().maneuvers.size >= 2) { "route has no turn-by-turn steps" }
        tiles.parentFile!!.deleteRecursively()
    }

    private companion object {
        const val ASSET = "routing-monaco.tar"
    }
}
