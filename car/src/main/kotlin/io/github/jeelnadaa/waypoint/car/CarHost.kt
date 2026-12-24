package io.github.jeelnadaa.waypoint.car

import io.github.jeelnadaa.waypoint.core.map.MapOverlayColors
import io.github.jeelnadaa.waypoint.core.map.MapPlace
import io.github.jeelnadaa.waypoint.core.map.PlayerMarker
import io.github.jeelnadaa.waypoint.core.map.VisibleArea
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Place
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteStop
import io.github.jeelnadaa.waypoint.core.model.SavedPlace
import io.github.jeelnadaa.waypoint.core.model.TrafficIncident
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.core.nav.GuidanceState
import io.github.jeelnadaa.waypoint.core.themes.Lexicon
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Everything the car screens need from the app. The app implements it, so :car never depends on :app
 * and phone and car share one navigation session, one search, one set of saved places.
 */
interface CarHost {
    /** The active world: map style, overlay colours and its words. */
    val world: StateFlow<CarWorld>
    val units: StateFlow<Units>
    /** Player arrow, or null without a fix (or without location permission). */
    val player: StateFlow<PlayerMarker?>
    /** The running trip, or null. */
    val trip: StateFlow<CarTrip?>
    val saved: StateFlow<List<SavedPlace>>
    val muted: StateFlow<Boolean>

    /** Where people drive on the left, roundabouts turn clockwise. */
    val drivesOnLeft: Boolean get() = false

    /** Location permission is granted (asked for on the phone; the car cannot show the system dialog). */
    fun locationAllowed(): Boolean

    suspend fun search(query: String, near: GeoPoint?): List<Place>

    /** Places of the downloaded database for the car map, like on the phone. */
    suspend fun placesOnMap(area: VisibleArea): List<MapPlace> = emptyList()

    /** Accidents, closures and road works, when live traffic is on. */
    val incidents: StateFlow<List<TrafficIncident>> get() = NO_INCIDENTS
    fun lookAt(area: VisibleArea) = Unit

    /** Driving routes from the player's position to [destination]; throws when routing fails. */
    suspend fun routesTo(destination: Place): List<Route>
    fun startTrip(route: Route, destination: Place, alternatives: List<Route> = emptyList()) = startTrip(route, destination)
    fun startTrip(route: Route, destination: Place)
    fun endTrip()
    fun toggleMute()
    /** Adds a stop to the running trip where it costs the least extra way. [onProblem] says why it did not work. */
    fun addStop(place: Place, onProblem: (String) -> Unit = {}) = Unit
    fun removeStop(stop: RouteStop, onProblem: (String) -> Unit = {}) = Unit
    /** Makes a stop that is still ahead the next one. */
    fun goFirstTo(stop: RouteStop, onProblem: (String) -> Unit = {}) = Unit
    /** Switches to an alternative route live during active navigation. */
    fun switchRoute(index: Int) = Unit

    /** Places driven to lately: no typing needed. */
    val recents: StateFlow<List<Place>> get() = NO_PLACES
    /** Fuel, food, parking...: searches with one tap, because the keyboard is blocked while driving. */
    val quickSearches: List<CarQuickSearch> get() = emptyList()

    suspend fun worlds(): List<CarChoice> = emptyList()
    suspend fun voices(): List<CarChoice> = emptyList()
    suspend fun chooseWorld(id: String) = Unit
    suspend fun chooseVoice(id: String) = Unit
    val appearance: StateFlow<CarAppearance> get() = AUTO
    /** Live traffic and satellite photos, the same switches as on the phone; null without the key both need. */
    val layers: StateFlow<CarLayers?> get() = NO_LAYERS
    suspend fun setTraffic(on: Boolean) = Unit
    suspend fun setSatellite(on: Boolean) = Unit
    suspend fun setAppearance(a: CarAppearance) = Unit

    /** Where a trip that was cut short was going, or null. */
    suspend fun openTrip(): String? = null
    suspend fun continueTrip(): Boolean = false

    private companion object {
        val NO_PLACES: StateFlow<List<Place>> = MutableStateFlow(emptyList())
        val NO_INCIDENTS: StateFlow<List<TrafficIncident>> = MutableStateFlow(emptyList())
        val NO_LAYERS: StateFlow<CarLayers?> = MutableStateFlow(null)
        val AUTO: StateFlow<CarAppearance> = MutableStateFlow(CarAppearance.AUTO)
    }
}

data class CarQuickSearch(val label: String, val query: String)

/** A world or a voice on the phone. */
data class CarChoice(val id: String, val name: String, val inUse: Boolean)

data class CarLayers(val traffic: Boolean, val satellite: Boolean)

enum class CarAppearance { AUTO, DAY, NIGHT }

/** Implemented by the Application so the car service can find the host. */
interface CarHostProvider {
    val carHost: CarHost
}

data class CarWorld(
    val id: String,
    val styleUri: String,
    val colors: MapOverlayColors,
    val lexicon: Lexicon,
    val trafficApiKey: String? = null,
    /** Set while satellite photos are on. */
    val satelliteKey: String? = null,
) {
    companion object {
        /** Until the world is read from settings: default words, no map yet. */
        val LOADING = CarWorld("", "", MapOverlayColors(0, 0, 0, 0, 0, null), Lexicon.DEFAULT)
    }
}

data class CarTrip(
    val route: Route,
    val destinationName: String,
    val guidance: GuidanceState?,
    val rerouting: Boolean,
    val arrived: Boolean,
    val alternatives: List<Route> = emptyList(),
    /** Seconds each alternative takes more (or, negative, less) than staying on this route. */
    val alternativeDeltas: List<Double> = emptyList(),
    val nextStopName: String? = null,
    val hasNextStop: Boolean = false,
    /** Every stop still ahead, the destination last. */
    val stops: List<RouteStop> = emptyList(),
    /** Driving against a one-way road, as far as the GPS can tell. */
    val wrongSide: Boolean = false,
)
