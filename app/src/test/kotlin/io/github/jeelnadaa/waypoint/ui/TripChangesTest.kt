package io.github.jeelnadaa.waypoint.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.PIXEL_8
import io.github.jeelnadaa.waypoint.TestWaypointApp
import io.github.jeelnadaa.waypoint.core.designsystem.WaypointTheme
import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Place
import io.github.jeelnadaa.waypoint.core.model.RouteStop
import io.github.jeelnadaa.waypoint.core.model.SavedPlaceKind
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.core.nav.Polyline
import io.github.jeelnadaa.waypoint.core.packs.PackEntry
import io.github.jeelnadaa.waypoint.core.packs.PackInfo
import io.github.jeelnadaa.waypoint.core.packs.PackKind
import io.github.jeelnadaa.waypoint.core.packs.PacksState
import io.github.jeelnadaa.waypoint.core.search.PlaceCategory
import io.github.jeelnadaa.waypoint.core.voice.VoiceDirector
import io.github.jeelnadaa.waypoint.ui.home.BrowseOverlay
import io.github.jeelnadaa.waypoint.ui.home.FloatingTrip
import io.github.jeelnadaa.waypoint.ui.home.QuickSheet
import io.github.jeelnadaa.waypoint.ui.home.TripStopsSheet
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.AfterClass
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** Changing a trip while it runs, against a routing server that answers with straight lines. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestWaypointApp::class, qualifiers = PIXEL_8, sdk = [35])
class TripChangesTest {
    @get:Rule val compose = createComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<TestWaypointApp>()

    @After fun endTrip() {
        broken = false
        app.graph.trips.end()
    }

