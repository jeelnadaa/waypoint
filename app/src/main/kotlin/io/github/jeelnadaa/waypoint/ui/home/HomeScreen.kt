package io.github.jeelnadaa.waypoint.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.jeelnadaa.waypoint.core.location.PlayerState
import io.github.jeelnadaa.waypoint.R
import io.github.jeelnadaa.waypoint.core.designsystem.WpBanner
import io.github.jeelnadaa.waypoint.core.designsystem.WpIcons
import io.github.jeelnadaa.waypoint.core.map.DriveZoom
import io.github.jeelnadaa.waypoint.core.map.FollowMode
import io.github.jeelnadaa.waypoint.core.map.MapMarker
import io.github.jeelnadaa.waypoint.core.map.RouteLines
import io.github.jeelnadaa.waypoint.core.map.MarkerKind
import io.github.jeelnadaa.waypoint.core.map.WaypointMap
import io.github.jeelnadaa.waypoint.core.map.overlayColors
import io.github.jeelnadaa.waypoint.ui.AppUiState
import io.github.jeelnadaa.waypoint.ui.MainViewModel
import io.github.jeelnadaa.waypoint.ui.toMarker
import io.github.jeelnadaa.waypoint.ui.MapMode
import io.github.jeelnadaa.waypoint.ui.Screen
import io.github.jeelnadaa.waypoint.ui.toMapPlace
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(state: AppUiState, player: PlayerState?, vm: MainViewModel, onRequestLocation: () -> Unit) {
    val theme = state.theme ?: return
    val colors = remember(theme.id, state.mapIsNight) { theme.overlayColors(state.mapIsNight) }
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottomPanel = when (state.mapMode) {
        MapMode.Browse -> 290.dp
        is MapMode.PlaceSelected -> 330.dp
        is MapMode.Planning -> 330.dp
        is MapMode.Results -> 330.dp
        is MapMode.Trip -> if (state.mapMode.hud) 330.dp else 150.dp + 52.dp * (state.nav?.alternatives?.size ?: 0)
    }
    val topPanel = when (state.mapMode) {
        is MapMode.Planning -> 200.dp
        // Driving, the arrow sits low: the road ahead matters, not the road behind.
        is MapMode.Trip -> if (state.mapMode.hud) 210.dp else 340.dp
        else -> 80.dp
    }
    val nav = state.nav
    val trip = state.mapMode is MapMode.Trip && nav != null
    val worldMap = state.screen == Screen.WorldMap
    val routes = remember(state.mapMode, nav) {
        when (val mode = state.mapMode) {
            is MapMode.Planning -> RouteLines.planning(mode.routes, mode.selected)
            is MapMode.Trip -> nav?.let { RouteLines.trip(it.route, it.guidance, it.alternatives, it.alternativeDeltas, player?.fix?.speedMps ?: 0.0) }.orEmpty()
            else -> emptyList()
        }
    }
    val results = remember(state.mapMode) {
        (state.mapMode as? MapMode.Results ?: (state.mapMode as? MapMode.PlaceSelected)?.from)?.shown().orEmpty().map { it.toMapPlace() }
    }
    val turnArrow = remember(trip, nav?.route, nav?.guidance) { if (trip && nav != null) RouteLines.turnArrow(nav.route, nav.guidance) else emptyList() }
    Box(Modifier.fillMaxSize()) {
        val key = vm.effectiveTrafficKey(state.settings)
        val trafficOn = state.settings?.trafficEnabled == true
        WaypointMap(
            styleUri = theme.styleUriFor(state.mapIsNight),
            colors = colors,
            player = player?.toMarker(),
            road = if (trip) nav?.takeIf { it.guidance?.offRoute != true }?.route?.points else null,
            routes = routes,
            markers = markersFor(state),
            follow = state.follow,
            explored = state.explored,
            cameraRequest = state.cameraRequest,
            initialCenter = state.settings?.lastCamera?.center,
            initialZoom = state.settings?.lastCamera?.zoom ?: 15.0,
            contentPadding = PaddingValues(top = top + topPanel, bottom = bottomPanel),
            onMapClick = vm::onMapClick,
            onMapLongClick = vm::onMapLongPress,
            onCameraIdle = vm::onCameraIdle,
            onUserGesture = vm::onUserGesture,
            onRouteClick = vm::selectRoute,
            onFeatureClick = vm::onFeatureClick,
            trafficApiKey = key.takeIf { trafficOn && !worldMap },
            places = if (worldMap) emptyList() else state.mapPlaces,
            results = results,
            incidents = if (trafficOn && !worldMap) state.incidents else emptyList(),
            turnArrow = turnArrow,
            followZoom = if (trip && state.follow == FollowMode.HEADING_UP) DriveZoom.at(player?.fix?.speedMps ?: 0.0, nav?.guidance?.next?.distanceMeters) else null,
            satelliteKey = key.takeIf { state.settings?.satellite == true && !worldMap },
            modifier = Modifier.fillMaxSize(),
        )
        if (worldMap) return@Box
        when (val mode = state.mapMode) {
            MapMode.Browse -> BrowseOverlay(state, player, vm, onRequestLocation)
            is MapMode.PlaceSelected -> PlaceSheet(state, player, mode, vm)
            is MapMode.Planning -> PlannerOverlay(state, mode, vm, player?.fix?.point)
            is MapMode.Results -> ResultsOverlay(state, player, mode, vm)
            is MapMode.Trip -> TripOverlay(state, player, mode, vm)
        }
        if (state.quickOpen) QuickSheet(state, vm)
        state.message?.let { text ->
            LaunchedEffect(text) {
                delay(5_000)
                vm.dismissMessage()
            }
            WpBanner(WpIcons.Info, text, null, stringResource(R.string.done), vm::dismissMessage, Modifier.align(Alignment.Center).padding(horizontal = 20.dp))
        }
    }
}

private fun markersFor(state: AppUiState): List<MapMarker> = when (val mode = state.mapMode) {
    MapMode.Browse -> state.saved.map { MapMarker("saved:${it.id}", it.point, MarkerKind.SAVED) }
    is MapMode.PlaceSelected -> listOf(MapMarker(mode.place.id, mode.place.point, MarkerKind.SELECTED))
    is MapMode.Results -> emptyList()
    is MapMode.Planning -> stopMarkers(mode.stops)
    is MapMode.Trip -> stopMarkers(mode.stops)
}

private fun stopMarkers(stops: List<io.github.jeelnadaa.waypoint.ui.PlanStop>): List<MapMarker> =
    stops.mapIndexedNotNull { i, s ->
        val p = s.place ?: return@mapIndexedNotNull null
        val kind = if (i == stops.lastIndex) MarkerKind.DESTINATION else MarkerKind.STOP
        MapMarker("${p.id}#$i", p.point, kind, label = i.toString())
    }
