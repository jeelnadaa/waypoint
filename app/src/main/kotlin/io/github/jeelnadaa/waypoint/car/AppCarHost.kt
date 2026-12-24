package io.github.jeelnadaa.waypoint.car

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import io.github.jeelnadaa.waypoint.AppGraph
import io.github.jeelnadaa.waypoint.R
import io.github.jeelnadaa.waypoint.core.data.MapAppearance
import io.github.jeelnadaa.waypoint.core.data.Settings
import io.github.jeelnadaa.waypoint.core.map.MapPlace
import io.github.jeelnadaa.waypoint.core.map.PlayerMarker
import io.github.jeelnadaa.waypoint.core.map.VisibleArea
import io.github.jeelnadaa.waypoint.core.map.overlayColors
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Place
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteStop
import io.github.jeelnadaa.waypoint.core.model.SavedPlace
import io.github.jeelnadaa.waypoint.core.model.TrafficIncident
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.core.search.GeoBox
import io.github.jeelnadaa.waypoint.core.search.PlaceCategory
import io.github.jeelnadaa.waypoint.core.themes.SunTimes
import io.github.jeelnadaa.waypoint.navigation.NavState
import io.github.jeelnadaa.waypoint.ui.PlayerChange
import io.github.jeelnadaa.waypoint.ui.label
import io.github.jeelnadaa.waypoint.ui.toMapPlace
import io.github.jeelnadaa.waypoint.ui.toMarker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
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
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** The app side of Android Auto: the same settings, places, search, routing and navigation session as the phone. */
class AppCarHost(private val app: Application, private val graph: AppGraph) : CarHost {
    private val scope = graph.appScope

    override val units: StateFlow<Units> = graph.settings.settings.map { it.units }
        .stateIn(scope, SharingStarted.Eagerly, Units.METRIC)

    /** Where in the world the car is, to a degree: for sunset. */
    private val region = MutableStateFlow<GeoPoint?>(null)

    /** Dusk can come in the middle of a trip. Must not listen to the GPS: this runs on after the car is gone. */
    private val night = combine(region, flow { while (true) { emit(Unit); delay(60_000) } }) { p, _ -> SunTimes.isNight(System.currentTimeMillis(), p) }.distinctUntilChanged()

    /** GPS + compass only while the car map is on screen. */
    override val player: StateFlow<PlayerMarker?> = flow {
        if (!locationAllowed()) return@flow
        graph.inCar = true
        try {
            emitAll(graph.player.states().distinctUntilChanged { a, b -> PlayerChange.insignificant(a, b) })
        } finally {
            graph.inCar = false
        }
    }.map { s -> s.toMarker()?.also { m -> region.value = GeoPoint(Math.rint(m.point.lat), Math.rint(m.point.lon)) } }
        .stateIn(scope, SharingStarted.WhileSubscribed(3_000), null)

