package io.github.jeelnadaa.waypoint.car

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import io.github.jeelnadaa.waypoint.AppGraph
import io.github.jeelnadaa.waypoint.core.map.PlayerMarker
import io.github.jeelnadaa.waypoint.core.map.overlayColors
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Place
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteStop
import io.github.jeelnadaa.waypoint.core.model.SavedPlace
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.navigation.NavState
import io.github.jeelnadaa.waypoint.ui.PlayerChange
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The app side of Android Auto: the same settings, places, search, routing and navigation session as the phone. */
class AppCarHost(private val app: Application, private val graph: AppGraph) : CarHost {
    private val scope = graph.appScope

    override val world: StateFlow<CarWorld> = graph.settings.settings.map { it.themeId }.distinctUntilChanged()
        .map { id -> graph.themes.byId(id).let { t -> CarWorld(t.id, t.styleUri, t.overlayColors(), t.lexicon) } }
        .stateIn(scope, SharingStarted.Eagerly, CarWorld.LOADING)

    override val units: StateFlow<Units> = graph.settings.settings.map { it.units }
        .stateIn(scope, SharingStarted.Eagerly, Units.METRIC)

    /** GPS + compass only while the car map is on screen. */
    override val player: StateFlow<PlayerMarker?> = flow {
        if (locationAllowed()) emitAll(graph.player.states().distinctUntilChanged { a, b -> PlayerChange.insignificant(a, b) })
    }.map { s -> s.fix?.let { f -> PlayerMarker(f.point, f.accuracyMeters, s.heading.heading, s.heading.coneWidthDeg) } }
        .stateIn(scope, SharingStarted.WhileSubscribed(3_000), null)

    override val trip: StateFlow<CarTrip?> = graph.navigation.state.map { it?.toCar() }
        .stateIn(scope, SharingStarted.Eagerly, null)

    override val saved: StateFlow<List<SavedPlace>> = graph.places.state.map { it.saved }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    override val muted: StateFlow<Boolean> = graph.muted

    override fun locationAllowed(): Boolean =
        ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    override suspend fun search(query: String, near: GeoPoint?): List<Place> = graph.photon.search(query, near)

    override suspend fun routesTo(destination: Place): List<Route> {
        val here = here() ?: error("No GPS position yet")
        return graph.valhalla.route(listOf(RouteStop(here), RouteStop(destination.point, destination.name)), TravelMode.DRIVE, units.value)
    }

    override fun startTrip(route: Route, destination: Place) {
        scope.launch {
            val stops = listOf(RouteStop(route.points.first()), RouteStop(destination.point, destination.name))
            graph.trips.start(route, stops, TravelMode.DRIVE)
            graph.places.addRecent(destination)
        }
    }

    override fun endTrip() = graph.trips.end()

    override fun toggleMute() = graph.setMuted(!graph.muted.value)

    private suspend fun here(): GeoPoint? = player.value?.point ?: withTimeoutOrNull(8_000) {
        graph.player.states().mapNotNull { it.fix?.point }.first()
    }

    private fun NavState.toCar(): CarTrip {
        val lexicon = world.value.lexicon
        return CarTrip(
            route = route,
            destinationName = remainingStops.lastOrNull()?.name?.takeIf { it.isNotBlank() } ?: lexicon.one("destination"),
            guidance = guidance,
            rerouting = rerouting,
            arrived = guidance?.arrived == true || result != null,
        )
    }
}
