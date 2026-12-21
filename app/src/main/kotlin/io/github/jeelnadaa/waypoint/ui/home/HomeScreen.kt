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
import io.github.jeelnadaa.waypoint.core.map.MapRoute
import io.github.jeelnadaa.waypoint.core.map.MarkerKind
import io.github.jeelnadaa.waypoint.core.map.PlayerMarker
import io.github.jeelnadaa.waypoint.core.map.WaypointMap
import io.github.jeelnadaa.waypoint.core.map.overlayColors
import io.github.jeelnadaa.waypoint.core.nav.RouteAlternatives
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
        val trafficKey = if (state.settings?.trafficEnabled == true) vm.effectiveTrafficKey(state.settings) else null
        WaypointMap(
            styleUri = theme.styleUriFor(state.mapIsNight),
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
            onMapClick = vm::onMapClick,
            onMapLongClick = vm::onMapLongPress,
            onCameraIdle = vm::onCameraIdle,
            onUserGesture = vm::onUserGesture,
            onRouteClick = vm::selectRoute,
            onFeatureClick = vm::onFeatureClick,
            trafficApiKey = trafficKey,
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
    is MapMode.Planning -> {
        val ref = mode.routes.getOrNull(mode.selected) ?: mode.routes.firstOrNull()
        mode.routes.mapIndexed { i, r ->
            val primary = i == mode.selected
            val others = mode.routes.filterIndexed { j, _ -> j != i }
            MapRoute(
                points = r.points,
                primary = primary,
                index = i,
                callout = ref?.let { RouteAlternatives.calloutLabel(r, it, isPrimary = primary) },
                calloutPoint = RouteAlternatives.calloutPoint(r, others),
                faster = !primary && ref != null && RouteAlternatives.isFaster(r, ref),
            )
        }
    }
    is MapMode.Trip -> {
        val nav = state.nav ?: return emptyList()
        buildList {
            val legIdx = (nav.guidance?.currentLegIndex ?: 0).coerceIn(0, (nav.route.legs.size - 1).coerceAtLeast(0))
            if (nav.route.legs.size > 1 && legIdx < nav.route.legs.lastIndex) {
                val splitIdx = nav.route.legs.take(legIdx + 1).sumOf { (it.points.size - 1).coerceAtLeast(0) }
                    .coerceIn(0, (nav.route.points.size - 1).coerceAtLeast(0))
                val currentPts = nav.route.points.take(splitIdx + 1)
                val futurePts = nav.route.points.drop(splitIdx)
                add(MapRoute(currentPts, primary = true, index = 0))
                if (futurePts.size >= 2) {
                    add(MapRoute(futurePts, primary = false, index = -1, futureLeg = true))
                }
            } else {
                add(MapRoute(nav.route.points, primary = true, index = 0))
            }
            nav.alternatives.forEachIndexed { idx, alt ->
                add(
                    MapRoute(
                        points = alt.points,
                        primary = false,
                        index = idx + 1,
                        callout = RouteAlternatives.deltaLabel(alt, nav.route),
                        calloutPoint = RouteAlternatives.calloutPoint(alt, listOf(nav.route)),
                        faster = RouteAlternatives.isFaster(alt, nav.route),
                    ),
                )
            }
        }
    }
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
