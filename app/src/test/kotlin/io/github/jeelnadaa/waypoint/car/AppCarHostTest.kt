package io.github.jeelnadaa.waypoint.car

import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.PIXEL_8
import io.github.jeelnadaa.waypoint.TestWaypointApp
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Maneuver
import io.github.jeelnadaa.waypoint.core.model.Place
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteLeg
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.ui.MainViewModel
import io.github.jeelnadaa.waypoint.ui.MapMode
import io.github.jeelnadaa.waypoint.core.model.RouteStop
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** Android Auto and the phone share one trip, one world and one mute switch. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestWaypointApp::class, qualifiers = PIXEL_8, sdk = [35])
class AppCarHostTest {
    private val app = ApplicationProvider.getApplicationContext<TestWaypointApp>()
    private val host get() = app.carHost

    private fun waitFor(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!condition()) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(10)
            check(System.currentTimeMillis() < end) { "timed out" }
        }
    }

    private fun <T> ask(what: suspend () -> T): T {
        val answer = kotlinx.coroutines.CompletableDeferred<T>()
        app.graph.appScope.launch { answer.complete(what()) }
        waitFor { answer.isCompleted }
        return kotlinx.coroutines.runBlocking { answer.await() }
    }

    private fun phone(theme: String): MainViewModel {
        val vm = MainViewModel(app)
        waitFor { vm.state.value.ready }
        vm.selectWorld(theme, finish = true)
        waitFor { vm.state.value.theme?.id == theme }
        return vm
    }

    private val route = Route(
        listOf(RouteLeg(listOf(GeoPoint(37.0, -122.0), GeoPoint(37.01, -122.0)), 1100.0, 120.0,
            listOf(Maneuver(1, "Head north.", listOf("Grand Blvd"), 1100.0, 120.0, 0), Maneuver(4, "You have arrived.", emptyList(), 0.0, 0.0, 1)))),
        1100.0, 120.0, TravelMode.DRIVE,
    )

    @After fun tearDown() {
        app.graph.trips.end()
        app.graph.setMuted(false)
    }

    @Test fun carUsesTheWorldPickedOnThePhone() {
        phone("frontier")
        waitFor { host.world.value.id == "frontier" }
        assertThat(host.world.value.lexicon.other("saved_places")).isEqualTo("Hideouts")
        assertThat(host.world.value.styleUri).startsWith("asset://themes/frontier/")
    }

    @Test fun aTripStartedInTheCarShowsOnThePhoneAndEndsOnBoth() {
        val vm = phone("street")
        host.startTrip(route, Place("p", "Saloon", GeoPoint(37.01, -122.0)))
        waitFor { vm.state.value.mapMode is MapMode.Trip }
        waitFor { host.trip.value != null }
        assertThat(host.trip.value!!.destinationName).isEqualTo("Saloon")
        assertThat((vm.state.value.mapMode as MapMode.Trip).stops.last().place!!.name).isEqualTo("Saloon")

        vm.endTrip() // ending on the phone ends it in the car
        waitFor { host.trip.value == null }
        assertThat(vm.state.value.mapMode).isEqualTo(MapMode.Browse)
    }

    @Test fun endingInTheCarReturnsThePhoneToTheMap() {
        val vm = phone("street")
        host.startTrip(route, Place("p", "Saloon", GeoPoint(37.01, -122.0)))
        waitFor { vm.state.value.mapMode is MapMode.Trip }
        host.endTrip()
        waitFor { vm.state.value.mapMode == MapMode.Browse }
    }

    @Test fun muteIsShared() {
        val vm = phone("street")
        host.toggleMute()
        waitFor { vm.state.value.muted }
        vm.toggleMute()
        waitFor { !host.muted.value }
    }

    @Test fun aWorldPickedInTheCarChangesThePhoneToo() {
        val vm = phone("street")
        host.startTrip(route, Place("p", "Saloon", GeoPoint(37.01, -122.0)))
        waitFor { vm.state.value.mapMode is MapMode.Trip }
        assertThat(ask { host.worlds() }.filter { it.inUse }.map { it.id }).containsExactly("street")
        ask { host.chooseWorld("tactical") }
        waitFor { host.world.value.id == "tactical" && vm.state.value.theme?.id == "tactical" }
        assertThat(vm.state.value.mapMode).isInstanceOf(MapMode.Trip::class.java)
        assertThat(host.trip.value).isNotNull()
    }

    @Test fun voiceAndDayOrNightAreTheSameSettingsAsOnThePhone() {
        val vm = phone("street")
        assertThat(ask { host.voices() }.first { it.inUse }.id).isEmpty() // the world's own
        ask { host.chooseVoice("phone") }
        waitFor { vm.state.value.settings?.voiceFollowsTheme == false && vm.state.value.settings?.voiceId == "phone" }
        assertThat(ask { host.voices() }.single { it.inUse }.id).isEqualTo("phone")
        ask { host.chooseVoice("") }
        waitFor { vm.state.value.settings?.voiceFollowsTheme == true }
        ask { host.setAppearance(CarAppearance.NIGHT) }
        waitFor { vm.state.value.mapIsNight && host.appearance.value == CarAppearance.NIGHT }
        ask { host.setAppearance(CarAppearance.AUTO) }
    }

    @Test fun aTripThatWasCutShortIsOfferedInTheCarUntilItEnds() {
        phone("street")
        assertThat(ask { host.openTrip() }).isNull()
        app.graph.tripMemory.save(listOf(RouteStop(GeoPoint(37.01, -122.0), "Saloon")), TravelMode.DRIVE)
        assertThat(ask { host.openTrip() }).isEqualTo("Saloon")
        host.startTrip(route, Place("p", "Barber", GeoPoint(37.01, -122.0)))
        waitFor { host.trip.value != null }
        assertThat(ask { host.openTrip() }).isNull() // never while driving
        app.graph.tripMemory.clear()
    }

    @Test fun oneTapSearchesMeanWhatTheySay() {
        assertThat(host.quickSearches.map { it.label }).containsAtLeast("Fuel", "Parking", "Toilets")
        host.quickSearches.forEach { q ->
            assertThat(io.github.jeelnadaa.waypoint.core.search.PlaceCategory.parse(q.query)).isNotNull()
        }
    }
}