    override val world: StateFlow<CarWorld> = combine(
        graph.settings.settings.map { s ->
            val key = graph.tomTomKey(s)
            Look(s.themeId, s.mapAppearance, key.takeIf { s.trafficEnabled }, key.takeIf { s.satellite })
        }.distinctUntilChanged(),
        night,
        graph.packsChanged.map { Unit }.let { f -> flow { emit(Unit); emitAll(f) } },
    ) { look, dark, _ ->
        val t = graph.themes.byId(look.themeId)
        val night = when (look.appearance) {
            MapAppearance.DAY -> false
            MapAppearance.NIGHT -> true
            MapAppearance.AUTO -> dark
        }
        CarWorld(t.id, t.styleUriFor(night), t.overlayColors(night), t.lexicon, look.trafficKey, look.satelliteKey)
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
        val asked = PlaceCategory.parse(query)?.takeIf { it.area == null }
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

    override val incidents: StateFlow<List<TrafficIncident>> = graph.trafficSigns.incidents

    override fun lookAt(area: VisibleArea) {
        if (world.value.trafficApiKey != null) graph.trafficSigns.lookAt(area)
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

    override fun addStop(place: Place, onProblem: (String) -> Unit) = change(onProblem) { graph.trips.addStop(place, player.value?.point, units.value) }

    override fun removeStop(stop: RouteStop, onProblem: (String) -> Unit) = change(onProblem) { graph.trips.removeStop(stop, player.value?.point, units.value) }

    override fun goFirstTo(stop: RouteStop, onProblem: (String) -> Unit) = change(onProblem) {
        val at = graph.navigation.state.value?.remainingStops?.indexOf(stop) ?: -1
        if (at <= 0) "" else graph.trips.moveStop(stop, -at, player.value?.point, units.value)
    }

    private fun change(onProblem: (String) -> Unit, what: suspend () -> String?) {
        scope.launch { what()?.takeIf { it.isNotEmpty() }?.let(onProblem) }
    }

    override val recents: StateFlow<List<Place>> = graph.places.state.map { it.recents }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    override val quickSearches: List<CarQuickSearch>
        get() = listOf(PlaceCategory.FUEL, PlaceCategory.FOOD, PlaceCategory.ATM, PlaceCategory.PARKING, PlaceCategory.TOILET, PlaceCategory.CHARGING, PlaceCategory.PHARMACY, PlaceCategory.HOSPITAL)
            .map { CarQuickSearch(app.getString(it.label()), it.words.first()) }

    override suspend fun worlds(): List<CarChoice> {
        val now = world.value.id
        return graph.themes.all().map { CarChoice(it.id, it.manifest.name, it.id == now) }
    }

    override suspend fun voices(): List<CarChoice> {
        val s = graph.settings.settings.first()
        val own = !s.voiceFollowsTheme
        return listOf(CarChoice(WORLDS_OWN, app.getString(R.string.voice_of_world), !own)) +
            graph.voices.all().map { CarChoice(it.id, it.manifest.name, own && it.id == s.voiceId) } +
            CarChoice(Settings.PHONE_VOICE, app.getString(R.string.voice_phone), own && s.voiceId == Settings.PHONE_VOICE)
    }

    override suspend fun chooseWorld(id: String) = graph.useWorld(id)

    override suspend fun chooseVoice(id: String) = graph.useVoice(id.takeIf { it != WORLDS_OWN })

    override val appearance: StateFlow<CarAppearance> = graph.settings.settings.map { CarAppearance.valueOf(it.mapAppearance.name) }
        .stateIn(scope, SharingStarted.Eagerly, CarAppearance.AUTO)

    override suspend fun setAppearance(a: CarAppearance) { graph.settings.setMapAppearance(MapAppearance.valueOf(a.name)) }

    override val layers: StateFlow<CarLayers?> = graph.settings.settings.map { s -> graph.tomTomKey(s)?.let { CarLayers(s.trafficEnabled, s.satellite) } }
        .stateIn(scope, SharingStarted.Eagerly, null)

    override suspend fun setTraffic(on: Boolean) {
        graph.settings.setTrafficEnabled(on)
        graph.trafficSigns.clear()
    }

    override suspend fun setSatellite(on: Boolean) { graph.settings.setSatellite(on) }

    override suspend fun openTrip(): String? = withContext(Dispatchers.IO) { graph.tripMemory.load() }
        ?.takeIf { !graph.navigation.active }?.let { it.stops.last().name.ifBlank { world.value.lexicon.one("destination") } }

    override suspend fun continueTrip(): Boolean {
        val open = withContext(Dispatchers.IO) { graph.tripMemory.load() } ?: return false
        val stops = listOf(RouteStop(here() ?: return false)) + open.routeStops
        val routes = graph.route(stops, open.mode, units.value)
        graph.trips.start(routes.firstOrNull() ?: return false, stops, open.mode, routes.drop(1))
        return true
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
            stops = remainingStops,
            wrongSide = wrongSide,
        )
    }

    /** What of the settings the car map shows. */
    private data class Look(val themeId: String?, val appearance: MapAppearance, val trafficKey: String?, val satelliteKey: String?)

    private companion object {
        const val WORLDS_OWN = ""
    }
}
