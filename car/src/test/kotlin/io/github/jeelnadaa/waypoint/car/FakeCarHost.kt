package io.github.jeelnadaa.waypoint.car

import io.github.jeelnadaa.waypoint.core.map.MapOverlayColors
import io.github.jeelnadaa.waypoint.core.map.PlayerMarker
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Maneuver
import io.github.jeelnadaa.waypoint.core.model.Place
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteLeg
import io.github.jeelnadaa.waypoint.core.model.RouteStop
import io.github.jeelnadaa.waypoint.core.model.SavedPlace
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.core.nav.GuidanceState
import io.github.jeelnadaa.waypoint.core.nav.UpcomingManeuver
import io.github.jeelnadaa.waypoint.core.themes.Lexicon
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/** A Frontier-like world with its own words, a fixed position and canned search/routing. */
class FakeCarHost : CarHost {
    val lexicon = Lexicon(
        Json.parseToJsonElement(
            """{"saved_places":{"one":"Hideout","other":"Hideouts"},"arrived":"Bounty claimed",
               "rerouting":"Finding a new trail","start_navigation":"Ride","search_hint":"Search the frontier"}""",
        ).jsonObject,
    )
    override val world = MutableStateFlow(CarWorld("frontier", "asset://themes/frontier/style.json", MapOverlayColors(0, 0, 0, 0, 0, null), lexicon))
    override val units = MutableStateFlow(Units.METRIC)
    override val player = MutableStateFlow<PlayerMarker?>(PlayerMarker(GeoPoint(37.0, -122.0), 5f, 0.0, 30.0))
    override val trip = MutableStateFlow<CarTrip?>(null)
    override val saved = MutableStateFlow<List<SavedPlace>>(emptyList())
    override val muted = MutableStateFlow(false)
    var locationOk = true
    var results = listOf(Place("p1", "Saloon", GeoPoint(37.01, -122.0), "Main Street"))
    var routes = listOf(route())
    var started: Pair<Route, Place>? = null
    var ended = 0
    val addedStops = mutableListOf<Place>()
    val switchedTo = mutableListOf<Int>()
    val searches = mutableListOf<String>()

    override fun locationAllowed() = locationOk
    override suspend fun search(query: String, near: GeoPoint?): List<Place> { searches += query; return results }
    override suspend fun routesTo(destination: Place): List<Route> = routes
    override fun startTrip(route: Route, destination: Place) { started = route to destination }
    override fun endTrip() { ended++ }
    override fun toggleMute() { muted.value = !muted.value }
    var problem: String? = null
    val removed = mutableListOf<RouteStop>()
    val first = mutableListOf<RouteStop>()
    var worldId = "frontier"
    var voiceId = ""
    var open: String? = null
    var continued = 0
    override val recents = MutableStateFlow<List<Place>>(emptyList())
    override var quickSearches = listOf(CarQuickSearch("Fuel", "fuel"), CarQuickSearch("Parking", "parking"))
    override val appearance = MutableStateFlow(CarAppearance.AUTO)
    override fun addStop(place: Place, onProblem: (String) -> Unit) { addedStops += place; problem?.let(onProblem) }
    override fun removeStop(stop: RouteStop, onProblem: (String) -> Unit) { removed += stop; problem?.let(onProblem) }
    override fun goFirstTo(stop: RouteStop, onProblem: (String) -> Unit) { first += stop; problem?.let(onProblem) }
    override suspend fun worlds() = listOf("street", "tactical", "mythic", "frontier", "wasteland", "neon", "voyage", "pixel").map { CarChoice(it, it.uppercase(), it == worldId) }
    override suspend fun voices() = listOf(CarChoice("", "World's own", voiceId == ""), CarChoice("sage", "Sage", voiceId == "sage"))
    override suspend fun chooseWorld(id: String) { worldId = id }
    override suspend fun chooseVoice(id: String) { voiceId = id }
    override suspend fun setAppearance(a: CarAppearance) { appearance.value = a }
    override val layers = MutableStateFlow<CarLayers?>(null)
    override suspend fun setTraffic(on: Boolean) { layers.value = layers.value?.copy(traffic = on) }
    override suspend fun setSatellite(on: Boolean) { layers.value = layers.value?.copy(satellite = on) }
    override suspend fun openTrip() = open
    override suspend fun continueTrip(): Boolean { continued++; return true }
    override fun switchRoute(index: Int) { switchedTo += index }

    companion object {
        val left = Maneuver(15, "Turn left onto Main Street.", listOf("Main Street"), 500.0, 60.0, 1)

        fun route() = Route(
            legs = listOf(RouteLeg(listOf(GeoPoint(37.0, -122.0), GeoPoint(37.01, -122.0)), 3000.0, 300.0, listOf(left))),
            distanceMeters = 3000.0, durationSeconds = 300.0, mode = TravelMode.DRIVE,
        )

        fun guidance(meters: Double = 240.0) =
            GuidanceState(UpcomingManeuver(left, meters), null, 3000.0, 300.0, offRoute = false, arrived = false, progress = null)
    }
}
