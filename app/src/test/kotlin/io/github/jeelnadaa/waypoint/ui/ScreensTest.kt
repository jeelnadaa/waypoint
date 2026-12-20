package io.github.jeelnadaa.waypoint.ui

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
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

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onRoot() = onNode(androidx.compose.ui.test.isRoot())
}
