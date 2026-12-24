package io.github.jeelnadaa.waypoint.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
    val small = state.floating && state.mapMode is MapMode.Trip
    val bottomPanel = if (small) 44.dp else when (state.mapMode) {
        MapMode.Browse -> 290.dp
        is MapMode.PlaceSelected -> 330.dp
        is MapMode.Planning -> 330.dp
        is MapMode.Results -> 330.dp
        is MapMode.Trip -> if (state.mapMode.hud) 330.dp else 150.dp + 52.dp * (state.nav?.alternatives?.size ?: 0)
    }
    val topPanel = if (small) 90.dp else when (state.mapMode) {
        is MapMode.Planning -> 200.dp
        // Driving, the arrow sits low: the road ahead matters, not the road behind.
        is MapMode.Trip -> if (state.mapMode.hud) 210.dp else 340.dp
        else -> 80.dp
    }
    val nav = state.nav
    val trip = state.mapMode is MapMode.Trip && nav != null
    val worldMap = state.screen == Screen.WorldMap
    val units = state.settings?.units ?: io.github.jeelnadaa.waypoint.core.model.Units.METRIC
    // Moved by hand, the map is for looking around: then the labels are spread over it instead of standing at the forks.
    val overview = trip && state.follow == FollowMode.NONE
    val labels = remember(trip, nav?.route?.legs, nav?.alternatives, overview) { if (trip && nav != null) RouteLines.labelPoints(nav.route, nav.alternatives, overview, player?.fix?.point) else emptyList() }
    val routes = remember(state.mapMode, nav, units, labels) {
        when (val mode = state.mapMode) {
            is MapMode.Planning -> RouteLines.planning(mode.routes, mode.selected, units)
            is MapMode.Trip -> nav?.let { RouteLines.trip(it.route, it.guidance, it.alternatives, it.alternativeDeltas, player?.fix?.speedMps ?: 0.0, units, overview, labels) }.orEmpty()
            else -> emptyList()
        }
    }
    val results = remember(state.mapMode) {
        (state.mapMode as? MapMode.Results ?: (state.mapMode as? MapMode.PlaceSelected)?.from)?.shown().orEmpty().map { it.toMapPlace() }
    }
    // With a way on the map, traffic belongs to that way alone: other roads and their signs only hide it.
    val shownWays = (state.mapMode as? MapMode.Planning)?.routes?.map { it.points } ?: nav?.takeIf { trip }?.let { n -> (listOf(n.route) + n.alternatives).map { it.points } }.orEmpty()
    val incidents = remember(state.incidents, shownWays) { if (shownWays.isEmpty()) state.incidents else RouteLines.incidentsOn(shownWays, state.incidents) }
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
            trafficApiKey = key.takeIf { trafficOn && !worldMap && shownWays.isEmpty() },
            places = if (worldMap) emptyList() else state.mapPlaces,
            results = results,
            incidents = if (trafficOn && !worldMap) incidents else emptyList(),
            turnArrow = turnArrow,
            followZoom = if (trip && state.follow == FollowMode.HEADING_UP) DriveZoom.at(player?.fix?.speedMps ?: 0.0, nav?.guidance?.next?.distanceMeters) else null,
            satelliteKey = key.takeIf { state.settings?.satellite == true && !worldMap },
            modifier = Modifier.fillMaxSize(),
        )
        if (worldMap) return@Box
        if (small) {
            FloatingTrip(state, vm)
            return@Box
        }
        // Clock and battery on a quiet strip of the map's own ground, not on top of street names.
        val ground = remember(theme.id, state.mapIsNight) { Color(io.github.jeelnadaa.waypoint.core.themes.ThemeColor.parse(theme.manifest.mapFor(state.mapIsNight).land)) }
        if (state.settings?.satellite != true) {
            Box(Modifier.fillMaxWidth().height(top + 14.dp).background(Brush.verticalGradient(0f to ground.copy(alpha = 0.92f), 0.6f to ground.copy(alpha = 0.7f), 1f to ground.copy(alpha = 0f))))
        }
        when (val mode = state.mapMode) {
            MapMode.Browse -> BrowseOverlay(state, player, vm, onRequestLocation)
            is MapMode.PlaceSelected -> PlaceSheet(state, player, mode, vm)
            is MapMode.Planning -> PlannerOverlay(state, mode, vm, player?.fix?.point)
            is MapMode.Results -> ResultsOverlay(state, player, mode, vm)
            is MapMode.Trip -> TripOverlay(state, player, mode, vm)
        }
        if (state.quickOpen) QuickSheet(state, vm)
        state.calibration?.let { PositionSheet(it, player, state.settings?.units ?: io.github.jeelnadaa.waypoint.core.model.Units.METRIC, vm::recalibrate, vm::closeCalibration) }
        if (state.stopsOpen && nav != null && nav.guidance?.arrived != true) {
            TripStopsSheet(
                nav.remainingStops, state.stopsBusy, vm::moveTripStop, vm::removeTripStop,
                onAdd = { vm.showStops(false); vm.open(Screen.Search(io.github.jeelnadaa.waypoint.ui.SearchTarget.STOP)) },
                onClose = { vm.showStops(false) },
            )
        }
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
