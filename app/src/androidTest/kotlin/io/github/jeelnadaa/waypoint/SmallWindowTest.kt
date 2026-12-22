package io.github.jeelnadaa.waypoint

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.UiDevice
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Maneuver
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteLeg
import io.github.jeelnadaa.waypoint.core.model.RouteStop
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.ui.MainViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assume
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Leaving the app during a trip keeps the next turn on screen, and coming back shows the whole trip again. */
@RunWith(AndroidJUnit4::class)
class SmallWindowTest {
    @get:Rule
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.POST_NOTIFICATIONS,
    )

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as WaypointApp

    private fun until(what: String, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 30_000
        while (true) {
            var ok = false
            instrumentation.runOnMainSync { ok = condition() }
            if (ok) return
            if (SystemClock.uptimeMillis() > end) throw AssertionError("timed out: $what")
            Thread.sleep(200)
        }
    }

    @Test fun theTripFloatsOverOtherAppsAndComesBack() {
        Assume.assumeTrue(app.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE))
        val a = GeoPoint(28.6129, 77.2275)
        val b = GeoPoint(28.6229, 77.2275)
        val c = GeoPoint(28.6229, 77.2175)
        fun turn(type: Int, at: Int, street: String) = Maneuver(type, "", listOf(street), 0.0, 0.0, at)
        val route = Route(listOf(RouteLeg(listOf(a, b, c), 2090.0, 300.0, listOf(turn(1, 0, "Man Singh Road"), turn(15, 1, "Ashoka Road"), turn(4, 2, "")))), 2090.0, 300.0, TravelMode.DRIVE)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var vm: MainViewModel
            lateinit var activity: MainActivity
            scenario.onActivity { activity = it; vm = ViewModelProvider(it)[MainViewModel::class.java] }
            until("the app is ready") { vm.state.value.ready && vm.state.value.settings != null }
            instrumentation.runOnMainSync { vm.selectWorld("street", finish = true) }
            runBlocking { app.graph.trips.start(route, listOf(RouteStop(a), RouteStop(c, "Jantar Mantar")), TravelMode.DRIVE) }
            until("the trip") { vm.state.value.nav != null }
            instrumentation.runOnMainSync { app.graph.navigation.onFix(io.github.jeelnadaa.waypoint.core.location.LocationFix(GeoPoint(28.6160, 77.2275), 5f, 0.0, 10.0, 0.0, 1)) }
            until("guidance") { vm.state.value.nav?.guidance?.next != null }
            Thread.sleep(1_500)
            UiDevice.getInstance(instrumentation).pressHome()
            until("the small window") { activity.isInPictureInPictureMode && vm.state.value.floating }
            Thread.sleep(4_000)
            Shots.take("small_window")
            app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            until("the whole screen again") { !activity.isInPictureInPictureMode && !vm.state.value.floating }
            check(vm.state.value.nav != null) { "the trip ended with the small window" }
            instrumentation.runOnMainSync { vm.endTrip() }
        }
    }
}
