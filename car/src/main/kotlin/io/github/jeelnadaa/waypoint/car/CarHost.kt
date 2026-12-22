package io.github.jeelnadaa.waypoint.car

import io.github.jeelnadaa.waypoint.core.map.MapOverlayColors
import io.github.jeelnadaa.waypoint.core.map.MapPlace
import io.github.jeelnadaa.waypoint.core.map.PlayerMarker
import io.github.jeelnadaa.waypoint.core.map.VisibleArea
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Place
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.SavedPlace
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.core.nav.GuidanceState
import io.github.jeelnadaa.waypoint.core.themes.Lexicon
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

    /** Driving routes from the player's position to [destination]; throws when routing fails. */
    suspend fun routesTo(destination: Place): List<Route>
    fun startTrip(route: Route, destination: Place, alternatives: List<Route> = emptyList()) = startTrip(route, destination)
    fun startTrip(route: Route, destination: Place)
    fun endTrip()
    fun toggleMute()
    /** Inserts an intermediate stop before the destination on the running trip. */
    fun addStop(place: Place) = Unit
    /** Switches to an alternative route live during active navigation. */
    fun switchRoute(index: Int) = Unit
}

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
)
