package io.github.jeelnadaa.waypoint.car

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import io.github.jeelnadaa.waypoint.AppGraph
import io.github.jeelnadaa.waypoint.core.data.MapAppearance
import io.github.jeelnadaa.waypoint.core.map.MapPlace
import io.github.jeelnadaa.waypoint.core.map.PlayerMarker
import io.github.jeelnadaa.waypoint.core.map.VisibleArea
import io.github.jeelnadaa.waypoint.core.search.GeoBox
import io.github.jeelnadaa.waypoint.ui.toMapPlace
import io.github.jeelnadaa.waypoint.core.map.overlayColors
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Place
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteStop
import io.github.jeelnadaa.waypoint.core.model.SavedPlace
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.core.themes.SunTimes
import io.github.jeelnadaa.waypoint.navigation.NavState
import io.github.jeelnadaa.waypoint.ui.PlayerChange
import io.github.jeelnadaa.waypoint.ui.toMarker
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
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

    override val units: StateFlow<Units> = graph.settings.settings.map { it.units }
        .stateIn(scope, SharingStarted.Eagerly, Units.METRIC)

    /** GPS + compass only while the car map is on screen. */
    override val player: StateFlow<PlayerMarker?> = flow {
        if (locationAllowed()) emitAll(graph.player.states().distinctUntilChanged { a, b -> PlayerChange.insignificant(a, b) })
    }.map { s -> s.toMarker() }
        .stateIn(scope, SharingStarted.WhileSubscribed(3_000), null)

    override val world: StateFlow<CarWorld> = combine(
        graph.settings.settings.map { Triple(it.themeId, it.mapAppearance, if (it.trafficEnabled) it.trafficApiKey.ifBlank { io.github.jeelnadaa.waypoint.BuildConfig.TOMTOM_TRAFFIC_KEY }.trim().takeIf { k -> k.isNotEmpty() } else null) }.distinctUntilChanged(),
        player.map { p -> p?.point?.let { (it.lat * 2).toInt() to (it.lon * 2).toInt() } }.distinctUntilChanged(),
        graph.packsChanged.map { Unit }.let { f -> flow { emit(Unit); emitAll(f) } },
    ) { (id, appearance, trafficKey), _, _ ->
        val t = graph.themes.byId(id)
        val night = when (appearance) {
            MapAppearance.DAY -> false
            MapAppearance.NIGHT -> true
            MapAppearance.AUTO -> SunTimes.isNight(System.currentTimeMillis(), player.value?.point)
        }
        CarWorld(t.id, t.styleUriFor(night), t.overlayColors(night), t.lexicon, trafficKey)
    }.stateIn(scope, SharingStarted.Eagerly, CarWorld.LOADING)

    override val trip: StateFlow<CarTrip?> = graph.navigation.state.map { it?.toCar() }
        .stateIn(scope, SharingStarted.Eagerly, null)

    override val saved: StateFlow<List<SavedPlace>> = graph.places.state.map { it.saved }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    override val muted: StateFlow<Boolean> = graph.muted
    override val drivesOnLeft: Boolean get() = graph.drivesOnLeft

    override fun locationAllowed(): Boolean =
        ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    override suspend fun search(query: String, near: GeoPoint?): List<Place> {
        val local = graph.places.searchLocal(graph.places.state.first(), query)
        // The driver gets what is there after five seconds, even when the network is slow.
        var found = emptyList<Place>()
        // On a trip "petrol pump" means the ones ahead, not the one just passed.
        val nav = graph.navigation.state.value
        val asked = io.github.jeelnadaa.waypoint.core.search.PlaceCategory.parse(query)?.takeIf { it.area == null }
        if (nav != null && asked != null && nav.route.points.size >= 2) {
            withTimeoutOrNull(5_000) {
                found = graph.hybridSearch.along(asked.category, io.github.jeelnadaa.waypoint.core.model.RoadLine(nav.route.points), nav.guidance?.progress?.distanceAlong ?: 0.0, onlineAllowed = true).map { it.place }
            }
            if (found.isNotEmpty()) return found
        }
        withTimeoutOrNull(5_000) { graph.hybridSearch.search(query, near, onlineAllowed = true).collect { found = it.places } }
        return (local + found).distinctBy { it.id }
    }

    override suspend fun placesOnMap(area: VisibleArea): List<MapPlace> {
        val lat = (area.north - area.south) * 0.35
        val lon = (area.east - area.west) * 0.35
        return graph.hybridSearch.onMap(GeoBox(area.south - lat, area.west - lon, area.north + lat, area.east + lon), area.zoom).map { it.place.toMapPlace(it.rank) }
    }

    override suspend fun routesTo(destination: Place): List<Route> {
        val here = here() ?: error("No GPS position yet")
        return graph.route(listOf(RouteStop(here), RouteStop(destination.point, destination.name)), TravelMode.DRIVE, units.value)
    }

    override fun startTrip(route: Route, destination: Place, alternatives: List<Route>) {
        scope.launch {
            val stops = listOf(RouteStop(route.points.first()), RouteStop(destination.point, destination.name))
            graph.trips.start(route, stops, TravelMode.DRIVE, alternatives)
            graph.places.addRecent(destination)
        }
    }

    override fun startTrip(route: Route, destination: Place) = startTrip(route, destination, emptyList())

    override fun endTrip() = graph.trips.end()

    override fun toggleMute() = graph.setMuted(!graph.muted.value)

    override fun addStop(place: Place) {
        val nav = graph.navigation.state.value ?: return
        scope.launch {
            val here = here() ?: nav.route.points.firstOrNull() ?: return@launch
            val updatedRemaining = buildList {
                addAll(nav.remainingStops.dropLast(1))
                add(RouteStop(place.point, place.name))
                add(nav.remainingStops.last())
            }
            val routes = runCatching {
                graph.route(listOf(RouteStop(here)) + updatedRemaining, nav.mode, units.value)
            }.getOrNull() ?: return@launch
            val newRoute = routes.firstOrNull() ?: return@launch
            graph.navigation.replaceStops(newRoute, updatedRemaining, routes.drop(1))
            graph.places.addRecent(place)
        }
    }

    override fun switchRoute(index: Int) {
        graph.navigation.switchRoute(index)
    }

    private suspend fun here(): GeoPoint? = player.value?.point ?: withTimeoutOrNull(8_000) {
        graph.player.states().mapNotNull { it.fix?.point }.first()
    }

    private fun NavState.toCar(): CarTrip {
        val lexicon = world.value.lexicon
        val hasNext = remainingStops.size > 1
        return CarTrip(
            route = route,
            destinationName = remainingStops.lastOrNull()?.name?.takeIf { it.isNotBlank() } ?: lexicon.one("destination"),
            guidance = guidance,
            rerouting = rerouting,
            arrived = guidance?.arrived == true || result != null,
            alternatives = alternatives,
            alternativeDeltas = alternativeDeltas,
            nextStopName = if (hasNext) remainingStops.firstOrNull()?.name?.takeIf { it.isNotBlank() } ?: lexicon.one("stop") else null,
            hasNextStop = hasNext,
        )
    }
}
