package io.github.jeelnadaa.waypoint.car

import android.os.Looper
import androidx.car.app.OnDoneCallback
import androidx.car.app.model.Action
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.SearchTemplate
import androidx.car.app.navigation.model.Maneuver
import androidx.car.app.navigation.model.MapWithContentTemplate
import androidx.car.app.navigation.model.MessageInfo
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.navigation.model.RoutingInfo
import androidx.car.app.testing.TestCarContext
import androidx.car.app.testing.TestScreenManager
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.core.map.CameraRequest
import io.github.jeelnadaa.waypoint.core.map.FollowMode
import io.github.jeelnadaa.waypoint.core.model.SavedPlace
import io.github.jeelnadaa.waypoint.core.model.SavedPlaceKind
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class CarScreensTest {
    private val car = TestCarContext.createCarContext(ApplicationProvider.getApplicationContext())
    private val host = FakeCarHost()
    private val map = CarMapController()
    private val screens get() = car.getCarService(TestScreenManager::class.java)

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun click(action: Action) { action.onClickDelegate!!.sendClick(object : OnDoneCallback {}); idle() }
    private fun click(row: Row) { row.onClickDelegate!!.sendClick(object : OnDoneCallback {}); idle() }
    private fun titles(t: NavigationTemplate) = t.actionStrip!!.actions.map { it.title?.toString() }

    @Test fun browsingShowsSearchAndTheWorldsWordForSavedPlaces() {
        val t = CarHomeScreen(car, host, map).onGetTemplate() as NavigationTemplate
        assertThat(titles(t)).containsExactly("Search", "Hideouts").inOrder()
        assertThat(t.navigationInfo).isNull()
        assertThat(t.mapActionStrip!!.actions.first()).isEqualTo(Action.PAN)
    }

    @Test fun withoutLocationPermissionAsksToOpenThePhone() {
        host.locationOk = false
        val t = CarHomeScreen(car, host, map).onGetTemplate()
        assertThat(t).isInstanceOf(MessageTemplate::class.java)
        assertThat((t as MessageTemplate).message.toString()).contains("allow location")
    }

    @Test fun navigatingShowsTheNextTurnDistanceAndArrival() {
        host.trip.value = CarTrip(FakeCarHost.route(), "Saloon", FakeCarHost.guidance(240.0), rerouting = false, arrived = false)
        val t = CarHomeScreen(car, host, map).onGetTemplate() as NavigationTemplate
        val info = t.navigationInfo as RoutingInfo
        assertThat(info.currentStep!!.cue.toString()).isEqualTo("Turn left onto Main Street.")
        assertThat(info.currentStep!!.road.toString()).isEqualTo("Main Street")
        assertThat(info.currentStep!!.maneuver!!.type).isEqualTo(Maneuver.TYPE_TURN_NORMAL_LEFT)
        assertThat(info.currentStep!!.maneuver!!.icon).isNotNull()
        assertThat(info.currentDistance!!.displayDistance).isEqualTo(240.0)
        assertThat(t.destinationTravelEstimate!!.remainingTimeSeconds).isEqualTo(300)
        assertThat(titles(t)).contains("End")
    }

    @Test fun reroutingUsesTheWorldsWord() {
        host.trip.value = CarTrip(FakeCarHost.route(), "Saloon", FakeCarHost.guidance(), rerouting = true, arrived = false)
        val info = (CarHomeScreen(car, host, map).onGetTemplate() as NavigationTemplate).navigationInfo as MessageInfo
        assertThat(info.title.toString()).isEqualTo("Finding a new trail")
    }

    @Test fun arrivalUsesTheWorldsWordAndDoneEndsTheTrip() {
        host.trip.value = CarTrip(FakeCarHost.route(), "Saloon", FakeCarHost.guidance(0.0), rerouting = false, arrived = true)
        val t = CarHomeScreen(car, host, map).onGetTemplate() as NavigationTemplate
        val info = t.navigationInfo as MessageInfo
        assertThat(info.title.toString()).isEqualTo("Bounty claimed")
        assertThat(info.text.toString()).isEqualTo("Saloon")
        val done = t.actionStrip!!.actions.first { it.title?.toString() == "Done" }
        click(done)
        assertThat(host.ended).isEqualTo(1)
    }

    @Test fun muteButtonTogglesTheSharedMute() {
        host.trip.value = CarTrip(FakeCarHost.route(), "Saloon", FakeCarHost.guidance(), rerouting = false, arrived = false)
        val t = CarHomeScreen(car, host, map).onGetTemplate() as NavigationTemplate
        // Action 0 is Add Stop (search icon), Action 1 is Mute.
        click(t.actionStrip!!.actions[1])
        assertThat(host.muted.value).isTrue()
    }

    @Test fun addStopSearchCallsHostAddStop() {
        val screen = CarSearchScreen(car, host, map, forStop = true)
        assertThat((screen.onGetTemplate() as SearchTemplate).searchHint.toString()).isEqualTo("Stop")
        screen.search("saloon", debounceMs = 0)
        idle()
        val rows = (screen.onGetTemplate() as SearchTemplate).itemList!!.items.map { it as Row }
        click(rows.first())
        assertThat(host.addedStops).containsExactly(host.results.first())
    }

    @Test fun navigateIntentOpensPreviewForCoordsAndSearchForQuery() {
        val session = WaypointCarSession(host)
        val field = androidx.car.app.Session::class.java.getDeclaredField("mCarContext")
        field.isAccessible = true
        field.set(session, car)

        val pointIntent = android.content.Intent(androidx.car.app.CarContext.ACTION_NAVIGATE, android.net.Uri.parse("geo:0,0?q=28.61,77.21(India+Gate)"))
        assertThat(session.navigateScreenFor(pointIntent)).isInstanceOf(CarRoutePreviewScreen::class.java)

        val queryIntent = android.content.Intent(androidx.car.app.CarContext.ACTION_NAVIGATE, android.net.Uri.parse("google.navigation:q=Saloon"))
        assertThat(session.navigateScreenFor(queryIntent)).isInstanceOf(CarSearchScreen::class.java)
    }

    @Test fun aRoundaboutStepCarriesItsExitNumber() {
        val roundabout = FakeCarHost.left.copy(type = 26, roundaboutExit = 3)
        val step = CarTemplates.step(car, io.github.jeelnadaa.waypoint.core.nav.UpcomingManeuver(roundabout, 200.0), drivesOnLeft = true)
        assertThat(step.maneuver!!.roundaboutExitNumber).isEqualTo(3)
    }

    @Test fun stepIncludesLaneGuidanceWhenAvailable() {
        val lanes = listOf(
            io.github.jeelnadaa.waypoint.core.model.LaneInfo(listOf(io.github.jeelnadaa.waypoint.core.model.LaneDirection.LEFT), active = true),
            io.github.jeelnadaa.waypoint.core.model.LaneInfo(listOf(io.github.jeelnadaa.waypoint.core.model.LaneDirection.THROUGH), active = false),
        )
        val step = CarTemplates.step(car, io.github.jeelnadaa.waypoint.core.nav.UpcomingManeuver(FakeCarHost.left, 200.0), lanes)
        assertThat(step.lanes).hasSize(2)
        assertThat(step.lanesImage).isNotNull()
    }

    @Test fun searchShowsResultsAndOpensARoutePreview() {
        val screen = CarSearchScreen(car, host, map)
        val empty = screen.onGetTemplate() as SearchTemplate
        assertThat(empty.searchHint.toString()).isEqualTo("Search the frontier")
        screen.search("saloon", debounceMs = 0)
        idle()
        assertThat(host.searches).containsExactly("saloon")
        val rows = (screen.onGetTemplate() as SearchTemplate).itemList!!.items.map { it as Row }
        assertThat(rows.map { it.title.toString() }).containsExactly("Saloon")
        assertThat(rows.first().texts.first().toString()).contains("Main Street")
        click(rows.first())
        assertThat(screens.screensPushed.last()).isInstanceOf(CarRoutePreviewScreen::class.java)
    }

    @Test fun routePreviewListsRoutesAndStartsTheTrip() {
        val dest = host.results.first()
        val screen = CarRoutePreviewScreen(car, host, map, dest)
        idle()
        assertThat(map.preview.value).hasSize(1)
        val list = (screen.onGetTemplate() as MapWithContentTemplate).contentTemplate as ListTemplate
        assertThat(list.header!!.title.toString()).isEqualTo("Saloon")
        val row = list.singleList!!.items.first() as Row
        assertThat(row.title.toString()).isEqualTo("5 min · 3.0 km")
        assertThat(row.actions.first().title.toString()).isEqualTo("Ride")
        screen.start(0)
        assertThat(host.started!!.second).isEqualTo(dest)
        assertThat(map.preview.value).isEmpty()
    }

    @Test fun routeFailureSaysSo() {
        host.routes = emptyList()
        val screen = CarRoutePreviewScreen(car, host, map, host.results.first())
        idle()
        val list = (screen.onGetTemplate() as MapWithContentTemplate).contentTemplate as ListTemplate
        assertThat(list.singleList!!.items).isEmpty()
        assertThat(list.singleList!!.noItemsMessage.toString()).isEqualTo("Couldn't get a route")
    }

    @Test fun savedPlacesUseTheWorldsWordsAndHomeComesFirst() {
        host.saved.value = listOf(
            SavedPlace("b", "Barber", GeoPoint(37.02, -122.0), SavedPlaceKind.CUSTOM, "Elm St"),
            SavedPlace("h", "My house", GeoPoint(37.03, -122.0), SavedPlaceKind.HOME),
        )
        val list = (CarSavedScreen(car, host, map).onGetTemplate() as MapWithContentTemplate).contentTemplate as ListTemplate
        assertThat(list.header!!.title.toString()).isEqualTo("Hideouts")
        val rows = list.singleList!!.items.map { it as Row }
        assertThat(rows.map { it.title.toString() }).containsExactly("Home", "Barber").inOrder()
        click(rows.last())
        assertThat(screens.screensPushed.last()).isInstanceOf(CarRoutePreviewScreen::class.java)
    }

    @Test fun mapGesturesPanZoomAndRecenter() {
        map.panBy(10f, 5f)
        assertThat(map.follow.value).isEqualTo(FollowMode.NONE)
        assertThat(map.camera.value).isInstanceOf(CameraRequest.PanBy::class.java)
        map.scale(2f)
        assertThat((map.camera.value as CameraRequest.ZoomBy).delta).isWithin(1e-9).of(1.0)
        map.recenter(headingUp = true)
        assertThat(map.follow.value).isEqualTo(FollowMode.HEADING_UP)
        map.setVisibleArea(left = 320, top = 0, right = 1600, bottom = 720, width = 1600, height = 800, dpi = 320)
        assertThat(map.padding.value.calculateTopPadding().value).isEqualTo(0f)
        assertThat(map.padding.value.calculateBottomPadding().value).isEqualTo(40f)
    }
}
