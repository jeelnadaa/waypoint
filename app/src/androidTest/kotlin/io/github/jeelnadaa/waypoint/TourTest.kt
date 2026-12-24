package io.github.jeelnadaa.waypoint

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.graphics.Rect
import android.location.Location
import android.media.ImageReader
import android.os.SystemClock
import androidx.car.app.SurfaceContainer
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.UiDevice
import com.google.android.gms.location.LocationServices
import com.google.android.gms.tasks.Tasks
import io.github.jeelnadaa.waypoint.car.CarMapController
import io.github.jeelnadaa.waypoint.car.CarMapSurface
import io.github.jeelnadaa.waypoint.core.map.OfflineMaps
import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.ui.MainViewModel
import io.github.jeelnadaa.waypoint.ui.MapMode
import io.github.jeelnadaa.waypoint.ui.Screen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The whole app against the real services: find a place, plan, drive with simulated GPS, change world on the way. */
@RunWith(AndroidJUnit4::class)
class TourTest {
    @get:Rule(order = 0)
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.POST_NOTIFICATIONS,
    )

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    private val vm by lazy { ViewModelProvider(compose.activity)[MainViewModel::class.java] }
    private val state get() = vm.state.value
    private val gps by lazy { LocationServices.getFusedLocationProviderClient(compose.activity) }

    private fun until(what: String, seconds: Long = 40, condition: () -> Boolean) {
        try {
            compose.waitUntil(seconds * 1000) { condition() }
        } catch (e: androidx.compose.ui.test.ComposeTimeoutException) {
            throw AssertionError("timed out: $what (screen ${state.screen}, map ${state.mapMode::class.simpleName}, message ${state.message})", e)
        }
    }

    /** Lets the app run for a moment; the screen is redrawn only while the test waits like this. */
    private fun run(millis: Long) {
        val end = SystemClock.uptimeMillis() + millis
        compose.waitUntil(millis + 20_000) { SystemClock.uptimeMillis() >= end }
    }

    private fun shot(name: String) {
        run(1_200)
        Shots.awaitMap({ compose.activity.window.decorView }, 12)
        Shots.take("tour_$name")
    }

    private fun stand(at: GeoPoint, bearing: Double = 0.0, speed: Double = 0.0) {
        val fix = Location("fused").apply {
            latitude = at.lat; longitude = at.lon; accuracy = 4f
            this.bearing = bearing.toFloat(); this.speed = speed.toFloat()
            bearingAccuracyDegrees = 5f; speedAccuracyMetersPerSecond = 0.5f
            time = System.currentTimeMillis(); elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        }
        Tasks.await(gps.setMockLocation(fix))
    }

    @Test fun findPlanDriveAndChangeWorldOnTheWay() {
        Shots.needInternet()
        Shots.shell("appops set ${compose.activity.packageName} android:mock_location allow")
        Tasks.await(gps.setMockMode(true))
        val start = GeoPoint(28.6315, 77.2167) // Connaught Place
        stand(start)

        until("the app is ready") { state.ready && state.settings != null }
        vm.selectWorld("street", finish = true)
        vm.onLocationPermission(true)
        until("position on the map") { stand(start); vm.player.value?.fix?.point?.let { Geo.distance(it, start) < 50 } == true }
        until("the app counts as online") { state.online }
        until("the map opens where the player is") { state.visibleArea?.let { Geo.distance(it.center, start) < 1_500 && it.zoom > 14 } == true }
        shot("1_home")

        vm.open(Screen.Search(io.github.jeelnadaa.waypoint.ui.SearchTarget.DESTINATION))
        compose.waitUntil(5_000) { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        shot("2_search")
        // Everyday words: every fuel station around, on the map, directions in one tap.
        compose.onNode(hasSetTextAction()).performTextInput("fuel station near me")
        compose.waitUntil(75_000) { compose.onAllNodesWithText("Show all on the map").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Show all on the map").performClick()
        until("fuel stations on the map") { (state.mapMode as? MapMode.Results)?.places.orEmpty().size > 1 }
        run(3_000) // opening hours arrive
        shot("2b_fuel")
        vm.back()
        vm.open(Screen.Search(io.github.jeelnadaa.waypoint.ui.SearchTarget.DESTINATION))
        compose.waitUntil(5_000) { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasSetTextAction()).performTextInput("india gate")
        try {
            compose.waitUntil(60_000) { compose.onAllNodesWithText("India Gate").fetchSemanticsNodes().isNotEmpty() }
        } catch (e: androidx.compose.ui.test.ComposeTimeoutException) {
            shot("3_nothing_found") // shows whether the server or the app is to blame
            throw e
        }
        shot("3_results")
        compose.onAllNodesWithText("India Gate")[0].performClick()
        until("the place page") { state.mapMode is MapMode.PlaceSelected }
        run(4_000) // address and opening hours arrive
        shot("4_place")

        compose.onNodeWithText("SET THE DROP").performClick()
        until("routes") { (state.mapMode as? MapMode.Planning)?.routes?.isNotEmpty() == true }
        shot("5_plan")
        val planned = (state.mapMode as MapMode.Planning).routes.first()
        check(planned.distanceMeters in 1_500.0..8_000.0) { "route is ${planned.distanceMeters} m" }
        compose.onNodeWithText("LET'S ROLL").performClick()
        until("the trip") { state.nav != null }

        // Drive the route: one fix a second at 40 km/h.
        val points = planned.points
        fun drive(from: Double, to: Double) {
            var at = from
            while (at < to) {
                val (p, bearing) = along(points, at)
                stand(p, bearing, 11.0)
                run(500)
                at += 11.0
            }
            // The car stops. One that only falls silent is taken to drive on for a while (BlindDrive).
            val (p, bearing) = along(points, at - 11.0)
            stand(p, bearing, 0.0)
            run(500)
        }
        drive(0.0, 330.0)
        until("guidance") { state.nav?.guidance?.next != null }
        shot("6_drive")
        check(state.nav!!.guidance!!.distanceRemaining < planned.distanceMeters - 150) { "no progress: ${state.nav!!.guidance!!.distanceRemaining}" }

        vm.open(Screen.Search(io.github.jeelnadaa.waypoint.ui.SearchTarget.STOP, "atm"))
        run(8_000) // what lies on the way; the online service may have little there
        shot("6b_on_the_way")
        vm.open(Screen.Map)

        compose.onNodeWithContentDescription("World, voice and map").performClick()
        until("the quick sheet") { state.quickOpen }
        shot("7_quick")
        compose.onNodeWithText("Tactical Ops").performClick()
        until("the new world") { state.theme?.id == "tactical" }
        vm.showQuick(false)
        drive(330.0, 600.0)
        check(state.nav != null) { "the trip ended with the world change" }
        shot("8_drive_tactical")
        vm.selectWorld("frontier", finish = false)
        vm.setMapAppearance(io.github.jeelnadaa.waypoint.core.data.MapAppearance.NIGHT)
        drive(600.0, 800.0)
        shot("9_drive_frontier_night")

        // A world that is not on the phone: downloaded and put on in the middle of the trip, with its own voice.
        vm.setMapAppearance(io.github.jeelnadaa.waypoint.core.data.MapAppearance.AUTO)
        vm.showQuick(true)
        val theme = io.github.jeelnadaa.waypoint.core.packs.PackKind.THEME
        val voice = io.github.jeelnadaa.waypoint.core.packs.PackKind.VOICE
        until("the list of worlds") { state.packs.find(theme, "neon") != null }
        shot("10_quick_more_worlds")
        if (state.packs.find(theme, "neon")?.installed != true) vm.getAndUse(state.packs.find(theme, "neon")!!) else vm.selectWorld("neon", finish = false)
        until("the downloaded world is on", 90) { state.theme?.id == "neon" }
        until("its voice is here", 120) { state.packs.find(voice, "netrunner")?.installed == true }
        vm.showQuick(false)
        drive(800.0, 950.0)
        check(state.nav != null) { "the trip ended with the download" }
        shot("11_drive_neon")
        vm.showStops(true)
        shot("12_stops")
        vm.showStops(false)
        theCarShowsTheSameTrip { drive(it, it + 60.0) }
        theTripFloatsOverOtherApps { drive(1_010.0, 1_110.0) }
        check(state.nav != null) { "the trip ended with the small window" }

        vm.endTrip()
        until("the end of the trip") { state.nav == null }
        vm.setMapAppearance(io.github.jeelnadaa.waypoint.core.data.MapAppearance.AUTO)
        Tasks.await(gps.setMockMode(false))
    }

    /** Android Auto's map on a screen of a car's size, while the phone navigates. The cards are the car's own and not in the picture. */
    private fun theCarShowsTheSameTrip(drive: (Double) -> Unit) {
        val host = (compose.activity.application as WaypointApp).carHost
        val map = CarMapController().apply { recenter(headingUp = true) }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        // Size, dpi and free part (left: the turn card, right: the map's buttons) of real car screens.
        val screens = listOf(
            "7_inch" to Triple(800 to 480, 160, Rect(330, 0, 730, 480)), // most 7-inch screens
            "720p" to Triple(1280 to 720, 160, Rect(460, 0, 1200, 720)),
            "wide" to Triple(1920 to 720, 160, Rect(620, 0, 1830, 720)),
        )
        var at = 900.0
        for ((name, spec) in screens) {
            val (size, dpi, free) = spec
            val reader = ImageReader.newInstance(size.first, size.second, PixelFormat.RGBA_8888, 3)
            val screen = CarMapSurface(compose.activity, host, map)
            instrumentation.runOnMainSync {
                screen.onSurfaceAvailable(SurfaceContainer(reader.surface, size.first, size.second, dpi))
                screen.onVisibleAreaChanged(free)
            }
            run(8_000)
            at += 20
            drive(at)
            picture("tour_15_car_$name", reader)
            if (name == "720p") {
                instrumentation.runOnMainSync { map.zoomBy(-2.5) }
                picture("tour_16_car_zoomed_out", reader, moved = true)
                instrumentation.runOnMainSync { map.recenter(headingUp = true) }
            }
            instrumentation.runOnMainSync { screen.release() }
            reader.close()
        }
        check(state.nav != null) { "the trip ended with the car's screen" }
    }

    /** The emulator can stall for seconds: waits until the car's screen has something new and a whole map on it. */
    private fun picture(name: String, reader: ImageReader, moved: Boolean = false) {
        val seen = mutableListOf<Int>()
        var gone = 0
        repeat(40) {
            run(3_000)
            val now = Shots.save(name, reader)
            val full = seen.maxOrNull() ?: 0
            if (now != null) seen += now
            // A map that was there and is gone would be an empty screen in the car. (Zoomed out, the streets first have to load.)
            // Here a single frame without streets can come while the map starts (e.g. [10, 0, 77]), most likely because this
            // test's clock holds the app's layers back: on the real clock it never does (CarMapOpensTest). So it has to stay
            // away to count, and it has to come back.
            if (!moved && now != null && full >= 30 && now < full / 2) {
                gone++
                Shots.keep(name, "${name}_gone_$gone")
                android.util.Log.w("Tour", "$name lost its streets: $seen")
                check(gone < 5) { "the car's map went empty: $name $seen" }
            } else if (now != null) gone = 0
            // Streets arrive after houses, and slowly here: only a picture that has stopped growing is the whole map.
            if (gone == 0 && full >= 30 && (now == null || now in full / 2..full + 2)) {
                android.util.Log.i("Tour", "$name $seen")
                return
            }
        }
        check(false) { "the car's map stays empty: $name $seen" }
    }

    /** Leaving the app keeps the next turn on screen; coming back shows the whole trip again. */
    private fun theTripFloatsOverOtherApps(drive: () -> Unit) {
        val activity = compose.activity
        if (!activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
        val sharp = Shots.sharpnessOfTheMap()
        UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).pressHome()
        until("the small window") { activity.isInPictureInPictureMode && state.floating }
        val before = state.nav!!.guidance!!.distanceRemaining
        drive()
        run(3_000)
        Shots.take("tour_13_small_window")
        val g = state.nav!!.guidance!!
        check(!g.arrived && g.next != null && g.distanceRemaining < before) { "the small window stands still: ${g.distanceRemaining} of $before" }
        // The same intent the test began with, or it would not see the app close at the end. Not its flags: they start the app anew.
        activity.startActivity(Intent(activity.intent).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        until("the whole screen again") { !activity.isInPictureInPictureMode && !state.floating && activity.lifecycle.currentState == Lifecycle.State.RESUMED }
        shot("14_back_from_small_window")
        var tries = 0
        while (Shots.coloursOnTheMap() < 40) {
            check(++tries < 12) { "the map stays empty after the small window" }
            run(3_000)
            shot("14_back_from_small_window")
        }
        // A map that kept the small window's size is stretched over the screen: everything large and soft. It takes some
        // frames to grow, and an emulator may draw only two a second.
        val since = SystemClock.uptimeMillis()
        var now = Shots.sharpnessOfTheMap()
        while (now <= sharp * 0.7 && SystemClock.uptimeMillis() - since < 10_000) { run(300); now = Shots.sharpnessOfTheMap() }
        check(now > sharp * 0.7) { "the map is blurred after the small window: $now, before $sharp" }
    }

    /** "Download this area" finishes: a small box, all shared tiles and fonts. */
    @Test fun anAreaDownloadsCompletely() {
        Shots.needInternet()
        val maps = OfflineMaps(compose.activity, BuildConfig.OFFLINE_STYLE_URL)
        runBlocking {
            val id = maps.download("Test", 28.612, 77.215, 28.622, 77.225, 1f)
            val done = withTimeout(240_000) { maps.progress(id).first { it.complete } }
            check(done.bytes > 500_000) { "only ${done.bytes} bytes" }
            // The update button: everything is fetched anew, as a new area under the old name.
            val again = maps.again(id)
            val fresh = withTimeout(240_000) { maps.progress(again).first { it.complete } }
            check(fresh.bytes > 500_000 && fresh.name == "Test") { "again: $fresh" }
            check(maps.list().none { it.id == id }) { "the old one is still there" }
            maps.delete(again)
        }
    }

    private fun along(points: List<GeoPoint>, meters: Double): Pair<GeoPoint, Double> {
        var left = meters
        for ((a, b) in points.zipWithNext()) {
            val d = Geo.distance(a, b)
            if (left <= d && d > 0) return GeoPoint(a.lat + (b.lat - a.lat) * left / d, a.lon + (b.lon - a.lon) * left / d) to Geo.bearing(a, b)
            left -= d
        }
        return points.last() to 0.0
    }
}
