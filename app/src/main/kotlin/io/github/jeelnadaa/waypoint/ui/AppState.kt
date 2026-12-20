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
    data class Search(val target: SearchTarget) : Screen
    data object Saved : Screen
    data object Settings : Screen
    data object Offline : Screen
    data class WorldPicker(val firstRun: Boolean) : Screen
}

enum class SearchTarget { DESTINATION, STOP }

/** One entry in a route plan. [place] null means "your position". */
data class PlanStop(val place: Place?, val passThrough: Boolean = false) {
    val isMyPosition: Boolean get() = place == null
}

sealed interface MapMode {
    data object Browse : MapMode
    data class PlaceSelected(val place: Place, val savedId: String? = null) : MapMode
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
    data class Trip(val route: Route, val stops: List<PlanStop>, val progress: RouteProgress? = null) : MapMode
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
)

/** Player state is separate from [AppUiState]: it changes ~20 times a second and only the map reads it. */
typealias PlayerFlowValue = PlayerState?