    companion object {
        private lateinit var server: MockWebServer
        @Volatile private var broken = false

        @BeforeClass @JvmStatic fun startServer() {
            server = MockWebServer()
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    if (broken || request.url.encodedPath != "/route") return MockResponse.Builder().code(500).body("{}").build()
                    val stops = Json.parseToJsonElement(request.body!!.utf8()).jsonObject["locations"]!!.jsonArray
                        .map { GeoPoint(it.jsonObject["lat"]!!.jsonPrimitive.double, it.jsonObject["lon"]!!.jsonPrimitive.double) }
                    val legs = stops.zipWithNext().joinToString(",") { (a, b) ->
                        val km = Geo.distance(a, b) / 1000
                        val shape = Polyline.encode(listOf(a, b)).replace("\\", "\\\\")
                        """{"summary":{"length":$km,"time":${km * 60}},"shape":"$shape","maneuvers":[{"type":1,"begin_shape_index":0,"street_names":["Ring Road"]},{"type":4,"begin_shape_index":1}]}"""
                    }
                    return MockResponse.Builder().body("""{"trip":{"units":"kilometers","legs":[$legs]}}""").build()
                }
            }
            server.start()
            TestWaypointApp.routingServer = server.url("/").toString().trimEnd('/')
        }

        @AfterClass @JvmStatic fun stopServer() {
            TestWaypointApp.routingServer = null
            server.close()
        }
    }


    private fun waitFor(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!condition()) {
            ShadowLooper.idleMainLooper(); Thread.sleep(10)
            check(System.currentTimeMillis() < end) { "timed out" }
        }
    }

    private fun viewModel(theme: String): MainViewModel {
        val vm = MainViewModel(ApplicationProvider.getApplicationContext())
        waitFor { vm.state.value.ready && vm.state.value.tokensByTheme.size >= 3 }
        vm.selectWorld(theme, finish = true)
        waitFor { vm.state.value.theme?.id == theme }
        return vm
    }

    private val start = GeoPoint(22.7000, 75.8500)
    private val cafe = RouteStop(GeoPoint(22.7100, 75.8500), "Cafe")
    private val fuel = RouteStop(GeoPoint(22.7200, 75.8500), "Fuel")
    private val fort = RouteStop(GeoPoint(22.7400, 75.8500), "Old Fort")

    private fun drive(vm: MainViewModel) {
        kotlinx.coroutines.runBlocking {
            val stops = listOf(RouteStop(start), cafe, fuel, fort)
            val route = app.graph.route(stops, TravelMode.DRIVE, Units.METRIC).first()
            app.graph.navigation.start(route, stops, TravelMode.DRIVE, Units.METRIC, VoiceDirector(null, vm.state.value.tokens.lexicon, Units.METRIC))
        }
        waitFor { left(vm) == listOf("Cafe", "Fuel", "Old Fort") }
    }

    private fun left(vm: MainViewModel) = vm.state.value.nav?.remainingStops?.map { it.name }

    @Test fun stopsAheadCanBeMovedAndTakenOutWhileDriving() {
        val vm = viewModel("tactical")
        drive(vm)
        vm.showStops(true)
        compose.setContent {
            val s by vm.state.collectAsState()
            WaypointTheme(s.tokens) {
                TripStopsSheet(s.nav?.remainingStops.orEmpty(), s.stopsBusy, vm::moveTripStop, vm::removeTripStop, {}, { vm.showStops(false) })
            }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/trip_stops_tactical.png")
        compose.onNodeWithContentDescription("Go to Old Fort earlier").performClick()
        waitFor { left(vm) == listOf("Cafe", "Old Fort", "Fuel") }
        assertThat(vm.state.value.nav!!.route.legs).hasSize(3) // the route goes there, not only the list
        waitFor { !vm.state.value.stopsBusy }
        compose.onNodeWithContentDescription("Remove Cafe").performClick()
        waitFor { left(vm) == listOf("Old Fort", "Fuel") }
        waitFor { !vm.state.value.stopsBusy }
        compose.onNodeWithContentDescription("Remove Fuel").performClick() // the end: the trip now ends at the one before
        waitFor { left(vm) == listOf("Old Fort") }
        waitFor { !vm.state.value.stopsBusy }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Remove Old Fort").assertDoesNotExist() // a trip needs somewhere to go
        assertThat(vm.back()).isTrue() // closes the sheet, not the trip
        assertThat(vm.state.value.stopsOpen).isFalse()
        assertThat(vm.state.value.nav).isNotNull()
    }

    @Test fun aChangeThatCannotBeRoutedKeepsTheTripAsItWas() {
        val vm = viewModel("tactical")
        drive(vm)
        broken = true
        vm.removeTripStop(cafe)
        waitFor { vm.state.value.message != null }
        assertThat(left(vm)).containsExactly("Cafe", "Fuel", "Old Fort").inOrder()
        assertThat(vm.state.value.stopsBusy).isFalse()
    }

    @Test fun aTripThatWasCutShortCanGoOn() {
        app.graph.tripMemory.save(listOf(fuel, fort), TravelMode.DRIVE)
        val vm = viewModel("street")
        waitFor { vm.state.value.openTrip != null }
        compose.setContent {
            val s by vm.state.collectAsState()
            WaypointTheme(s.tokens) { BrowseOverlay(s, null, vm, {}) }
        }
        compose.onNodeWithText("Continue to Old Fort?").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/browse_continue_street.png")
        vm.forgetTrip()
        waitFor { app.graph.tripMemory.load() == null }
        assertThat(vm.state.value.openTrip).isNull()
    }

    @Test fun theSmallWindowShowsTheNextTurn() {
        val vm = viewModel("frontier")
        drive(vm)
        app.graph.navigation.onFix(io.github.jeelnadaa.waypoint.core.location.LocationFix(GeoPoint(22.7050, 75.8500), 5f, 0.0, 13.0, 0.0, 1))
        waitFor { vm.state.value.nav?.guidance != null }
        compose.setContent {
            val s by vm.state.collectAsState()
            WaypointTheme(s.tokens) { Box(Modifier.size(240.dp, 160.dp)) { FloatingTrip(s, vm) } }
        }
        compose.onNodeWithText("Cafe").assertExists() // no turn before the stop: the stop is what comes next
        compose.onNodeWithText("550 m", substring = true).assertExists()
        compose.onRoot().captureRoboImage("src/test/screenshots/floating_frontier.png")
    }

    @Test fun theQuickSheetAlsoOffersWorldsAndVoicesThatAreNotOnThePhone() {
        val vm = viewModel("street")
        fun entry(kind: PackKind, id: String, name: String, progress: Float? = null) = PackEntry(
            PackInfo(kind, id, name, "", version = 1, minApp = 0, size = 4_200_000, sha256 = "00", file = "$id.zip"), installedVersion = null, progress = progress,
        )
        compose.setContent {
            val s by vm.state.collectAsState()
            val packs = PacksState(listOf(entry(PackKind.THEME, "inkblade", "Ink Blade"), entry(PackKind.VOICE, "hustler", "Hustler", 0.42f), entry(PackKind.VOICE, "captain", "Captain")))
            WaypointTheme(s.tokens) { QuickSheet(s.copy(packs = packs), vm) }
        }
        compose.onNodeWithText("Ink Blade").assertExists()
        compose.onNodeWithText("42%").assertExists()
        compose.onNodeWithText("Captain").assertExists()
        compose.onRoot().captureRoboImage("src/test/screenshots/quick_downloads_street.png")
    }

    @Test fun shortcutsOnTheAppIconLeadToPlaces() {
        assertThat(AppShortcuts.parse("waypoint://go/home")).isEqualTo(AppShortcuts.Target.Go(SavedPlaceKind.HOME))
        assertThat(AppShortcuts.parse("waypoint://find/fuel")).isEqualTo(AppShortcuts.Target.Find(PlaceCategory.FUEL))
        listOf(null, "", "geo:1,2", "waypoint://", "waypoint://go", "waypoint://go/custom", "waypoint://find/nothing", "https://go/home").forEach {
            assertThat(AppShortcuts.parse(it)).isNull()
        }
        val vm = viewModel("tactical")
        vm.savePlace(Place("p", "12 Elm Row", GeoPoint(22.71, 75.86)), "", SavedPlaceKind.HOME)
        waitFor { vm.state.value.saved.isNotEmpty() }
        vm.handleGeoIntent("waypoint://go/home")
        waitFor { vm.state.value.mapMode is MapMode.Planning }
        assertThat((vm.state.value.mapMode as MapMode.Planning).destination?.point).isEqualTo(GeoPoint(22.71, 75.86))
    }
}
