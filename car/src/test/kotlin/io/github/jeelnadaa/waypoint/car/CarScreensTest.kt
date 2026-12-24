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
import io.github.jeelnadaa.waypoint.core.map.MarkerKind
import io.github.jeelnadaa.waypoint.core.model.Place
import io.github.jeelnadaa.waypoint.core.model.RouteStop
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
        assertThat(titles(t)).containsExactly("Search", "Hideouts", null).inOrder() // the last one is the menu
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
        assertThat(row.image).isNotNull()
        screen.start(0)
        assertThat(host.started!!.second).isEqualTo(dest)
        assertThat(map.preview.value).isEmpty()
    }

    @Test fun tappingARouteShowsItAndItsButtonStartsIt() {
        host.world.value = world("cut", 0xFF0B120E, 0xFFFFB020)
        host.routes = listOf(FakeCarHost.route(), FakeCarHost.route().copy(distanceMeters = 4200.0, durationSeconds = 420.0))
        val screen = CarRoutePreviewScreen(car, host, map, host.results.first()).also { idle() }
        click(rows(screen)[1])
        assertThat(map.selected.value).isEqualTo(1)
        assertThat(host.started).isNull()
        assertThat(rows(screen).map { it.actions.first().flags and Action.FLAG_PRIMARY != 0 }).containsExactly(false, true).inOrder()
        click(rows(screen)[1].actions.first())
        assertThat(host.started!!.first.distanceMeters).isEqualTo(4200.0)
        assertThat(map.selected.value).isEqualTo(0)
    }

    @Test fun aNewFreePartOfTheScreenShowsTheRoutesAgainUntilTheDriverMovesTheMap() {
        map.showPreview(listOf(FakeCarHost.route()), saloon.point)
        val first = map.camera.value!!
        map.setVisibleArea(left = 700, top = 0, right = 1280, bottom = 720, width = 1280, height = 720, dpi = 160)
        assertThat(map.camera.value).isInstanceOf(CameraRequest.Fit::class.java)
        assertThat(map.camera.value!!.token).isGreaterThan(first.token)
        map.panBy(10f, 0f)
        map.setVisibleArea(left = 0, top = 0, right = 1280, bottom = 720, width = 1280, height = 720, dpi = 160)
        assertThat(map.camera.value).isInstanceOf(CameraRequest.PanBy::class.java)
    }

    @Test fun whileDrivingOneButtonShowsEveryWayAndTheMapComesBack() {
        host.trip.value = trip(saloon).copy(alternatives = listOf(FakeCarHost.route()), alternativeDeltas = listOf(240.0))
        val home = CarHomeScreen(car, host, map).also { idle() }
        map.recenter(headingUp = true)
        click((home.onGetTemplate() as NavigationTemplate).mapActionStrip!!.actions[1])
        assertThat(screens.screensPushed.last()).isInstanceOf(CarWaysScreen::class.java)
        assertThat(map.follow.value).isEqualTo(FollowMode.NONE)
        assertThat(map.camera.value).isInstanceOf(CameraRequest.Fit::class.java)
        // With the map moved, the same button recentres.
        click((home.onGetTemplate() as NavigationTemplate).mapActionStrip!!.actions[1])
        assertThat(map.follow.value).isEqualTo(FollowMode.HEADING_UP)
        map.showWays(FakeCarHost.route().points)
        map.hideWays()
        assertThat(map.follow.value).isEqualTo(FollowMode.HEADING_UP)
    }

    private fun world(corners: String, surface: Long, accent: Long) = CarWorld(corners, "x", io.github.jeelnadaa.waypoint.core.map.MapOverlayColors(
        accent.toInt(), 0xFF000000.toInt(), 0xFF888888.toInt(), 0, 0, null, surface = surface.toInt(), accent = accent.toInt(), corners = corners), host.lexicon)

    @Test fun buttonsLookLikeTheirWorld() {
        val a = CarIcons.panel(car, world("pixel", 0xFF14122B, 0xFFFFCC00), R.drawable.ic_car_search)
        val b = CarIcons.panel(car, world("cut", 0xFF0B120E, 0xFFFFB020), R.drawable.ic_car_search)
        assertThat(a.icon!!.type).isEqualTo(android.graphics.drawable.Icon.TYPE_BITMAP)
        assertThat(a.tint).isNull() // the car must not paint over it
        assertThat(a.icon!!.bitmap).isNotSameInstanceAs(b.icon!!.bitmap)
        host.world.value = world("pixel", 0xFF14122B, 0xFFFFCC00)
        val search = (CarHomeScreen(car, host, map).onGetTemplate() as NavigationTemplate).actionStrip!!.actions.first()
        assertThat(search.backgroundColor!!.color).isEqualTo(0xFFFFCC00.toInt())
    }

    @Test fun theWrongSideOfTheRoadIsSaidOnce() {
        host.trip.value = trip(saloon)
        val controller = androidx.car.app.testing.ScreenController(CarHomeScreen(car, host, map))
        controller.moveToState(androidx.lifecycle.Lifecycle.State.STARTED)
        idle()
        repeat(3) { host.trip.value = trip(saloon, guidance = FakeCarHost.guidance(240.0 - it * 20)).copy(wrongSide = true); idle() }
        val said = car.getCarService(androidx.car.app.testing.TestAppManager::class.java).toastsShown.map { it.toString() }
        assertThat(said.single()).contains("wrong side")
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

    // --- the car has what the phone has ---

    private fun rows(screen: androidx.car.app.Screen): List<Row> =
        ((screen.onGetTemplate() as MapWithContentTemplate).contentTemplate as ListTemplate).singleList!!.items.map { it as Row }
    private fun names(screen: androidx.car.app.Screen) = rows(screen).map { it.title.toString() }
    private fun open(screen: androidx.car.app.Screen, row: String): androidx.car.app.Screen {
        click(rows(screen).first { it.title.toString() == row })
        return screens.screensPushed.last()
    }
    private val station = RouteStop(GeoPoint(37.005, -122.0), "Station")
    private val bank = RouteStop(GeoPoint(37.007, -122.0), "Bank")
    private val saloon = RouteStop(GeoPoint(37.01, -122.0), "Saloon")
    private fun trip(vararg stops: RouteStop, guidance: io.github.jeelnadaa.waypoint.core.nav.GuidanceState? = FakeCarHost.guidance()) = CarTrip(
        FakeCarHost.route(), stops.last().name, guidance, rerouting = false, arrived = false,
        nextStopName = stops.first().name.takeIf { stops.size > 1 }, hasNextStop = stops.size > 1, stops = stops.toList(),
    )

    @Test fun onTheLastStretchTheStopIsWhatComesNext() {
        host.trip.value = trip(station, saloon, guidance = FakeCarHost.guidance().copy(next = null, nextStopDistanceRemaining = 420.0, nextStopSecondsRemaining = 40.0))
        val t = CarHomeScreen(car, host, map).onGetTemplate() as NavigationTemplate
        val info = t.navigationInfo as RoutingInfo
        assertThat(info.isLoading).isFalse()
        assertThat(info.currentStep!!.cue.toString()).isEqualTo("Station")
        assertThat(info.currentStep!!.maneuver!!.type).isEqualTo(Maneuver.TYPE_DESTINATION)
        assertThat(info.currentDistance!!.displayDistance).isEqualTo(420.0)
        assertThat(t.destinationTravelEstimate!!.remainingTimeSeconds).isEqualTo(40)
        assertThat(t.destinationTravelEstimate!!.tripText.toString()).isEqualTo("Station")
    }

    @Test fun theTurnAfterTheNextOneIsShownToo() {
        val right = FakeCarHost.left.copy(type = 10, instruction = "Turn right onto Elm Street.", streetNames = listOf("Elm Street"), beginShapeIndex = 2)
        host.trip.value = trip(saloon, guidance = FakeCarHost.guidance().copy(then = right))
        val info = (CarHomeScreen(car, host, map).onGetTemplate() as NavigationTemplate).navigationInfo as RoutingInfo
        assertThat(info.nextStep!!.cue.toString()).isEqualTo("Turn right onto Elm Street.")
        assertThat(info.nextStep!!.maneuver!!.type).isEqualTo(Maneuver.TYPE_TURN_NORMAL_RIGHT)
    }

    @Test fun aTripHasFourButtonsAndTheThirdIsTheMenu() {
        host.trip.value = trip(saloon)
        val t = CarHomeScreen(car, host, map).onGetTemplate() as NavigationTemplate
        assertThat(titles(t)).containsExactly(null, null, null, "End").inOrder()
        click(t.actionStrip!!.actions[2])
        assertThat(screens.screensPushed.last()).isInstanceOf(CarMenuScreen::class.java)
    }

    @Test fun theMenuOffersOnlyWhatThereIs() {
        val browsing = CarMenuScreen(car, host, map).also { idle() }
        assertThat(names(browsing)).containsExactly("World", "Voice", "Map").inOrder()
        assertThat(rows(browsing).map { it.texts.first().toString() }).containsExactly("FRONTIER", "World's own", "Day and night by the sun").inOrder()

        host.trip.value = trip(station, saloon).copy(alternatives = listOf(FakeCarHost.route()), alternativeDeltas = listOf(-240.0))
        val driving = CarMenuScreen(car, host, map).also { idle() }
        assertThat(names(driving)).containsExactly("Still ahead", "Other ways", "World", "Voice", "Map").inOrder()
        assertThat(rows(driving)[0].texts.first().toString()).isEqualTo("Station, Saloon")
        assertThat(rows(driving)[1].texts.first().toString()).isEqualTo("4 min faster")
    }

    @Test fun worldVoiceAndDayOrNightChangeInTheMiddleOfATrip() {
        host.trip.value = trip(saloon)
        val menu = CarMenuScreen(car, host, map).also { idle() }
        val worlds = open(menu, "World").also { idle() }
        assertThat(names(worlds).first()).isEqualTo("FRONTIER")
        assertThat(rows(worlds).first().texts.first().toString()).isEqualTo("In use")
        click(rows(worlds).first { it.title.toString() == "TACTICAL" })
        assertThat(host.worldId).isEqualTo("tactical")
        click(rows(open(menu, "Voice").also { idle() }).last())
        assertThat(host.voiceId).isEqualTo("sage")
        click(rows(open(menu, "Map").also { idle() }).last())
        assertThat(host.appearance.value).isEqualTo(CarAppearance.NIGHT)
        assertThat(host.trip.value).isNotNull()
        assertThat(host.ended).isEqualTo(0)
    }

    @Test fun trafficAndSatelliteAreSwitchedInTheCar() {
        host.layers.value = CarLayers(traffic = true, satellite = false)
        val menu = CarMenuScreen(car, host, map).also { idle() }
        fun texts() = rows(menu).associate { it.title.toString() to it.texts.firstOrNull()?.toString() }
        assertThat(texts()).containsAtLeast("Traffic", "On", "Satellite", "Off")
        click(rows(menu).first { it.title.toString() == "Traffic" }).also { idle() }
        click(rows(menu).first { it.title.toString() == "Satellite" }).also { idle() }
        assertThat(host.layers.value).isEqualTo(CarLayers(traffic = false, satellite = true))
        assertThat(texts()).containsAtLeast("Traffic", "Off", "Satellite", "On")
    }

    @Test fun longListsHaveFurtherPages() {
        val all = (1..14).toList()
        val fits = CarTemplates.rows(car)
        val pages = mutableListOf<Int>()
        var page = 0
        val seen = mutableListOf<String>()
        do {
            val rows = CarTemplates.page(car, all, page, more = { page = it }) { Row.Builder().setTitle("$it").build() }
            assertThat(rows.size).isAtMost(fits)
            seen += rows.map { it.title.toString() }.filter { it != "More" }
            pages += page
            rows.last().takeIf { it.title.toString() == "More" }?.let(::click)
        } while (page != 0)
        assertThat(seen).containsExactlyElementsIn(all.map { "$it" }).inOrder()
        assertThat(CarTemplates.page(car, all.take(fits), 0, more = {}) { Row.Builder().setTitle("$it").build() }).hasSize(fits)
    }

    @Test fun stopsCanBeTakenFirstOrLeftOut() {
        host.trip.value = trip(station, bank, saloon)
        val stops = CarStopsScreen(car, host, map)
        assertThat(names(stops)).containsExactly("Station", "Bank", "Saloon").inOrder()
        assertThat(names(open(stops, "Station"))).containsExactly("Remove from the trip")
        val second = CarStopScreen(car, host, map, bank, "Bank")
        click(rows(second).first { it.title.toString() == "Go here next" })
        assertThat(host.first).containsExactly(bank)
        click(rows(second).first { it.title.toString() == "Remove from the trip" })
        assertThat(host.removed).containsExactly(bank)
        // Reached in the meantime: nothing left to do with it.
        host.trip.value = trip(saloon)
        assertThat(rows(second)).isEmpty()
    }

    @Test fun anotherWayIsTakenFromTheList() {
        val other = FakeCarHost.route().copy(distanceMeters = 4200.0)
        val third = FakeCarHost.route().copy(distanceMeters = 5200.0)
        host.trip.value = trip(saloon).copy(alternatives = listOf(other, third), alternativeDeltas = listOf(60.0, -120.0))
        val ways = CarWaysScreen(car, host, map)
        assertThat(names(ways)).containsExactly("5 min · 3.0 km", "6 min · 4.2 km", "3 min · 5.2 km").inOrder()
        assertThat(rows(ways).map { it.texts.first().toString().substringBefore(" ·") }).containsExactly("In use", "+1 min", "2 min faster").inOrder()
        click(rows(ways)[2])
        assertThat(host.switchedTo).containsExactly(2)
    }

    @Test fun searchOffersOneTapSearchesAndTheLastPlacesWithoutTyping() {
        host.recents.value = listOf(Place("r", "Old Mill", GeoPoint(37.02, -122.0)))
        val screen = CarSearchScreen(car, host, map, forStop = true)
        val rows = (screen.onGetTemplate() as SearchTemplate).itemList!!.items.map { it as Row }
        assertThat(rows.map { it.title.toString() }).containsExactly("Fuel", "Parking", "Old Mill").inOrder()
        click(rows.first())
        val found = screens.screensPushed.last() as CarSearchScreen
        idle()
        assertThat(host.searches).containsExactly("fuel")
        click((found.onGetTemplate() as SearchTemplate).itemList!!.items.first() as Row)
        assertThat(host.addedStops).containsExactly(host.results.first())
        click(rows.last())
        assertThat(host.addedStops.last().name).isEqualTo("Old Mill")
    }

    @Test fun aStopThatCannotBeAddedSaysWhy() {
        host.trip.value = trip(saloon)
        host.problem = "No way there"
        val screen = CarSearchScreen(car, host, map, forStop = true)
        screen.search("saloon", debounceMs = 0)
        idle()
        click((screen.onGetTemplate() as SearchTemplate).itemList!!.items.first() as Row)
        val said = car.getCarService(androidx.car.app.testing.TestAppManager::class.java).toastsShown.map { it.toString() }
        assertThat(said.single()).contains("No way there")
    }

    @Test fun aTripThatWasCutShortGoesOn() {
        host.open = "Saloon"
        val controller = androidx.car.app.testing.ScreenController(CarHomeScreen(car, host, map))
        controller.moveToState(androidx.lifecycle.Lifecycle.State.STARTED)
        idle()
        val t = controller.screen.onGetTemplate() as NavigationTemplate
        assertThat(titles(t)).containsExactly("Continue", "Search", "Hideouts", null).inOrder()
        click(t.actionStrip!!.actions.first())
        assertThat(host.continued).isEqualTo(1)
    }

    @Test fun theCarsOwnDisplaysGetEveryStopAndTheStreetDrivenNow() {
        val session = WaypointCarSession(host)
        androidx.car.app.Session::class.java.getDeclaredField("mCarContext").apply { isAccessible = true }.set(session, car)
        val start = FakeCarHost.left.copy(type = 1, streetNames = listOf("Grand Blvd"), beginShapeIndex = 0)
        val route = FakeCarHost.route().let { it.copy(legs = listOf(it.legs.first().copy(maneuvers = listOf(start, FakeCarHost.left)))) }
        val t = trip(station, saloon).copy(route = route)
        val told = session.tripFor(t, t.guidance!!, io.github.jeelnadaa.waypoint.core.model.Units.METRIC)
        assertThat(told.destinations.map { it.name.toString() }).containsExactly("Station", "Saloon").inOrder()
        assertThat(told.currentRoad.toString()).isEqualTo("Grand Blvd")
        assertThat(told.steps.single().road.toString()).isEqualTo("Main Street")
        assertThat(told.stepTravelEstimates.single().remainingTimeSeconds).isEqualTo(24) // 240 m of 3 km in 5 minutes
    }

    @Test fun theMapMarksStopsOnATripAndSavedPlacesOtherwise() {
        val saved = listOf(SavedPlace("b", "Barber", GeoPoint(37.02, -122.0), SavedPlaceKind.CUSTOM))
        assertThat(carMarkers(trip(station, saloon), null, saved).map { it.kind to it.label })
            .containsExactly(MarkerKind.STOP to "1", MarkerKind.DESTINATION to "2").inOrder()
        assertThat(carMarkers(null, saloon.point, saved).single().kind).isEqualTo(MarkerKind.DESTINATION)
        assertThat(carMarkers(null, null, saved).single().kind).isEqualTo(MarkerKind.SAVED)
    }

    @Test fun zoomButtonsWorkWhileTheMapFollows() {
        map.recenter(headingUp = true)
        map.rested(16.0)
        map.zoomBy(1.0)
        map.zoomBy(1.0)
        assertThat(map.zoom.value).isEqualTo(18.0)
        assertThat(map.camera.value).isNull()
        map.recenter(headingUp = true) // and the button hands the zoom back to the speed
        assertThat(map.zoom.value).isNull()
    }

    @Test fun fingerMovesFasterThanTheMapDrawsAddUp() {
        map.panBy(10f, 5f)
        map.panBy(3f, 2f)
        assertThat((map.camera.value as CameraRequest.PanBy).dxPx).isEqualTo(13f)
        map.handled(map.camera.value)
        map.panBy(1f, 1f)
        assertThat((map.camera.value as CameraRequest.PanBy).dxPx).isEqualTo(1f)
    }

    @Test fun leavingAPreviewGoesBackToTheDriver() {
        map.recenter(headingUp = true)
        map.showPreview(listOf(FakeCarHost.route()), saloon.point)
        assertThat(map.follow.value).isEqualTo(FollowMode.NONE)
        map.clearPreview()
        assertThat(map.follow.value).isEqualTo(FollowMode.HEADING_UP)
    }

    @Test fun theTurnCardHasTheWorldsColourOnlyWhenWhiteReadsOnIt() {
        fun colors(route: Long, surface: Long) = io.github.jeelnadaa.waypoint.core.map.MapOverlayColors(route.toInt(), 0, 0, 0, 0, null, surface = surface.toInt())
        assertThat(CarTemplates.cardColor(colors(0xFF8B1E1E, 0xFFF5E9D0))!!.color).isEqualTo(0xFF8B1E1E.toInt())
        assertThat(CarTemplates.cardColor(colors(0xFFFFD400, 0xFF14181C))!!.color).isEqualTo(0xFF14181C.toInt())
        assertThat(CarTemplates.cardColor(colors(0xFFFFD400, 0xFFF5E9D0))).isNull()
    }
}
