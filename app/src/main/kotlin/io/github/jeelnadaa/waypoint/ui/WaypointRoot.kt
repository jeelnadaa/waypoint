package io.github.jeelnadaa.waypoint.ui

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.jeelnadaa.waypoint.core.designsystem.Wp
import io.github.jeelnadaa.waypoint.core.location.PositionProblem
import io.github.jeelnadaa.waypoint.core.designsystem.WaypointTheme
import io.github.jeelnadaa.waypoint.ui.home.HomeScreen
import io.github.jeelnadaa.waypoint.ui.saved.SavedPlacesScreen
import io.github.jeelnadaa.waypoint.ui.search.SearchScreen
import io.github.jeelnadaa.waypoint.ui.settings.OfflineMapsScreen
import io.github.jeelnadaa.waypoint.ui.settings.SettingsScreen
import io.github.jeelnadaa.waypoint.ui.world.WorldPickerScreen

/** Clock and battery stay readable: dark on a light map or world, white on a dark one. */
@Composable
private fun SystemBars(state: AppUiState) {
    val window = androidx.activity.compose.LocalActivity.current?.window ?: return
    val view = androidx.compose.ui.platform.LocalView.current
    val lightWorld = Wp.tokens.surface.luminance() > 0.5f
    val mode = state.mapMode
    val lightTop = when {
        state.screen != Screen.Map || (mode is MapMode.Trip && mode.hud) -> lightWorld
        state.settings?.satellite == true -> false
        else -> !state.mapIsNight
    }
    androidx.compose.runtime.SideEffect {
        androidx.core.view.WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = lightTop
            isAppearanceLightNavigationBars = lightWorld
        }
    }
}

@Composable
fun WaypointRoot(vm: MainViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val player by vm.player.collectAsStateWithLifecycle()
    val activity = androidx.activity.compose.LocalActivity.current
    /** The question was asked for by pressing the button, not by the app itself. */
    var asked by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        vm.onLocationPermission(result.values.any { it })
        // Android stops asking after two refusals; then only its own settings page can change it.
        if (asked && result[Manifest.permission.ACCESS_FINE_LOCATION] != true && activity?.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION) == false) {
            runCatching { activity.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", activity.packageName, null))) }
        }
        asked = false
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    val locationSettings = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { vm.checkPosition() }
    androidx.lifecycle.compose.LifecycleResumeEffect(vm) {
        vm.checkPosition()
        onPauseOrDispose { }
    }
    LaunchedEffect(state.ready, state.screen) {
        if (state.ready && state.screen == Screen.Map && !state.locationGranted) {
            permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }
    // Android 13+: the navigation notification (next turn) needs this; guidance works without it.
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val tripActive = state.mapMode is MapMode.Trip
    LaunchedEffect(tripActive) {
        if (tripActive && android.os.Build.VERSION.SDK_INT >= 33) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    BackHandler(enabled = state.screen != Screen.Map || state.mapMode != MapMode.Browse) { vm.back() }

    if (!state.ready) return
    WaypointTheme(state.tokens) {
        SystemBars(state)
        Box(Modifier.fillMaxSize().background(Wp.tokens.surface)) {
            // The map stays composed under every screen: switching back is instant.
            HomeScreen(
                state = state,
                player = player,
                vm = vm,
                onRequestLocation = {
                    when (val problem = state.positionProblem) {
                        is PositionProblem.NoHelp -> locationSettings.launch(androidx.activity.result.IntentSenderRequest.Builder(problem.fix).build())
                        PositionProblem.SwitchedOff -> runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
                        else -> {
                            asked = true
                            permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                        }
                    }
                },
            )
            if (!state.floating) AnimatedContent(
                targetState = state.screen,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                contentKey = { it::class },
                label = "screen",
            ) { screen ->
                when (screen) {
                    Screen.Map -> Unit
                    is Screen.Search -> SearchScreen(state, player, vm, screen.target, screen.initialQuery, screen.row, screen.from)
                    Screen.Saved -> SavedPlacesScreen(state, vm)
                    Screen.Settings -> SettingsScreen(state, vm)
                    Screen.Offline -> OfflineMapsScreen(state, vm)
                    Screen.Voices -> io.github.jeelnadaa.waypoint.ui.voice.VoicesScreen(state, vm)
                    Screen.WorldMap -> io.github.jeelnadaa.waypoint.ui.game.WorldMapScreen(state, vm)
                    is Screen.WorldPicker -> WorldPickerScreen(state, vm, screen.firstRun)
                }
            }
        }
    }
}
