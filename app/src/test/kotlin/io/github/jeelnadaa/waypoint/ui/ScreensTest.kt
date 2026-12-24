package io.github.jeelnadaa.waypoint.ui

import androidx.compose.foundation.background
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.PIXEL_8
import io.github.jeelnadaa.waypoint.TestWaypointApp
import io.github.jeelnadaa.waypoint.core.designsystem.WaypointTheme
import io.github.jeelnadaa.waypoint.core.designsystem.toTokens
import io.github.jeelnadaa.waypoint.core.map.overlayColors
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Place
import io.github.jeelnadaa.waypoint.core.model.SavedPlaceKind
import io.github.jeelnadaa.waypoint.ui.saved.SavedPlacesScreen
import io.github.jeelnadaa.waypoint.ui.search.SearchScreen
import io.github.jeelnadaa.waypoint.ui.settings.SettingsScreen
import io.github.jeelnadaa.waypoint.ui.settings.countrySection
import io.github.jeelnadaa.waypoint.ui.settings.routingAreasSection
import io.github.jeelnadaa.waypoint.ui.settings.searchAreasSection
import io.github.jeelnadaa.waypoint.ui.settings.updatesSection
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

    /** What the app itself draws on the car's screen: the signs on the routes, the pictures on the buttons. */
    @Test fun theCarLooksLikeTheWorld() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val packs = java.io.File("../packs/themes").listFiles().orEmpty().filter { it.isDirectory }.map { dir ->
            io.github.jeelnadaa.waypoint.core.themes.ThemePack(
                io.github.jeelnadaa.waypoint.core.themes.ThemeManifest.parse(java.io.File(dir, "theme.json").readText()),
                io.github.jeelnadaa.waypoint.core.model.PackLocation.Files(dir.absolutePath),
            )
        }
        val vm = viewModel("street")
        val worlds = (vm.state.value.themes + packs).distinctBy { it.id }.sortedBy { it.id }
        val icons = listOf(io.github.jeelnadaa.waypoint.car.R.drawable.ic_car_search, io.github.jeelnadaa.waypoint.car.R.drawable.ic_car_saved, io.github.jeelnadaa.waypoint.car.R.drawable.ic_car_volume, io.github.jeelnadaa.waypoint.car.R.drawable.ic_car_recenter, io.github.jeelnadaa.waypoint.car.R.drawable.ic_car_zoom_in)
        val row = 290f
        val sheet = android.graphics.Bitmap.createBitmap(1260, (row * worlds.size).toInt(), android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(sheet)
        worlds.forEachIndexed { i, t ->
            val colors = t.overlayColors()
            val y = i * row
            val font = io.github.jeelnadaa.waypoint.core.map.WorldFonts.of(context.assets, colors.font)
            canvas.drawRect(0f, y, 1260f, y + row, android.graphics.Paint().apply { color = io.github.jeelnadaa.waypoint.core.themes.ThemeColor.parse(t.manifest.map.land) })
            fun way(color: Int, width: Float, dy: Float) = canvas.drawLine(0f, y + dy, 640f, y + dy, android.graphics.Paint().apply { this.color = color; strokeWidth = width })
            way(colors.routeCasing, 26f, 60f); way(colors.route, 17f, 60f)
            way(colors.routeCasing, 21f, 205f); way(colors.routeAlt, 14f, 205f)
            canvas.drawBitmap(io.github.jeelnadaa.waypoint.core.map.RouteLabel.draw("42 min\n36 km", colors, font, primary = true, faster = false, density = 2f), 20f, y + 10, null)
            canvas.drawBitmap(io.github.jeelnadaa.waypoint.core.map.RouteLabel.draw("47 min\n+5 min · 38 km", colors, font, primary = false, faster = false, density = 2f), 20f, y + 150, null)
            canvas.drawBitmap(io.github.jeelnadaa.waypoint.core.map.RouteLabel.draw("38 min\n4 min faster · 41 km", colors, font, primary = false, faster = true, density = 2f), 320f, y + 150, null)
            val world = io.github.jeelnadaa.waypoint.car.CarWorld(t.id, t.id, colors, t.lexicon)
            val pictures = icons.map { io.github.jeelnadaa.waypoint.car.CarIcons.panel(context, world, it) } + listOf(true, false).map { io.github.jeelnadaa.waypoint.car.CarIcons.way(context, world, it) }
            // The car's own round, dark buttons under them.
            pictures.forEachIndexed { n, icon ->
                val x = 680f + n * 82
                canvas.drawCircle(x + 36, y + 105, 40f, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2B2D30.toInt() })
                icon.icon!!.loadDrawable(context)!!.apply { setBounds(x.toInt() + 8, y.toInt() + 77, x.toInt() + 64, y.toInt() + 133); draw(canvas) }
            }
        }
        assertThat(worlds.size).isAtLeast(11)
        sheet.captureRoboImage("src/test/screenshots/car_worlds.png")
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
        compose.onNodeWithText("Tactical Ops").assertIsDisplayed() // every world, right here
        compose.onNodeWithText("World's own").assertIsSelected()
        compose.onNodeWithText("Metric").performScrollTo().performClick()
        waitFor { vm.state.value.settings?.units == io.github.jeelnadaa.waypoint.core.model.Units.IMPERIAL }
        compose.onNodeWithText("Day").performScrollTo().performClick()
        waitFor { vm.state.value.settings?.mapAppearance == io.github.jeelnadaa.waypoint.core.data.MapAppearance.DAY }
        compose.onNodeWithText("Settings").performScrollTo()
        compose.onRoot().captureRoboImage("src/test/screenshots/settings_street.png")
    }

    @Test fun settingsShowWhatWasLearnedAboutArrivalTimesAndForgetIt() {
        val vm = viewModel("street")
        show(vm) { SettingsScreen(it, vm) }
        compose.onNodeWithText("Get better with each trip", substring = true).performScrollTo().assertIsDisplayed()
        val own = io.github.jeelnadaa.waypoint.core.nav.OwnPace()
        repeat(5400) { own.drove(GeoPoint(22.72, 75.86), true, io.github.jeelnadaa.waypoint.core.model.TravelMode.DRIVE, 1.1, 1.0) }
        own.learn()
        kotlinx.coroutines.runBlocking { ApplicationProvider.getApplicationContext<io.github.jeelnadaa.waypoint.WaypointApp>().graph.settings.setOwnPace(own.save()) }
        waitFor { vm.state.value.settings?.ownPace?.isNotEmpty() == true }
        compose.onNodeWithText("From 1 h 30 min of your driving", substring = true).performScrollTo().assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/settings_arrival_times_street.png")
        compose.onNodeWithText("Forget").performClick()
        waitFor { vm.state.value.settings?.ownPace?.isEmpty() == true }
    }

    /** A position that is off by streets, or none at all, is never a riddle. */
    @Test fun theMapSaysWhyThePositionIsOff() {
        val vm = viewModel("street")
        val help = android.app.PendingIntent.getActivity(ApplicationProvider.getApplicationContext(), 0, android.content.Intent("x"), android.app.PendingIntent.FLAG_IMMUTABLE)
        var problem: io.github.jeelnadaa.waypoint.core.location.PositionProblem? by androidx.compose.runtime.mutableStateOf(io.github.jeelnadaa.waypoint.core.location.PositionProblem.SwitchedOff)
        var asked = 0
        show(vm) { io.github.jeelnadaa.waypoint.ui.home.BrowseOverlay(it.copy(locationGranted = true, positionProblem = problem), null, vm) { asked++ } }
        compose.onNodeWithText("Turn on").performClick()
        problem = io.github.jeelnadaa.waypoint.core.location.PositionProblem.Approximate
        compose.onNodeWithText("Allow").performClick()
        compose.onRoot().captureRoboImage("src/test/screenshots/position_rough_street.png")
        problem = io.github.jeelnadaa.waypoint.core.location.PositionProblem.NoHelp(help.intentSender)
        compose.onNodeWithText("Turn on").performClick()
        compose.onRoot().captureRoboImage("src/test/screenshots/position_help_street.png")
        assertThat(asked).isEqualTo(3)
        compose.onNodeWithContentDescription("No thanks").performClick() // asked once, not every day
        waitFor { vm.state.value.settings?.gpsAlone == true }
        compose.onNodeWithText("Turn on").assertDoesNotExist()
    }

    /** Google Play brings that edition's updates: Android Auto drops an app that was updated from elsewhere. */
    @Test fun theGooglePlayEditionDoesNotOfferItsOwnUpdates() {
        val vm = viewModel("street")
        show(vm) { SettingsScreen(it.copy(selfUpdate = false), vm) }
        compose.onNodeWithText("Offline maps").assertExists()
        compose.onNodeWithText(ApplicationProvider.getApplicationContext<android.content.Context>().getString(io.github.jeelnadaa.waypoint.R.string.check_updates)).assertDoesNotExist()
    }

    /** The same choice, wherever it is made: the sheet over the map, Settings and the voice list always agree. */
    @Test fun worldAndVoiceAreTheSameOnTheMapAndInSettings() {
        val vm = viewModel("street")
        val phone = io.github.jeelnadaa.waypoint.core.data.Settings.PHONE_VOICE
        vm.toggleMute()
        show(vm) { s ->
            when {
                s.screen == Screen.Voices -> io.github.jeelnadaa.waypoint.ui.voice.VoicesScreen(s, vm)
                s.screen == Screen.Settings -> SettingsScreen(s, vm)
                s.quickOpen -> io.github.jeelnadaa.waypoint.ui.home.QuickSheet(s, vm)
                else -> io.github.jeelnadaa.waypoint.ui.home.BrowseOverlay(s, null, vm) {}
            }
        }
        waitFor { vm.state.value.muted && vm.state.value.voices.isNotEmpty() }
        compose.onRoot().captureRoboImage("src/test/screenshots/browse_muted_street.png")
        compose.onNodeWithContentDescription("World, voice and map. The voice is muted.").performClick() // silence is never a secret
        waitFor { vm.state.value.quickOpen }
        compose.onNodeWithText("Sergeant").performScrollTo().performClick()
        waitFor { vm.state.value.chosenVoice == "sergeant" && !vm.state.value.muted } // who picks a voice wants to hear it
        compose.onNodeWithText("Frontier").performScrollTo().performClick()
        waitFor { vm.state.value.theme?.id == "frontier" }
        compose.onRoot().captureRoboImage("src/test/screenshots/quick_browse_frontier.png")
        vm.showQuick(false)

        vm.open(Screen.Settings)
        waitFor { vm.state.value.screen == Screen.Settings }
        compose.onNodeWithText("Sergeant").performScrollTo().assertIsSelected()
        compose.onNodeWithText("Sergeant speaks").assertExists()
        compose.onNodeWithText("Phone voice").performScrollTo().performClick()
        waitFor { vm.state.value.chosenVoice == phone }

        vm.open(Screen.Voices)
        waitFor { vm.state.value.screen == Screen.Voices }
        compose.onNodeWithText("World's own").performClick()
        waitFor { vm.state.value.chosenVoice == null }
        assertThat(vm.back()).isTrue()
        compose.waitForIdle()
        compose.onNodeWithText("World's own").performScrollTo().assertIsSelected()
        // Frontier's own voice is a download: until it is here the built-in one speaks.
        assertThat(vm.state.value.speakingVoiceName).isEqualTo("Sergeant")
        assertThat(vm.back()).isTrue()
        vm.showQuick(true)
        waitFor { vm.state.value.quickOpen && vm.state.value.screen == Screen.Map }
        compose.onNodeWithText("World's own").performScrollTo().assertIsSelected()
    }

    @Test fun searchShowsSavedAndRecentsBeforeTyping() {
        val vm = viewModel("frontier")
        vm.savePlace(Place("p2", "Iron Works", GeoPoint(37.01, -122.0)), "Gym", SavedPlaceKind.CUSTOM)
        waitFor { vm.state.value.saved.isNotEmpty() }
        show(vm) { SearchScreen(it, null, vm, SearchTarget.DESTINATION) }
        compose.onNodeWithText("HIDEOUTS").assertExists() // section header, upper case
        compose.onNodeWithText("Hospitals").assertIsDisplayed()
        compose.onNodeWithText("Gym").assertExists()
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

    private val sq = io.github.jeelnadaa.waypoint.core.map.BuildingSquare(182, 107, "buildings-india-20261216-182-107.pmtiles", 100_000_000, "", 1_234_567)
    private val sq2 = sq.copy(x = 100, file = "buildings-india-20261216-100-107.pmtiles", size = 300_000_000)
    private val india = io.github.jeelnadaa.waypoint.core.map.OfflineTilesState(
        maps = listOf(io.github.jeelnadaa.waypoint.core.map.BaseMap("india", "India", listOf(68.0, 6.5, 97.5, 35.7), 20261222,
            listOf(io.github.jeelnadaa.waypoint.core.map.MapPart("basemap-india-20261222.pmtiles.00", 1_600_000_000, "")))),
        buildings = listOf(io.github.jeelnadaa.waypoint.core.map.BuildingArea("india", "India", 20261216, listOf(sq, sq2))),
    )

    @Test fun aWholeCountryIsOneDownload() {
        val vm = viewModel("street")
        var all: String? = null
        var some: List<String> = emptyList()
        var stopped = false
        val actions = io.github.jeelnadaa.waypoint.ui.settings.CountryActions({ all = it }, { l -> some = l.map { it.file } }, { stopped = true })
        var tiles by androidx.compose.runtime.mutableStateOf(india)
        val none = io.github.jeelnadaa.waypoint.core.routing.AreasState() to io.github.jeelnadaa.waypoint.core.search.SearchAreasState()
        fun country() = io.github.jeelnadaa.waypoint.ui.settings.OfflineCountry.list(tiles, none.first, none.second)
        show(vm) {
            androidx.compose.foundation.lazy.LazyColumn(androidx.compose.ui.Modifier.background(io.github.jeelnadaa.waypoint.core.designsystem.Wp.tokens.surface)) {
                countrySection(country(), tiles, GeoPoint(28.1, 76.6), 50_000_000_000, true, actions)
            }
        }
        compose.onNodeWithText("DOWNLOAD EVERYTHING · 2.0 GB", ignoreCase = true).performClick()
        assertThat(all).isEqualTo("india")
        compose.onNodeWithText("You are on mobile data. Wi-Fi is better for this.").assertIsDisplayed()
        compose.onNodeWithText("Buildings around you").performClick()
        assertThat(some).containsExactly(sq.file)
        compose.onRoot().captureRoboImage("src/test/screenshots/offline_country_street.png")

        tiles = india.copy(files = mapOf(sq2.file to java.io.File(sq2.file)), queue = india.maps[0].parts + sq, current = 700_000_000)
        assertThat(country().single().percent).isEqualTo(50)
        compose.onNodeWithText("50% · 1.0 GB to go").assertIsDisplayed()
        compose.onNodeWithText("Downloading · 43%").assertIsDisplayed()
        compose.onNodeWithContentDescription("Stop Map").performClick()
        assertThat(stopped).isTrue()
        compose.onRoot().captureRoboImage("src/test/screenshots/offline_country_loading_street.png")

        tiles = india.copy(files = (india.maps[0].parts + sq + sq2).associate { it.file to java.io.File(it.file) })
        assertThat(country().single().complete).isTrue()
        compose.onNodeWithText("Everything is on your phone.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Remove Map").assertIsDisplayed()
    }

    @Test fun aCountryIsReadyOnlyWithItsRoadsAndPlaces() {
        val files = (india.maps[0].parts + sq + sq2).associate { it.file to java.io.File(it.file) }
        val road = io.github.jeelnadaa.waypoint.core.routing.RoutingArea("india", "India", listOf(68.0, 6.5, 97.5, 35.7), 2, "3.9.2", tarSize = 9, tarSha256 = "",
            parts = listOf(io.github.jeelnadaa.waypoint.core.routing.TilePart("a", 1_000_000_000, "")))
        fun country(e: io.github.jeelnadaa.waypoint.core.routing.AreaEntry) = io.github.jeelnadaa.waypoint.ui.settings.OfflineCountry.list(
            india.copy(files = files), io.github.jeelnadaa.waypoint.core.routing.AreasState(entries = listOf(e, e.copy(area = road.copy(id = "monaco")))), io.github.jeelnadaa.waypoint.core.search.SearchAreasState()).single()
        assertThat(country(io.github.jeelnadaa.waypoint.core.routing.AreaEntry(road, null)).left).isEqualTo(1_000_000_000)
        assertThat(country(io.github.jeelnadaa.waypoint.core.routing.AreaEntry(road, 1)).complete).isFalse()
        assertThat(country(io.github.jeelnadaa.waypoint.core.routing.AreaEntry(road, 2)).complete).isTrue()
        with(country(io.github.jeelnadaa.waypoint.core.routing.AreaEntry(road, null, progress = 0.25f))) {
            assertThat(downloading).isTrue()
            assertThat(left).isEqualTo(750_000_000)
        }
    }

    /** Everything on the phone, all of it in an older version than the lists have. */
    private fun oldDownloads(): AppUiState {
        val road = io.github.jeelnadaa.waypoint.core.routing.RoutingArea("india", "India", listOf(68.0, 6.5, 97.5, 35.7), 20261225, "3.9.2", 2_400_000_000, "00",
            listOf(io.github.jeelnadaa.waypoint.core.routing.TilePart("a", 1_100_000_000, "00")))
        val places = io.github.jeelnadaa.waypoint.core.search.SearchArea("india", "India", listOf(68.0, 6.5, 97.5, 35.7), 20261223, 1, 5_130_841, 1_329_000_000, "00",
            listOf(io.github.jeelnadaa.waypoint.core.search.SearchPart("p", 533_000_000, "00")))
        val old = india.maps[0].copy(version = 20261201, parts = listOf(io.github.jeelnadaa.waypoint.core.map.MapPart("basemap-india-20261201.pmtiles.00", 1_500_000_000, "")))
        val oldSquare = "buildings-india-20261116-182-107.pmtiles"
        return AppUiState(
            tiles = india.copy(installedMaps = listOf(old), files = (old.parts.map { it.file } + oldSquare).associateWith { java.io.File(it) }),
            routingAreas = io.github.jeelnadaa.waypoint.core.routing.AreasState(listOf(io.github.jeelnadaa.waypoint.core.routing.AreaEntry(road, 20261221))),
            searchAreas = io.github.jeelnadaa.waypoint.core.search.SearchAreasState(listOf(io.github.jeelnadaa.waypoint.core.search.SearchAreaEntry(places, 20261222))),
            packs = io.github.jeelnadaa.waypoint.core.packs.PacksState(listOf(io.github.jeelnadaa.waypoint.core.packs.PackEntry(
                io.github.jeelnadaa.waypoint.core.packs.PackInfo(io.github.jeelnadaa.waypoint.core.packs.PackKind.VOICE, "outlaw", "Outlaw", version = 3, size = 4_000_000, sha256 = "00", file = "outlaw.zip"), installedVersion = 2))),
        )
    }

    @Test fun everyDownloadHasAnUpdateButtonAndOneButtonUpdatesAll() {
        val vm = viewModel("street")
        var s by androidx.compose.runtime.mutableStateOf(oldDownloads())
        val pressed = mutableListOf<String>()
        val actions = io.github.jeelnadaa.waypoint.ui.settings.CountryActions({ pressed += "country" }, { l -> pressed += l.map { it.file } })
        assertThat(s.dataUpdates.items.map { it.kind.name }).containsExactly("MAP", "BUILDINGS", "ROADS", "PLACES", "PACK").inOrder()
        assertThat(s.dataUpdates.maps.items).hasSize(4)
        show(vm) {
            androidx.compose.foundation.lazy.LazyColumn(androidx.compose.ui.Modifier.background(io.github.jeelnadaa.waypoint.core.designsystem.Wp.tokens.surface)) {
                updatesSection(s.dataUpdates, checking = false, checkFailed = false, metered = false, auto = true, { pressed += "auto $it" }, { pressed += "all" }, { pressed += "check" })
                countrySection(io.github.jeelnadaa.waypoint.ui.settings.OfflineCountry.list(s.tiles, s.routingAreas, s.searchAreas), s.tiles, null, 50_000_000_000, false, actions)
                routingAreasSection(s.routingAreas, { pressed += "roads" }, {}, {})
                searchAreasSection(s.searchAreas, { pressed += "places" }, {}, {})
            }
        }
        compose.onNodeWithText("New versions of: Map, Buildings, Roads, Places, Outlaw").assertIsDisplayed()
        compose.onNodeWithText("UPDATE EVERYTHING · 3.3 GB").performClick()
        compose.onNodeWithContentDescription("Update Map").performClick()
        compose.onNodeWithContentDescription("Update Buildings").performClick() // the square that is here, not the other one
        compose.onNodeWithContentDescription("Update Roads, India").performClick()
        compose.onNodeWithContentDescription("Update Places, India").performClick()
        assertThat(pressed).containsExactly("all", india.maps[0].parts[0].file, sq.file, "roads", "places").inOrder()
        compose.onNodeWithText("New version · 533 MB").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/offline_updates_street.png")

        // Under way: how far, and no button.
        s = s.copy(
            tiles = s.tiles.copy(queue = s.tiles.updates, current = 800_000_000), packs = io.github.jeelnadaa.waypoint.core.packs.PacksState(),
            routingAreas = io.github.jeelnadaa.waypoint.core.routing.AreasState(), searchAreas = io.github.jeelnadaa.waypoint.core.search.SearchAreasState(),
        )
        compose.onNodeWithText("Updating · 47%").assertIsDisplayed()

        // Nothing newer: the lists can be asked for again.
        s = AppUiState()
        compose.onNodeWithText("Everything you downloaded is up to date").assertIsDisplayed()
        compose.onNodeWithText("Check for updates").performClick()
        assertThat(pressed.last()).isEqualTo("check")
    }

    @Test fun aCountryWithEverythingButOlderSaysSoAndAPartlyDownloadedOneStillOffersTheRest() {
        val s = oldDownloads()
        fun country(tiles: io.github.jeelnadaa.waypoint.core.map.OfflineTilesState) = io.github.jeelnadaa.waypoint.ui.settings.OfflineCountry.list(tiles, s.routingAreas, s.searchAreas).single()
        assertThat(country(s.tiles).onlyUpdates).isFalse() // one square was never downloaded
        assertThat(country(s.tiles.copy(files = s.tiles.files + (sq2.file to java.io.File(sq2.file)))).onlyUpdates).isTrue()
    }

    @Test fun theMapTellsAboutUpdatesUntilLater() {
        val vm = viewModel("street")
        var s by androidx.compose.runtime.mutableStateOf(oldDownloads())
        var updated = 0
        var later = 0
        show(vm) { DataUpdatesBanner(s.dataUpdates.maps, { updated++ }, onDismiss = { later++ }) }
        compose.onNodeWithText("Map, Buildings, Roads, Places · 3.3\u00a0GB").assertIsDisplayed()
        compose.onNodeWithText("Update").performClick()
        compose.onNodeWithContentDescription("Later").performClick()
        assertThat(updated to later).isEqualTo(1 to 1)
        compose.onRoot().captureRoboImage("src/test/screenshots/updates_banner_street.png")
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
            androidx.compose.foundation.lazy.LazyColumn(
                androidx.compose.ui.Modifier.background(io.github.jeelnadaa.waypoint.core.designsystem.Wp.tokens.surface),
            ) {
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
        compose.onNodeWithText("World's own").assertIsDisplayed()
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

    @Test fun theWrongSideOfTheRoadIsPointedOut() {
        val vm = viewModel("street")
        val trip = startTrip(vm)
        val app = ApplicationProvider.getApplicationContext<TestWaypointApp>()
        show(vm) { io.github.jeelnadaa.waypoint.ui.home.TripOverlay(it, null, trip, vm) }
        compose.onNodeWithText("Wrong side of the road?").assertDoesNotExist()
        app.graph.navigation.onFix(
            io.github.jeelnadaa.waypoint.core.location.LocationFix(GeoPoint(37.0 + 1.61 * 0.0089932, -122.0), 5f, 0.0, 13.0, 0.0, 2,
                road = io.github.jeelnadaa.waypoint.core.model.RoadSpot(io.github.jeelnadaa.waypoint.core.model.RoadSpot.Kind.ROUTE, against = true)),
        )
        waitFor { vm.state.value.nav?.wrongSide == true }
        compose.onNodeWithText("Wrong side of the road?").assertIsDisplayed()
        compose.onNodeWithText("Turn round when it is safe").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/trip_wrong_side_street.png")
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

    @Test fun tripShowsSpeedLimitLanesAndFasterRouteSwitcher() {
        val vm = viewModel("tactical")
        val km = 0.0089932
        val a = GeoPoint(37.0, -122.0); val b = GeoPoint(37.0 + 2 * km, -122.0); val c = GeoPoint(37.0 + 2 * km, -122.0 - km)
        val m = { type: Int, idx: Int, street: String -> io.github.jeelnadaa.waypoint.core.model.Maneuver(type, "", listOf(street), 0.0, 0.0, idx) }
        val route = io.github.jeelnadaa.waypoint.core.model.Route(
            listOf(io.github.jeelnadaa.waypoint.core.model.RouteLeg(listOf(a, b, c), 3000.0, 600.0, listOf(m(1, 0, "Grand Blvd"), m(15, 1, "Harbor Ave"), m(4, 2, "")))),
            3000.0, 600.0, io.github.jeelnadaa.waypoint.core.model.TravelMode.DRIVE,
            attributes = io.github.jeelnadaa.waypoint.core.model.RouteAttributes(
                listOf(
                    io.github.jeelnadaa.waypoint.core.model.EdgeAttribute(
                        0, 2, speedLimitKmh = 60.0,
                        lanes = listOf(
                            io.github.jeelnadaa.waypoint.core.model.LaneInfo(listOf(io.github.jeelnadaa.waypoint.core.model.LaneDirection.LEFT), active = true),
                            io.github.jeelnadaa.waypoint.core.model.LaneInfo(listOf(io.github.jeelnadaa.waypoint.core.model.LaneDirection.THROUGH), active = false),
                            io.github.jeelnadaa.waypoint.core.model.LaneInfo(listOf(io.github.jeelnadaa.waypoint.core.model.LaneDirection.RIGHT), active = false),
                        ),
                    ),
                ),
            ),
        )
        val fasterAlt = io.github.jeelnadaa.waypoint.core.model.Route(
            listOf(io.github.jeelnadaa.waypoint.core.model.RouteLeg(listOf(a, GeoPoint(37.0 + 1.7 * km, -122.0), GeoPoint(37.0 + 1.7 * km, -122.0 - km), c), 2900.0, 420.0, listOf(m(1, 0, "Expressway"), m(4, 2, "")))),
            2900.0, 420.0, io.github.jeelnadaa.waypoint.core.model.TravelMode.DRIVE,
        )
        val app = ApplicationProvider.getApplicationContext<TestWaypointApp>()
        val stops = listOf(io.github.jeelnadaa.waypoint.core.model.RouteStop(a), io.github.jeelnadaa.waypoint.core.model.RouteStop(c, "Base"))
        app.graph.navigation.start(route, stops, io.github.jeelnadaa.waypoint.core.model.TravelMode.DRIVE, io.github.jeelnadaa.waypoint.core.model.Units.METRIC,
            io.github.jeelnadaa.waypoint.core.voice.VoiceDirector(null, vm.state.value.tokens.lexicon, io.github.jeelnadaa.waypoint.core.model.Units.METRIC),
            alternatives = listOf(fasterAlt))
        app.graph.navigation.onFix(io.github.jeelnadaa.waypoint.core.location.LocationFix(GeoPoint(37.0 + 1.6 * km, -122.0), 5f, 0.0, 15.0, 0.0, 1))
        waitFor { vm.state.value.nav?.guidance?.speedLimitKmh == 60.0 }
        val trip = MapMode.Trip(listOf(PlanStop(null), PlanStop(Place("s", "Base", c))))
        show(vm) { io.github.jeelnadaa.waypoint.ui.home.TripOverlay(it, null, trip, vm) }
        compose.onNodeWithContentDescription("Speed limit 60").assertIsDisplayed()
        compose.onNodeWithContentDescription("Lane guidance").assertIsDisplayed()
        compose.onNodeWithText("Faster route · 3 min faster").assertIsDisplayed()
        compose.onNodeWithContentDescription("Your speed: 0 km/h").assertExists()
        compose.onRoot().captureRoboImage("src/test/screenshots/trip_lanes_speed_tactical.png")
        compose.onNodeWithText("Switch").performClick()
        waitFor { vm.state.value.nav?.route?.durationSeconds == 420.0 }
        vm.endTrip()
    }

    @Test fun offlineSearchSectionShowsSizeAndActions() {
        val vm = viewModel("tactical")
        val sa = io.github.jeelnadaa.waypoint.core.search.SearchArea(
            id = "india", name = "India", bbox = listOf(68.0, 6.5, 97.5, 35.7), version = 20261221,
            format = io.github.jeelnadaa.waypoint.core.search.PlacesDb.FORMAT, count = 4_100_000, size = 600_000_000, sha256 = "00",
            parts = listOf(io.github.jeelnadaa.waypoint.core.search.SearchPart("places-india-20261221.db.gz", 290_000_000, "00")),
        )
        val state = io.github.jeelnadaa.waypoint.core.search.SearchAreasState(
            entries = listOf(io.github.jeelnadaa.waypoint.core.search.SearchAreaEntry(sa, installedVersion = null)),
        )
        var installed: String? = null
        show(vm) {
            androidx.compose.foundation.lazy.LazyColumn(
                androidx.compose.ui.Modifier.background(io.github.jeelnadaa.waypoint.core.designsystem.Wp.tokens.surface),
            ) {
                searchAreasSection(state, { installed = it.area.id }, {}, {})
            }
        }
        compose.onNodeWithText("PLACES").assertIsDisplayed()
        compose.onNodeWithText("Download · 290 MB").assertIsDisplayed()
        compose.onNodeWithText("India").performClick()
        assertThat(installed).isEqualTo("india")
        compose.onRoot().captureRoboImage("src/test/screenshots/offline_search_tactical.png")
    }

    @Test fun plannerShowsRouteAlternativesAndEtaDeltas() {
        val vm = viewModel("tactical")
        val a = GeoPoint(37.0, -122.0); val b = GeoPoint(37.01, -122.01); val c = GeoPoint(37.02, -122.02)
        val fastManeuver = io.github.jeelnadaa.waypoint.core.model.Maneuver(1, "", listOf("Expressway"), 6200.0, 600.0, 0)
        val scenicManeuver = io.github.jeelnadaa.waypoint.core.model.Maneuver(1, "", listOf("Coast Rd"), 7800.0, 900.0, 0)
        val fast = io.github.jeelnadaa.waypoint.core.model.Route(
            listOf(io.github.jeelnadaa.waypoint.core.model.RouteLeg(listOf(a, b, c), 6200.0, 600.0, listOf(fastManeuver))),
            6200.0, 600.0, io.github.jeelnadaa.waypoint.core.model.TravelMode.DRIVE,
        )
        val scenic = io.github.jeelnadaa.waypoint.core.model.Route(
            listOf(io.github.jeelnadaa.waypoint.core.model.RouteLeg(listOf(a, GeoPoint(37.01, -122.02), c), 7800.0, 900.0, listOf(scenicManeuver))),
            7800.0, 900.0, io.github.jeelnadaa.waypoint.core.model.TravelMode.DRIVE,
        )
        val mode = MapMode.Planning(
            stops = listOf(PlanStop(null), PlanStop(Place("d", "Base", c))),
            mode = io.github.jeelnadaa.waypoint.core.model.TravelMode.DRIVE,
            routes = listOf(fast, scenic),
            selected = 0,
        )
        show(vm) { io.github.jeelnadaa.waypoint.ui.home.PlannerOverlay(it, mode, vm) }
        compose.onNodeWithText("via Expressway · Fastest").assertIsDisplayed()
        compose.onNodeWithText("via Coast Rd · +5 min").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/planner_deltas_tactical.png")
    }

    @Test fun hudShowsSpeedLimitAndHeatMeter() {
        val vm = viewModel("tactical")
        val km = 0.0089932
        val a = GeoPoint(37.0, -122.0); val b = GeoPoint(37.0 + 2 * km, -122.0); val c = GeoPoint(37.0 + 2 * km, -122.0 - km)
        val m = { type: Int, idx: Int, street: String -> io.github.jeelnadaa.waypoint.core.model.Maneuver(type, "", listOf(street), 0.0, 0.0, idx) }
        val route = io.github.jeelnadaa.waypoint.core.model.Route(
            listOf(io.github.jeelnadaa.waypoint.core.model.RouteLeg(listOf(a, b, c), 3000.0, 300.0, listOf(m(1, 0, "Grand Blvd"), m(15, 1, "Harbor Ave"), m(4, 2, "")))),
            3000.0, 300.0, io.github.jeelnadaa.waypoint.core.model.TravelMode.DRIVE,
            attributes = io.github.jeelnadaa.waypoint.core.model.RouteAttributes(
                listOf(io.github.jeelnadaa.waypoint.core.model.EdgeAttribute(0, 2, speedLimitKmh = 60.0)),
            ),
        )
        val app = ApplicationProvider.getApplicationContext<TestWaypointApp>()
        val stops = listOf(io.github.jeelnadaa.waypoint.core.model.RouteStop(a), io.github.jeelnadaa.waypoint.core.model.RouteStop(c, "Base"))
        app.graph.navigation.start(route, stops, io.github.jeelnadaa.waypoint.core.model.TravelMode.DRIVE, io.github.jeelnadaa.waypoint.core.model.Units.METRIC,
            io.github.jeelnadaa.waypoint.core.voice.VoiceDirector(null, vm.state.value.tokens.lexicon, io.github.jeelnadaa.waypoint.core.model.Units.METRIC))
        // Sustained speeding > 5 km/h over 60 km/h raises the heat meter.
        app.nowMs = 1_000L
        try {
            app.graph.navigation.onFix(io.github.jeelnadaa.waypoint.core.location.LocationFix(GeoPoint(37.0 + 0.5 * km, -122.0), 5f, 0.0, 23.0, 0.0, 1_000L))
            app.nowMs = 6_500L
            app.graph.navigation.onFix(io.github.jeelnadaa.waypoint.core.location.LocationFix(GeoPoint(37.0 + 0.6 * km, -122.0), 5f, 0.0, 23.0, 0.0, 6_500L))
            waitFor { (vm.state.value.nav?.heatLevel ?: 0) > 0 }
        } finally {
            app.nowMs = null
        }
        val trip = MapMode.Trip(listOf(PlanStop(null), PlanStop(Place("s", "Base", c))), hud = true)
        show(vm) { io.github.jeelnadaa.waypoint.ui.home.TripOverlay(it, null, trip, vm) }
        compose.onNodeWithContentDescription("Speed limit 60").assertIsDisplayed()
        compose.onNodeWithText("HEAT").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/hud_heat_tactical.png")
        vm.endTrip()
    }

    @Test fun allDownloadableThemesLoadWithFontsAndTokens() {
        val ctx = ApplicationProvider.getApplicationContext<TestWaypointApp>()
        val repo = io.github.jeelnadaa.waypoint.core.themes.ThemeRepository(
            ctx.assets,
            appVersion = 999,
            downloaded = java.io.File("../packs/themes"),
        )
        val all = kotlinx.coroutines.runBlocking { repo.all() }
        assertThat(all.map { it.id }).containsAtLeast("tactical", "street", "frontier", "neon", "blockworld", "retro", "fantasy", "ashlands", "inkblade", "deeporbit", "blacktide")
        all.forEach { pack ->
            val tokens = pack.toTokens(ctx.assets)
            assertThat(tokens.displayBold).isNotNull()
            assertThat(pack.styleUriFor(night = true)).contains(".json")
            assertThat(pack.styleUriFor(night = false)).contains(".json")
        }
    }

    @Test fun multiStopPlannerHasDragHandlesAndReordersStops() {
        val vm = viewModel("tactical")
        val a = GeoPoint(37.0, -122.0)
        val cafe = Place("c", "Corner Cafe", GeoPoint(37.01, -122.01), category = "Cafe")
        val shop = Place("s", "Book Shop", GeoPoint(37.02, -122.02), category = "Shop")
        val dest = Place("d", "Base", GeoPoint(37.03, -122.03))
        vm.planTo(dest)
        vm.addStop(cafe)
        vm.addStop(shop)
        waitFor { (vm.state.value.mapMode as? MapMode.Planning)?.stops?.size == 4 }
        // Reordering via moveStopTo swaps stops cleanly and clears pass-through at boundaries.
        vm.moveStopTo(1, 2)
        waitFor {
            val st = (vm.state.value.mapMode as? MapMode.Planning)?.stops
            st?.getOrNull(1)?.place?.name == "Book Shop" && st.getOrNull(2)?.place?.name == "Corner Cafe"
        }
        val mode = vm.state.value.mapMode as MapMode.Planning
        val fast = io.github.jeelnadaa.waypoint.core.model.Route(
            listOf(
                io.github.jeelnadaa.waypoint.core.model.RouteLeg(listOf(a, shop.point), 2200.0, 300.0, emptyList()),
                io.github.jeelnadaa.waypoint.core.model.RouteLeg(listOf(shop.point, cafe.point), 1800.0, 240.0, emptyList()),
                io.github.jeelnadaa.waypoint.core.model.RouteLeg(listOf(cafe.point, dest.point), 1500.0, 180.0, emptyList()),
            ),
            5500.0, 720.0, io.github.jeelnadaa.waypoint.core.model.TravelMode.DRIVE,
        )
        show(vm) { io.github.jeelnadaa.waypoint.ui.home.PlannerOverlay(it, mode.copy(routes = listOf(fast), loading = false, error = null), vm) }
        compose.onNodeWithText("Book Shop").assertIsDisplayed()
        compose.onNodeWithText("Corner Cafe").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/planner_multistop_tactical.png")
    }

    @Test fun multiStopTripShowsNextStopAndOverallMetrics() {
        val vm = viewModel("tactical")
        val km = 0.0089932
        val a = GeoPoint(37.0, -122.0)
        val b = GeoPoint(37.0 + km, -122.0)
        val c = GeoPoint(37.0 + 3 * km, -122.0)
        val m = { type: Int, idx: Int, street: String -> io.github.jeelnadaa.waypoint.core.model.Maneuver(type, "", listOf(street), 0.0, 0.0, idx) }
        val route = io.github.jeelnadaa.waypoint.core.model.Route(
            listOf(
                io.github.jeelnadaa.waypoint.core.model.RouteLeg(listOf(a, b), 1000.0, 120.0, listOf(m(1, 0, "Main St"), m(4, 1, ""))),
                io.github.jeelnadaa.waypoint.core.model.RouteLeg(listOf(b, c), 2000.0, 360.0, listOf(m(1, 0, "Market Rd"), m(4, 1, ""))),
            ),
            3000.0, 480.0, io.github.jeelnadaa.waypoint.core.model.TravelMode.DRIVE,
        )
        val app = ApplicationProvider.getApplicationContext<TestWaypointApp>()
        val stops = listOf(
            io.github.jeelnadaa.waypoint.core.model.RouteStop(a),
            io.github.jeelnadaa.waypoint.core.model.RouteStop(b, "Corner Cafe"),
            io.github.jeelnadaa.waypoint.core.model.RouteStop(c, "Base"),
        )
        app.graph.navigation.start(route, stops, io.github.jeelnadaa.waypoint.core.model.TravelMode.DRIVE, io.github.jeelnadaa.waypoint.core.model.Units.METRIC,
            io.github.jeelnadaa.waypoint.core.voice.VoiceDirector(null, vm.state.value.tokens.lexicon, io.github.jeelnadaa.waypoint.core.model.Units.METRIC))
        app.graph.navigation.onFix(io.github.jeelnadaa.waypoint.core.location.LocationFix(GeoPoint(37.0 + 0.5 * km, -122.0), 5f, 0.0, 12.0, 0.0, 1))
        waitFor { vm.state.value.nav?.guidance != null }
        val trip = MapMode.Trip(listOf(PlanStop(null), PlanStop(Place("c", "Corner Cafe", b)), PlanStop(Place("d", "Base", c))))
        show(vm) { io.github.jeelnadaa.waypoint.ui.home.TripOverlay(it, null, trip, vm) }
        compose.onNodeWithText("CHECKPOINT · Corner Cafe").assertIsDisplayed()
        compose.onNodeWithText("Overall ·", substring = true).assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/trip_multistop_tactical.png")
        vm.endTrip()
    }

    @Test fun theQuickSheetSwitchesWorldAndVoiceInTheMiddleOfATrip() {
        val vm = viewModel("tactical")
        val trip = startTrip(vm)
        show(vm) { s ->
            io.github.jeelnadaa.waypoint.ui.home.TripOverlay(s, null, trip, vm)
            if (s.quickOpen) io.github.jeelnadaa.waypoint.ui.home.QuickSheet(s, vm)
        }
        compose.onNodeWithContentDescription("World, voice and map").performClick()
        waitFor { vm.state.value.quickOpen }
        compose.onNodeWithText("Live traffic").assertExists()
        compose.onNodeWithText("Share arrival time").assertIsDisplayed()
        compose.onNodeWithText("Saloon at ", substring = true).assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/quick_trip_tactical.png")
        compose.onNodeWithText("Frontier").performClick()
        waitFor { vm.state.value.theme?.id == "frontier" }
        assertThat(vm.state.value.nav).isNotNull() // guidance goes on
        assertThat(vm.state.value.screen).isEqualTo(Screen.Map)
        assertThat(vm.back()).isTrue() // closes the sheet, not the trip
        assertThat(vm.state.value.quickOpen).isFalse()
        assertThat(vm.state.value.nav).isNotNull()
        compose.onNodeWithText("BOUNTY · Saloon").assertIsDisplayed() // Frontier's words at once
        vm.endTrip()
    }

    @Test fun recalibratingShowsWhatGpsAndCompassSay() {
        val vm = viewModel("street")
        fun player(accuracy: Float, unsure: Boolean) = io.github.jeelnadaa.waypoint.core.location.PlayerState(
            io.github.jeelnadaa.waypoint.core.location.LocationFix(GeoPoint(22.72, 75.88), accuracy, null, 0.0, 0.0, 1),
            io.github.jeelnadaa.waypoint.core.location.HeadingState(0.0, io.github.jeelnadaa.waypoint.core.location.HeadingSource.COMPASS, 60.0, unsure),
        )
        var shown by androidx.compose.runtime.mutableStateOf(player(60f, true))
        show(vm) { s -> s.calibration?.let { io.github.jeelnadaa.waypoint.ui.home.PositionSheet(it, shown, io.github.jeelnadaa.waypoint.core.model.Units.METRIC, vm::recalibrate, vm::closeCalibration) } }
        vm.recalibrate()
        waitFor { vm.state.value.calibration != null }
        compose.onNodeWithText("Finding you again").assertIsDisplayed()
        compose.onNodeWithText("Waiting for a fresh position").assertIsDisplayed()
        compose.onNodeWithText("figure 8", substring = true).assertIsDisplayed()
        shown = player(6f, false)
        compose.onNodeWithText("Accurate to 6 m").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/recalibrate_street.png")
        assertThat(vm.back()).isTrue()
        assertThat(vm.state.value.calibration).isNull()
    }

    @Test fun trafficWithoutAKeySaysWhereToGetOne() {
        val vm = viewModel("tactical")
        vm.setTrafficEnabled(true)
        assertThat(vm.state.value.message).isEqualTo("Needs a free TomTom key. Add it in Settings.")
        vm.dismissMessage()
        show(vm) { io.github.jeelnadaa.waypoint.ui.home.BrowseOverlay(it, null, vm, {}) }
        compose.onRoot().captureRoboImage("src/test/screenshots/browse_tactical.png")
    }

    private val hoursPlace = Place(
        "osm:1", "Karim's", GeoPoint(28.6494, 77.2336), "Gali Kababian, Jama Masjid, Delhi", category = "Restaurant", icon = "restaurant", phone = "+91 11 2326 4981",
    )
    private val hoursDetails = io.github.jeelnadaa.waypoint.core.search.PlaceDetails(
        website = "https://www.karimhoteldelhi.com/", hours = io.github.jeelnadaa.waypoint.core.search.OpeningHours.parse("24/7"),
        cuisine = "Mughlai, Indian", takeaway = true, wheelchair = true,
    )

    @Test fun placePageShowsHoursPhoneWebsiteAndDirections() {
        val vm = viewModel("street")
        show(vm) { s -> io.github.jeelnadaa.waypoint.ui.home.PlaceSheet(s.copy(details = hoursDetails), null, MapMode.PlaceSelected(hoursPlace), vm) }
        compose.onNodeWithText("Karim's").assertIsDisplayed()
        compose.onNodeWithText("Open 24 hours").assertIsDisplayed()
        compose.onNodeWithText("Call").assertIsDisplayed()
        compose.onNodeWithText("Gali Kababian, Jama Masjid, Delhi").assertIsDisplayed()
        compose.onNodeWithText("karimhoteldelhi.com").assertExists()
        compose.onNodeWithText("Takeaway · Wheelchair access").assertExists()
        compose.onRoot().captureRoboImage("src/test/screenshots/place_street.png")
    }

    @Test fun placePageLooksDifferentInEveryWorld() {
        val ctx = ApplicationProvider.getApplicationContext<TestWaypointApp>()
        val vm = viewModel("tactical")
        val all = kotlinx.coroutines.runBlocking {
            io.github.jeelnadaa.waypoint.core.themes.ThemeRepository(ctx.assets, 999, java.io.File("../packs/themes")).all()
        }
        var tokens by androidx.compose.runtime.mutableStateOf(vm.state.value.tokens)
        compose.setContent {
            val s by vm.state.collectAsState()
            WaypointTheme(tokens) { io.github.jeelnadaa.waypoint.ui.home.PlaceSheet(s.copy(details = hoursDetails), null, MapMode.PlaceSelected(hoursPlace), vm) }
        }
        all.forEach { pack ->
            tokens = pack.toTokens(ctx.assets)
            compose.waitForIdle()
            compose.onNodeWithText("Karim's").assertIsDisplayed()
            compose.onRoot().captureRoboImage("src/test/screenshots/place_${pack.id}.png")
        }
        assertThat(all.map { it.manifest.ui.corners }.toSet()).containsExactly("cut", "round", "notch", "pixel")
    }

    @Test fun aCategoryShowsItsPlacesAndPickingOneCanGoBackToTheList() {
        val vm = viewModel("tactical")
        val near = GeoPoint(28.63, 77.22)
        val places = listOf(
            Place("a", "Indian Oil", GeoPoint(28.632, 77.221), "Janpath", "Fuel", "fuel"),
            Place("b", "Bharat Petroleum", GeoPoint(28.64, 77.23), "Barakhamba Road", "Fuel", "fuel"),
        )
        vm.showResults("petrol", places)
        val mode = vm.state.value.mapMode as MapMode.Results
        assertThat(mode.places).hasSize(2)
        show(vm) { io.github.jeelnadaa.waypoint.ui.home.ResultsOverlay(it, null, mode.copy(category = io.github.jeelnadaa.waypoint.core.search.PlaceCategory.FUEL, near = near), vm) }
        compose.onNodeWithText("Fuel · Janpath").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/results_tactical.png")
        compose.onNodeWithText("Bharat Petroleum").performClick()
        assertThat((vm.state.value.mapMode as MapMode.PlaceSelected).place.id).isEqualTo("b")
        vm.back()
        assertThat((vm.state.value.mapMode as MapMode.Results).places).hasSize(2)
    }

    private val pumps = listOf(
        Place("a", "Indian Oil", GeoPoint(28.632, 77.221), "Janpath", "Fuel", "fuel", osm = 11),
        Place("b", "Bharat Petroleum", GeoPoint(28.64, 77.23), "Barakhamba Road", "Fuel", "fuel", osm = 21),
        Place("c", "HP Petrol Pump", GeoPoint(28.65, 77.24), "Ring Road", "Fuel", "fuel"),
    )

    @Test fun resultsSayWhatIsOpenAndGiveDirectionsInOneTap() {
        val vm = viewModel("street")
        val always = io.github.jeelnadaa.waypoint.core.search.OpeningHours.parse("24/7")!!
        val never = io.github.jeelnadaa.waypoint.core.search.OpeningHours.parse("Mo-Su off")
        val mode = MapMode.Results(
            category = io.github.jeelnadaa.waypoint.core.search.PlaceCategory.FUEL, near = GeoPoint(28.63, 77.22), places = pumps,
            area = Place("x", "Connaught Place", GeoPoint(28.63, 77.22)), hours = mapOf("a" to always) + (never?.let { mapOf("b" to it) } ?: emptyMap()),
        )
        assertThat(mode.shown()).hasSize(3)
        assertThat(mode.copy(openOnly = true).shown().map { it.id }).containsExactly("a") // unknown is never called open
        show(vm) { io.github.jeelnadaa.waypoint.ui.home.ResultsOverlay(it, null, mode, vm) }
        compose.onNodeWithText("Open 24 hours · Fuel · Janpath").assertIsDisplayed()
        compose.onNodeWithText("Open now").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/results_open_street.png")
        compose.onNodeWithContentDescription("Directions to Indian Oil").performClick()
        assertThat((vm.state.value.mapMode as MapMode.Planning).destination!!.id).isEqualTo("a")
    }

    @Test fun aStopOfAKindIsLookedForOnTheWay() {
        val vm = viewModel("tactical")
        val trip = startTrip(vm)
        val way = listOf(
            io.github.jeelnadaa.waypoint.core.search.PlaceAhead(pumps[1], 2_400.0, 20.0),
            io.github.jeelnadaa.waypoint.core.search.PlaceAhead(pumps[0], 7_100.0, 350.0),
        )
        show(vm) { SearchScreen(it.copy(mapMode = trip), null, vm, SearchTarget.STOP, "fuel station", onTheWay = { way }) }
        compose.waitUntil(5_000) { ShadowLooper.idleMainLooper(); compose.onAllNodes(androidx.compose.ui.test.hasText("Bharat Petroleum")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("ON YOUR WAY").assertIsDisplayed()
        compose.onNodeWithText("in 2.4 km · on the route", substring = true).assertIsDisplayed()
        compose.onNodeWithText("in 7.1 km · 350 m off the route", substring = true).assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/search_on_the_way_tactical.png")
        vm.endTrip()
    }

    @Test fun sharedTextOpensThePlaceOrASearch() {
        val vm = viewModel("tactical")
        vm.openShared("India Gate\nhttps://maps.google.com/?q=28.6129,77.2295")
        waitFor { vm.state.value.mapMode is MapMode.PlaceSelected }
        (vm.state.value.mapMode as MapMode.PlaceSelected).place.let {
            assertThat(it.name).isEqualTo("India Gate")
            assertThat(it.point).isEqualTo(GeoPoint(28.6129, 77.2295))
        }
        vm.openShared("28.5355, 77.3910")
        waitFor { (vm.state.value.mapMode as? MapMode.PlaceSelected)?.place?.name == "Shared location" }
        vm.handleGeoIntent("https://maps.google.com/?q=India+Gate")
        waitFor { vm.state.value.screen == Screen.Search(SearchTarget.DESTINATION, "India Gate") }
        vm.openShared("https://example.com/hello")
        waitFor { vm.state.value.message == "No place found in that link." }
    }

    @Test fun theCarIsRememberedAfterADriveAndForgottenWhenItLeaves() {
        val vm = viewModel("tactical")
        val app = ApplicationProvider.getApplicationContext<TestWaypointApp>()
        startTrip(vm)
        vm.endTrip() // given up on the way: the car is still moving
        assertThat(vm.state.value.saved.none { it.kind == SavedPlaceKind.PARKED }).isTrue()
        startTrip(vm)
        val end = app.graph.navigation.state.value!!.route.points.last()
        app.graph.navigation.onFix(io.github.jeelnadaa.waypoint.core.location.LocationFix(end, 5f, 270.0, 3.0, 0.0, 60_000))
        waitFor { vm.state.value.nav?.guidance?.arrived == true }
        vm.endTrip()
        waitFor { vm.state.value.saved.any { it.kind == SavedPlaceKind.PARKED } }
        val car = vm.state.value.saved.first()
        assertThat(car.point).isEqualTo(end)
        vm.selectSaved(car)
        val place = (vm.state.value.mapMode as MapMode.PlaceSelected).place
        assertThat(place.name).isEqualTo("Parked car")
        vm.planTo(place)
        assertThat((vm.state.value.mapMode as MapMode.Planning).mode).isEqualTo(io.github.jeelnadaa.waypoint.core.model.TravelMode.WALK)
        show(vm) { SavedPlacesScreen(it, vm) }
        compose.onNodeWithText("Parked car").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/saved_parked_tactical.png")
        kotlinx.coroutines.runBlocking { app.graph.places.deleteKind(SavedPlaceKind.PARKED) }
        waitFor { vm.state.value.saved.isEmpty() }
    }

    @Test fun moreKindsOfPlacesUnfoldOnRequest() {
        val vm = viewModel("street")
        show(vm) { SearchScreen(it, null, vm, SearchTarget.DESTINATION) }
        compose.onNodeWithText("Temples").assertDoesNotExist()
        compose.onNodeWithContentDescription("Speak to search").assertIsDisplayed()
        compose.onNodeWithText("More kinds of places").performClick()
        compose.onNodeWithText("Temples").assertExists()
        compose.onNodeWithText("Post offices").assertExists()
        compose.onRoot().captureRoboImage("src/test/screenshots/search_kinds_street.png")
    }

    private val gate = Place("gate", "India Gate", GeoPoint(28.6129, 77.2295))
    private val fort = Place("fort", "Red Fort", GeoPoint(28.6562, 77.2410))
    private fun plan(vm: MainViewModel) = vm.state.value.mapMode as MapMode.Planning

    @Test fun theStartCanBeAnyPlace() {
        val vm = viewModel("tactical")
        vm.planTo(fort)
        assertThat(plan(vm).stops.first().isMyPosition).isTrue()
        show(vm) { if (it.screen is Screen.Search) SearchScreen(it, null, vm, (it.screen as Screen.Search).target, row = (it.screen as Screen.Search).row) else io.github.jeelnadaa.waypoint.ui.home.PlannerOverlay(it, it.mapMode as MapMode.Planning, vm, gate.point) }
        compose.onNodeWithText("Your position").performClick()
        assertThat(vm.state.value.screen).isEqualTo(Screen.Search(SearchTarget.ROW, row = 0))
        compose.onNodeWithText("Choose on the map").performClick()
        compose.onNodeWithText("Tap the place on the map").assertIsDisplayed()
        // A tap on a shop or landmark answers the question instead of adding a stop.
        vm.onFeatureClick(io.github.jeelnadaa.waypoint.core.map.TappedFeature("Lodhi Garden", "Park", GeoPoint(28.5931, 77.2197)))
        assertThat(plan(vm).stops.map { it.place?.name }).containsExactly("Lodhi Garden", "Red Fort").inOrder()
        assertThat(plan(vm).choosing).isNull()
        // Driving off is offered only from where the phone is.
        compose.onNodeWithText("Go from your position instead").performClick()
        assertThat(plan(vm).stops.first().isMyPosition).isTrue()
    }

    @Test fun distanceBetweenAnyTwoPlaces() {
        val vm = viewModel("street")
        vm.selectPlace(gate)
        show(vm) {
            when (val m = it.mapMode) {
                is MapMode.PlaceSelected -> io.github.jeelnadaa.waypoint.ui.home.PlaceSheet(it, null, m, vm)
                is MapMode.Planning -> io.github.jeelnadaa.waypoint.ui.home.PlannerOverlay(it, m.copy(loading = false, error = null, routes = listOf(io.github.jeelnadaa.waypoint.core.model.Route(
                    listOf(io.github.jeelnadaa.waypoint.core.model.RouteLeg(listOf(gate.point, fort.point), 6400.0, 1080.0, emptyList())), 6400.0, 1080.0, io.github.jeelnadaa.waypoint.core.model.TravelMode.DRIVE))), vm)
                else -> Unit
            }
        }
        compose.onNodeWithText("Distance").performClick()
        val asked = vm.state.value.screen as Screen.Search
        assertThat(asked.target).isEqualTo(SearchTarget.DISTANCE)
        assertThat(asked.from!!.name).isEqualTo("India Gate")
        compose.onRoot().captureRoboImage("src/test/screenshots/place_distance_street.png")
        vm.planBetween(asked.from!!, fort)
        assertThat(plan(vm).straightMeters(null)!!).isWithin(50.0).of(4_944.0)
        compose.onNodeWithText("4.9 km in a straight line").assertIsDisplayed()
        compose.onNodeWithText("6.4 km", substring = true).assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/test/screenshots/planner_distance_street.png")
    }

    @Test fun pickingAStopOnTheMapAddsItAndBackOnlyCancelsThePicking() {
        val vm = viewModel("tactical")
        vm.planTo(fort)
        vm.chooseOnMap(MapMode.Planning.NEW_STOP)
        vm.back()
        assertThat(plan(vm).choosing).isNull()
        assertThat(plan(vm).stops).hasSize(2)
        vm.chooseOnMap(MapMode.Planning.NEW_STOP)
        vm.onMapClick(gate.point)
        assertThat(plan(vm).stops.map { it.place?.point }).containsExactly(null, gate.point, fort.point).inOrder()
        // The same place once more is a stop like any other.
        vm.addStop(plan(vm).stops[1].place!!)
        assertThat(plan(vm).stops).hasSize(4)
    }

    @Test fun plannerOffersTheBestOrderOnlyWhenItHelps() {
        val vm = viewModel("tactical")
        fun at(x: Double, name: String) = PlanStop(Place(name, name, GeoPoint(28.6, 77.2 + x / 100)))
        vm.planTo(at(4.0, "End").place!!)
        val start = MapMode.Planning(listOf(at(0.0, "Start"), at(3.0, "Far"), at(1.0, "Near"), at(4.0, "End")), io.github.jeelnadaa.waypoint.core.model.TravelMode.DRIVE)
        assertThat(vm.canImproveOrder(start.stops)).isTrue()
        assertThat(vm.canImproveOrder(listOf(start.stops[0], start.stops[2], start.stops[1], start.stops[3]))).isFalse()
        show(vm) { io.github.jeelnadaa.waypoint.ui.home.PlannerOverlay(it, start, vm) }
        compose.onNodeWithText("Put stops in the best order").assertIsDisplayed()
    }

    @Test fun plannerShowsLiveTrafficAndRouteOptions() {
        val vm = viewModel("street")
        val a = GeoPoint(28.6, 77.2); val c = GeoPoint(28.62, 77.22)
        fun route(street: String, seconds: Double, delay: Double) = io.github.jeelnadaa.waypoint.core.model.Route(
            listOf(io.github.jeelnadaa.waypoint.core.model.RouteLeg(listOf(a, c), 6200.0, seconds, listOf(io.github.jeelnadaa.waypoint.core.model.Maneuver(1, "", listOf(street), 6200.0, seconds, 0)))),
            6200.0, seconds, io.github.jeelnadaa.waypoint.core.model.TravelMode.DRIVE,
            traffic = io.github.jeelnadaa.waypoint.core.model.RouteTraffic(seconds, delay),
        )
        val mode = MapMode.Planning(listOf(PlanStop(null), PlanStop(Place("d", "India Gate", c))), io.github.jeelnadaa.waypoint.core.model.TravelMode.DRIVE,
            routes = listOf(route("Janpath", 900.0, 0.0), route("Ring Road", 1500.0, 540.0)))
        show(vm) { io.github.jeelnadaa.waypoint.ui.home.PlannerOverlay(it, mode, vm) }
        compose.onNodeWithText("No traffic delays").assertIsDisplayed()
        compose.onNodeWithText("9 min slower because of traffic").assertIsDisplayed()
        compose.onNodeWithContentDescription("Route options").performClick()
        compose.onNodeWithText("Avoid tolls").performClick()
        waitFor { vm.state.value.settings?.routeOptions?.avoidTolls == true }
        compose.onRoot().captureRoboImage("src/test/screenshots/planner_traffic_street.png")
    }

    @Test fun launcherLogoRendersCleanly() {
        val ctx = ApplicationProvider.getApplicationContext<TestWaypointApp>()
        val size = 256
        val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        val bg = androidx.core.content.ContextCompat.getDrawable(ctx, io.github.jeelnadaa.waypoint.R.drawable.ic_launcher_background)!!
        val fg = androidx.core.content.ContextCompat.getDrawable(ctx, io.github.jeelnadaa.waypoint.R.drawable.ic_launcher_foreground)!!
        bg.setBounds(0, 0, size, size); bg.draw(canvas)
        fg.setBounds(0, 0, size, size); fg.draw(canvas)
        val out = java.io.File("src/test/screenshots/logo_preview.png")
        out.parentFile?.mkdirs()
        out.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        assertThat(out.length()).isGreaterThan(500L)
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onRoot() = onNode(androidx.compose.ui.test.isRoot())
}
