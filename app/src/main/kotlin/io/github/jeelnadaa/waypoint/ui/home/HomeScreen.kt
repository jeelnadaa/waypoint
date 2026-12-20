package io.github.jeelnadaa.waypoint.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.jeelnadaa.waypoint.core.location.PlayerState
import io.github.jeelnadaa.waypoint.core.map.MapMarker
import io.github.jeelnadaa.waypoint.core.map.MapOverlayColors
import io.github.jeelnadaa.waypoint.core.map.MapRoute
import io.github.jeelnadaa.waypoint.core.map.MarkerKind
import io.github.jeelnadaa.waypoint.core.map.PlayerMarker
import io.github.jeelnadaa.waypoint.core.map.WaypointMap
import io.github.jeelnadaa.waypoint.core.themes.ThemeColor
import io.github.jeelnadaa.waypoint.core.themes.ThemePack
import io.github.jeelnadaa.waypoint.ui.AppUiState
import io.github.jeelnadaa.waypoint.ui.MainViewModel
import io.github.jeelnadaa.waypoint.ui.MapMode

@Composable
fun HomeScreen(state: AppUiState, player: PlayerState?, vm: MainViewModel, onRequestLocation: () -> Unit) {
    val theme = state.theme ?: return
    val colors = remember(theme.id) { theme.overlayColors() }
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottomPanel = when (state.mapMode) {
        MapMode.Browse -> 290.dp
        is MapMode.PlaceSelected -> 330.dp
        is MapMode.Planning -> 330.dp
        is MapMode.Trip -> if (state.mapMode.hud) 330.dp else 150.dp
    }
    val topPanel = when (state.mapMode) {
        is MapMode.Planning -> 200.dp
        is MapMode.Trip -> if (state.mapMode.hud) 210.dp else 200.dp
        else -> 80.dp
    }
    Box(Modifier.fillMaxSize()) {
        WaypointMap(
            styleUri = theme.styleUri,
            colors = colors,
            player = player?.fix?.let { f -> PlayerMarker(f.point, f.accuracyMeters, player.heading.heading, player.heading.coneWidthDeg) },
            routes = routesFor(state),
            markers = markersFor(state),
            follow = state.follow,
            explored = state.explored,
            cameraRequest = state.cameraRequest,
            initialCenter = state.settings?.lastCamera?.center,
            initialZoom = state.settings?.lastCamera?.zoom ?: 15.0,
            contentPadding = PaddingValues(top = top + topPanel, bottom = bottomPanel),
            onMapClick = { },
            onMapLongClick = vm::onMapLongPress,
            onCameraIdle = vm::onCameraIdle,
            onUserGesture = vm::onUserGesture,
            modifier = Modifier.fillMaxSize(),
        )
        if (state.screen == io.github.jeelnadaa.waypoint.ui.Screen.WorldMap) return@Box
        when (val mode = state.mapMode) {
            MapMode.Browse -> BrowseOverlay(state, player, vm, onRequestLocation)
            is MapMode.PlaceSelected -> PlaceSheet(state, player, mode, vm)
            is MapMode.Planning -> PlannerOverlay(state, mode, vm)
            is MapMode.Trip -> TripOverlay(state, player, mode, vm)
        }
    }
}

private fun routesFor(state: AppUiState): List<MapRoute> = when (val mode = state.mapMode) {
    is MapMode.Planning -> mode.routes.mapIndexed { i, r -> MapRoute(r.points, primary = i == mode.selected) }
    is MapMode.Trip -> listOfNotNull(state.nav?.route?.let { MapRoute(it.points, primary = true) })
    else -> emptyList()
}

private fun markersFor(state: AppUiState): List<MapMarker> = when (val mode = state.mapMode) {
    MapMode.Browse -> state.saved.map { MapMarker("saved:${it.id}", it.point, MarkerKind.SAVED) }
    is MapMode.PlaceSelected -> listOf(MapMarker(mode.place.id, mode.place.point, MarkerKind.SELECTED))
    is MapMode.Planning -> stopMarkers(mode.stops)
    is MapMode.Trip -> stopMarkers(mode.stops)
}

private fun stopMarkers(stops: List<io.github.jeelnadaa.waypoint.ui.PlanStop>): List<MapMarker> =
    stops.mapIndexedNotNull { i, s ->
        val p = s.place ?: return@mapIndexedNotNull null
        val kind = if (i == stops.lastIndex) MarkerKind.DESTINATION else MarkerKind.STOP
        MapMarker("${p.id}#$i", p.point, kind, label = i.toString())
    }

fun ThemePack.overlayColors(): MapOverlayColors = with(manifest.map) {
    MapOverlayColors(
        route = ThemeColor.parse(route),
        routeCasing = ThemeColor.parse(routeCasing),
        routeAlt = ThemeColor.parse(routeAlt),
        player = ThemeColor.parse(player),
        playerStroke = ThemeColor.parse(playerStroke),
        routeDash = routeDash,
        fog = ThemeColor.parse(manifest.ui.surface),
    )
}
