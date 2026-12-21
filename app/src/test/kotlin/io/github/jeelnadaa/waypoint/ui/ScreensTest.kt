package io.github.jeelnadaa.waypoint.ui

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.PIXEL_8
import io.github.jeelnadaa.waypoint.TestWaypointApp
import io.github.jeelnadaa.waypoint.core.designsystem.WaypointTheme
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Place
import io.github.jeelnadaa.waypoint.core.model.SavedPlaceKind
import io.github.jeelnadaa.waypoint.ui.saved.SavedPlacesScreen
import io.github.jeelnadaa.waypoint.ui.search.SearchScreen
import io.github.jeelnadaa.waypoint.ui.settings.SettingsScreen
import io.github.jeelnadaa.waypoint.ui.settings.routingAreasSection
import io.github.jeelnadaa.waypoint.ui.world.WorldPickerScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/**
 * Screen tests on a simulated Pixel 8. Each test also captures a screenshot
 * (build/outputs/roborazzi) so every world can be reviewed visually.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestWaypointApp::class, qualifiers = PIXEL_8, sdk = [35])
class ScreensTest {
    @get:Rule val compose = createComposeRule()

    private fun viewModel(theme: String): MainViewModel {
        val vm = MainViewModel(ApplicationProvider.getApplicationContext())
        waitFor { vm.state.value.ready && vm.state.value.tokensByTheme.size >= 3 }
        vm.selectWorld(theme, finish = true)
        waitFor { vm.state.value.theme?.id == theme }
        return vm
    }

    private fun waitFor(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!condition()) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(10)
            check(System.currentTimeMillis() < end) { "timed out" }
        }
    }

    private fun show(vm: MainViewModel, content: @androidx.compose.runtime.Composable (AppUiState) -> Unit) {
        compose.setContent {
            val state by vm.state.collectAsState()
            WaypointTheme(state.tokens) { content(state) }
        }
    }

    @Test fun firstRunShowsWorldPickerWithAllWorlds() {
        val vm = MainViewModel(ApplicationProvider.getApplicationContext())
        waitFor { vm.state.value.ready && vm.state.value.tokensByTheme.size >= 3 }
        assertThat(vm.state.value.screen).isEqualTo(Screen.WorldPicker(firstRun = true))
        show(vm) { WorldPickerScreen(it, vm, firstRun = true) }
        compose.onNodeWithText("Choose your world").assertIsDisplayed()
        compose.onNodeWithText("Tactical Ops").assertIsDisplayed()
        compose.onNodeWithText("Street City").assertIsDisplayed()
        compose.onNodeWithText("Frontier").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/world_picker.png")
    }

    @Test fun pickingAWorldSwitchesThemeLive() {
        val vm = MainViewModel(ApplicationProvider.getApplicationContext())
        waitFor { vm.state.value.ready && vm.state.value.tokensByTheme.size >= 3 }
        show(vm) { WorldPickerScreen(it, vm, firstRun = true) }
        compose.onNodeWithText("Frontier").performClick()
        waitFor { vm.state.value.theme?.id == "frontier" }
        assertThat(vm.state.value.tokens.dark).isFalse()
        assertThat(vm.state.value.screen).isInstanceOf(Screen.WorldPicker::class.java) // stays until "Enter world"
    }

    @Test fun savedPlacesUseTheWorldsWords() {
        val vm = viewModel("tactical")
        vm.savePlace(Place("p1", "12 Elm Row", GeoPoint(37.0, -122.0), "Silver City"), "", SavedPlaceKind.HOME)
        vm.savePlace(Place("p2", "Iron Works", GeoPoint(37.01, -122.0)), "Gym", SavedPlaceKind.CUSTOM)
        waitFor { vm.state.value.saved.size == 2 }
        show(vm) { SavedPlacesScreen(it, vm) }
        compose.onNodeWithText("Waypoints", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("HQ").assertIsDisplayed() // Home is called "HQ" in Tactical Ops
        compose.onNodeWithText("Gym").assertIsDisplayed() // the owner's own name is never renamed
        compose.onRoot().captureRoboImage("src/test/screenshots/saved_tactical.png")
    }

    @Test fun settingsShowsWorldAndTogglesUnits() {
        val vm = viewModel("street")
        show(vm) { SettingsScreen(it, vm) }
        compose.onNodeWithText("Street City").assertIsDisplayed()
        compose.onNodeWithText("Metric").performClick()
        waitFor { vm.state.value.settings?.units == io.github.jeelnadaa.waypoint.core.model.Units.IMPERIAL }
        compose.onRoot().captureRoboImage("src/test/screenshots/settings_street.png")
    }

    @Test fun searchShowsSavedAndRecentsBeforeTyping() {
        val vm = viewModel("frontier")
        vm.savePlace(Place("p2", "Iron Works", GeoPoint(37.01, -122.0)), "Gym", SavedPlaceKind.CUSTOM)
        waitFor { vm.state.value.saved.isNotEmpty() }
        show(vm) { SearchScreen(it, null, vm, SearchTarget.DESTINATION) }
        compose.onNodeWithText("HIDEOUTS").assertIsDisplayed() // section header, upper case
        compose.onNodeWithText("Gym").assertIsDisplayed()
        compose.onNodeWithText("Scout the land", useUnmergedTree = true).assertExists() // themed search hint
        compose.onRoot().captureRoboImage("src/test/screenshots/search_frontier.png")
    }

    @Test fun downloadableVoicesShowSizeProgressAndOffline() {
        val vm = viewModel("frontier")
        val pk = io.github.jeelnadaa.waypoint.core.packs.PackKind.VOICE
        fun info(id: String, name: String) = io.github.jeelnadaa.waypoint.core.packs.PackInfo(pk, id, name, "Frontier · gravelly old outlaw",
            theme = "frontier", version = 2, size = 4_200_000, sha256 = "00", file = "$id.zip")
        val entries = listOf(
            io.github.jeelnadaa.waypoint.core.packs.PackEntry(info("outlaw", "Outlaw"), installedVersion = null),
            io.github.jeelnadaa.waypoint.core.packs.PackEntry(info("hustler", "Hustler"), installedVersion = null, progress = 0.42f),
            io.github.jeelnadaa.waypoint.core.packs.PackEntry(info("sergeant2", "Old Sergeant"), installedVersion = 2), // installed, up to date: hidden
        )
        val catalog = io.github.jeelnadaa.waypoint.core.packs.PacksState(entries)
        var installed: String? = null
        show(vm) {
            androidx.compose.foundation.layout.Column {
                io.github.jeelnadaa.waypoint.ui.DownloadablePacks("More voices", entries, catalog, { installed = it.info.id }, {})
            }
        }
        compose.onNodeWithText("MORE VOICES").assertIsDisplayed()
        compose.onNodeWithText("Frontier · gravelly old outlaw · 4.0 MB").assertIsDisplayed()
        compose.onNodeWithText("Downloading 42%").assertIsDisplayed()
        compose.onNodeWithText("Old Sergeant").assertDoesNotExist()
        compose.onNodeWithText("Outlaw").performClick()
        assertThat(installed).isEqualTo("outlaw")
        compose.onRoot().captureRoboImage("src/test/screenshots/voices_download_frontier.png")
    }

    @Test fun downloadableListSaysWhenOffline() {
        val vm = viewModel("street")
        var retried = false
        show(vm) {
            androidx.compose.foundation.layout.Column {
                io.github.jeelnadaa.waypoint.ui.DownloadablePacks("More voices", emptyList(),
                    io.github.jeelnadaa.waypoint.core.packs.PacksState(catalogError = io.github.jeelnadaa.waypoint.core.packs.PackError.NETWORK), {}, { retried = true })
            }
        }
        compose.onNodeWithText("Couldn't load the list. Check your connection.").performClick()
        assertThat(retried).isTrue()
    }

    @Test fun offlineRoutingRegionsShowSizeStateAndActions() {
        val vm = viewModel("tactical")
        fun area(id: String, name: String, version: Int) = io.github.jeelnadaa.waypoint.core.routing.RoutingArea(
            id, name, listOf(68.0, 6.5, 97.5, 35.7), version, "3.9.2", tarSize = 2_400_000_000, tarSha256 = "00",
            parts = listOf(io.github.jeelnadaa.waypoint.core.routing.TilePart("a", 900_000_000, "00"), io.github.jeelnadaa.waypoint.core.routing.TilePart("b", 300_000_000, "00")))
        val routing = io.github.jeelnadaa.waypoint.core.routing.AreasState(entries = listOf(
            io.github.jeelnadaa.waypoint.core.routing.AreaEntry(area("india", "India", 20261221), installedVersion = null),
            io.github.jeelnadaa.waypoint.core.routing.AreaEntry(area("monaco", "Monaco (test region)", 20261221), installedVersion = 20261221),
        ))
        var installed: String? = null
        var removed: String? = null
        show(vm) {
            androidx.compose.foundation.lazy.LazyColumn {
                routingAreasSection(routing, { installed = it.area.id }, { removed = it }, {})
            }
        }
        compose.onNodeWithText("OFFLINE ROUTING").assertIsDisplayed()
        compose.onNodeWithText("Download · 1.2 GB").assertIsDisplayed()
        compose.onNodeWithText("Ready offline · 2.4 GB").assertIsDisplayed()
        compose.onNodeWithText("India").performClick()
        assertThat(installed).isEqualTo("india")
        compose.onNodeWithContentDescription("Remove Monaco (test region)").performClick()
        assertThat(removed).isEqualTo("monaco")
        compose.onRoot().captureRoboImage("src/test/screenshots/offline_routing_tactical.png")
    }

    @Test fun recenterCyclesFollowAndTheTripCanRecenterAfterPanning() {
        val vm = viewModel("tactical")
        vm.onUserGesture()
        vm.cycleFollow()
        assertThat(vm.state.value.follow).isEqualTo(io.github.jeelnadaa.waypoint.core.map.FollowMode.FOLLOW)
        vm.cycleFollow()
        assertThat(vm.state.value.follow).isEqualTo(io.github.jeelnadaa.waypoint.core.map.FollowMode.HEADING_UP)

        val trip = startTrip(vm)
        show(vm) { io.github.jeelnadaa.waypoint.ui.home.TripOverlay(it, null, trip, vm) }
        compose.onNodeWithContentDescription("Centre on my position").assertDoesNotExist() // following already
        vm.onUserGesture() // driver pans the map
        compose.onNodeWithContentDescription("Centre on my position").performClick()
        assertThat(vm.state.value.follow).isEqualTo(io.github.jeelnadaa.waypoint.core.map.FollowMode.HEADING_UP)
        compose.onNodeWithContentDescription("Centre on my position").assertDoesNotExist()
        vm.endTrip()
    }

    @Test fun voicePickerOffersThePhoneVoice() {
        val vm = viewModel("tactical")
        show(vm) { io.github.jeelnadaa.waypoint.ui.voice.VoicesScreen(it, vm) }
        compose.onNodeWithText("Phone voice").assertIsDisplayed()
        compose.onNodeWithText("Voice follows world").assertIsDisplayed()
        compose.onNodeWithText("Phone voice").performClick()
        waitFor { vm.state.value.settings?.voiceId == io.github.jeelnadaa.waypoint.core.data.Settings.PHONE_VOICE }
        assertThat(vm.state.value.settings?.voiceFollowsTheme).isFalse()
        compose.onRoot().captureRoboImage("src/test/screenshots/voices_tactical.png")
    }

    private fun startTrip(vm: MainViewModel): MapMode.Trip {
        val km = 0.0089932
        val a = GeoPoint(37.0, -122.0); val b = GeoPoint(37.0 + 2 * km, -122.0); val c = GeoPoint(37.0 + 2 * km, -122.0 - km)
        val m = { type: Int, idx: Int, street: String -> io.github.jeelnadaa.waypoint.core.model.Maneuver(type, "", listOf(street), 0.0, 0.0, idx) }
        val route = io.github.jeelnadaa.waypoint.core.model.Route(
            listOf(io.github.jeelnadaa.waypoint.core.model.RouteLeg(listOf(a, b, c), 3000.0, 300.0, listOf(m(1, 0, "Grand Blvd"), m(15, 1, "Harbor Ave"), m(8, 2, "Mission St"), m(4, 2, "")))),
            3000.0, 300.0, io.github.jeelnadaa.waypoint.core.model.TravelMode.DRIVE,
        )
        val app = ApplicationProvider.getApplicationContext<TestWaypointApp>()
        val stops = listOf(io.github.jeelnadaa.waypoint.core.model.RouteStop(a), io.github.jeelnadaa.waypoint.core.model.RouteStop(c, "Saloon"))
        app.graph.navigation.start(route, stops, io.github.jeelnadaa.waypoint.core.model.TravelMode.DRIVE, io.github.jeelnadaa.waypoint.core.model.Units.METRIC,
            io.github.jeelnadaa.waypoint.core.voice.VoiceDirector(null, vm.state.value.tokens.lexicon, io.github.jeelnadaa.waypoint.core.model.Units.METRIC))
        app.graph.navigation.onFix(io.github.jeelnadaa.waypoint.core.location.LocationFix(GeoPoint(37.0 + 1.6 * km, -122.0), 5f, 0.0, 13.0, 0.0, 1))
        waitFor { vm.state.value.nav?.guidance?.next != null }
        return MapMode.Trip(listOf(PlanStop(null), PlanStop(Place("s", "Saloon", c))))
    }

    @Test fun tripShowsNextTurnThemedDestinationAndEnds() {
        val vm = viewModel("frontier")
        val trip = startTrip(vm)
        show(vm) { io.github.jeelnadaa.waypoint.ui.home.TripOverlay(it, null, trip, vm) }
        compose.onNodeWithText("Harbor Ave").assertIsDisplayed()
        compose.onNodeWithText("400 m").assertIsDisplayed() // ~1.6 km along a 2 km leg
        compose.onNodeWithText("BOUNTY · Saloon").assertIsDisplayed() // Frontier's word for destination
        compose.onRoot().captureRoboImage("src/test/screenshots/trip_frontier.png")
        vm.endTrip()
        waitFor { vm.state.value.nav == null }
    }

    @Test fun drivingHudShowsBigTurnAndStats() {
        val vm = viewModel("tactical")
        val trip = startTrip(vm).copy(hud = true)
        show(vm) { io.github.jeelnadaa.waypoint.ui.home.TripOverlay(it, null, trip, vm) }
        compose.onNodeWithText("Harbor Ave").assertIsDisplayed()
        compose.onNodeWithText("Back to full map").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/hud_tactical.png")
        vm.endTrip()
    }

    @Test fun worldMapShowsRankStatsAndAchievements() {
        val vm = viewModel("street")
        waitFor { vm.state.value.progress == vm.state.value.progress } // game data loaded with the view model
        show(vm) { io.github.jeelnadaa.waypoint.ui.game.WorldMapScreen(it, vm) }
        compose.onNodeWithText("WORLD MAP").assertIsDisplayed()
        compose.onNodeWithText("LEVEL 1 · REP", substring = true).assertIsDisplayed() // Street City calls XP "Rep"
        compose.onNodeWithText("First contact").assertExists()
        compose.onRoot().captureRoboImage("src/test/screenshots/world_map_street.png")
    }

    @Test fun arrivalShowsThemedTitleAndXp() {
        val vm = viewModel("tactical")
        val trip = startTrip(vm)
        val app = ApplicationProvider.getApplicationContext<TestWaypointApp>()
        // Finish the drive: along the leg, round the corner to the destination.
        val km = 0.0089932
        var t = 2L
        var lat = 37.0 + 1.6 * km
        while (lat <= 37.0 + 2 * km) { app.graph.navigation.onFix(io.github.jeelnadaa.waypoint.core.location.LocationFix(GeoPoint(lat, -122.0), 5f, 0.0, 13.0, 0.0, t++)); lat += 0.0001 }
        var lon = -122.0
        while (lon >= -122.0 - km - 0.0003) { app.graph.navigation.onFix(io.github.jeelnadaa.waypoint.core.location.LocationFix(GeoPoint(37.0 + 2 * km, lon), 5f, 270.0, 13.0, 0.0, t++)); lon -= 0.0001 }
        waitFor { vm.state.value.nav?.result != null }
        show(vm) { io.github.jeelnadaa.waypoint.ui.home.TripOverlay(it, null, trip, vm) }
        compose.onNodeWithText("OBJECTIVE COMPLETE").assertIsDisplayed()
        compose.onNodeWithText("+", substring = true).assertExists()
        compose.onRoot().captureRoboImage("src/test/screenshots/arrival_tactical.png")
        vm.endTrip()
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onRoot() = onNode(androidx.compose.ui.test.isRoot())
}
