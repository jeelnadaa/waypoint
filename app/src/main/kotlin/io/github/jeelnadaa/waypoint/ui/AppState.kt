package io.github.jeelnadaa.waypoint.ui

import io.github.jeelnadaa.waypoint.core.data.Settings
import io.github.jeelnadaa.waypoint.core.designsystem.WpTokens
import io.github.jeelnadaa.waypoint.core.location.PlayerState
import io.github.jeelnadaa.waypoint.core.map.CameraRequest
import io.github.jeelnadaa.waypoint.core.map.FollowMode
import io.github.jeelnadaa.waypoint.core.map.VisibleArea
import io.github.jeelnadaa.waypoint.core.model.Place
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteProgress
import io.github.jeelnadaa.waypoint.core.model.SavedPlace
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.core.themes.ThemePack
import io.github.jeelnadaa.waypoint.core.update.AvailableUpdate

sealed interface Screen {
    data object Map : Screen
    data class Search(val target: SearchTarget, val initialQuery: String = "") : Screen
    data object Saved : Screen
    data object Settings : Screen
    data object Offline : Screen
    data object Voices : Screen
    data object WorldMap : Screen
    data class WorldPicker(val firstRun: Boolean) : Screen
}

enum class SearchTarget { DESTINATION, STOP }

/** One entry in a route plan. [place] null means "your position". */
data class PlanStop(val place: Place?, val passThrough: Boolean = false) {
    val isMyPosition: Boolean get() = place == null
}

sealed interface MapMode {
    data object Browse : MapMode
    /** [from]: the result list this place was picked from; "back" returns to it. */
    data class PlaceSelected(val place: Place, val savedId: String? = null, val from: Results? = null) : MapMode
    /** A list of places with pins: a category ("Fuel") or a search shown on the map. */
    data class Results(
        val category: io.github.jeelnadaa.waypoint.core.search.PlaceCategory? = null,
        val query: String = "",
        val near: io.github.jeelnadaa.waypoint.core.model.GeoPoint,
        val places: List<Place> = emptyList(),
        val loading: Boolean = false,
        val failed: Boolean = false,
        /** The area that was asked for: "ATMs in Palasia". */
        val area: Place? = null,
        /** Opening hours by place id, where known. */
        val hours: Map<String, io.github.jeelnadaa.waypoint.core.search.OpeningHours> = emptyMap(),
        val openOnly: Boolean = false,
    ) : MapMode {
        /** What the list and the map show. */
        fun shown(now: java.time.LocalDateTime = java.time.LocalDateTime.now()): List<Place> =
            if (openOnly) places.filter { hours[it.id]?.isOpen(now) == true } else places
    }
    data class Planning(
        val stops: List<PlanStop>,
        val mode: TravelMode,
        val routes: List<Route> = emptyList(),
        val selected: Int = 0,
        val loading: Boolean = false,
        val error: String? = null,
    ) : MapMode {
        val destination: Place? get() = stops.last().place
        val intermediate: List<PlanStop> get() = stops.drop(1).dropLast(1)
    }
    /** Navigating. Live route, guidance and remaining stops are in [AppUiState.nav]. */
    data class Trip(val stops: List<PlanStop>, val hud: Boolean = false) : MapMode
}

sealed interface UpdateUi {
    data object Idle : UpdateUi
    data object Checking : UpdateUi
    data object UpToDate : UpdateUi
    data class Available(val update: AvailableUpdate) : UpdateUi
    data class Downloading(val update: AvailableUpdate, val progress: Float) : UpdateUi
    data class Ready(val update: AvailableUpdate) : UpdateUi
    data class Failed(val message: String) : UpdateUi
}

data class AppUiState(
    val ready: Boolean = false,
    val themes: List<ThemePack> = emptyList(),
    val theme: ThemePack? = null,
    val tokens: WpTokens = WpTokens.Fallback,
    val tokensByTheme: Map<String, WpTokens> = emptyMap(),
    val settings: Settings? = null,
    val saved: List<SavedPlace> = emptyList(),
    val recents: List<Place> = emptyList(),
    val screen: Screen = Screen.Map,
    val mapMode: MapMode = MapMode.Browse,
    val follow: FollowMode = FollowMode.FOLLOW,
    val cameraRequest: CameraRequest? = null,
    val visibleArea: VisibleArea? = null,
    val update: UpdateUi = UpdateUi.Idle,
    val online: Boolean = true,
    val locationGranted: Boolean = false,
    val message: String? = null,
    val nav: io.github.jeelnadaa.waypoint.navigation.NavState? = null,
    val subtitle: io.github.jeelnadaa.waypoint.core.voice.Utterance? = null,
    val voices: List<io.github.jeelnadaa.waypoint.core.voice.VoicePack> = emptyList(),
    /** Downloadable theme and voice packs. */
    val packs: io.github.jeelnadaa.waypoint.core.packs.PacksState = io.github.jeelnadaa.waypoint.core.packs.PacksState(),
    /** Regions for offline routing (SPEC.md §7.2). */
    val routingAreas: io.github.jeelnadaa.waypoint.core.routing.AreasState = io.github.jeelnadaa.waypoint.core.routing.AreasState(),
    /** Regions whose places can be downloaded (SPEC.md §7.3). */
    val searchAreas: io.github.jeelnadaa.waypoint.core.search.SearchAreasState = io.github.jeelnadaa.waypoint.core.search.SearchAreasState(),
    /** Resolved day/night flag for map style variants. */
    val mapIsNight: Boolean = true,
    val muted: Boolean = false,
    /** World, voice and layers sheet over the map (also during a trip). */
    val quickOpen: Boolean = false,
    /** Opening hours and more for the open place page; null until loaded or when unknown. */
    val details: io.github.jeelnadaa.waypoint.core.search.PlaceDetails? = null,
    /** Places of the downloaded database in the visible area. */
    val mapPlaces: List<io.github.jeelnadaa.waypoint.core.map.MapPlace> = emptyList(),
    /** Accidents, closures and roadworks in the visible area. */
    val incidents: List<io.github.jeelnadaa.waypoint.core.model.TrafficIncident> = emptyList(),
    val progress: io.github.jeelnadaa.waypoint.feature.game.Progress = io.github.jeelnadaa.waypoint.feature.game.Progress(),
    val exploredCells: Int = 0,
    /** Explored cell centres in the visible area, when fog is shown. */
    val explored: List<io.github.jeelnadaa.waypoint.core.model.GeoPoint>? = null,
)

/** Player state is separate from [AppUiState]: it changes ~20 times a second and only the map reads it. */
typealias PlayerFlowValue = PlayerState?
