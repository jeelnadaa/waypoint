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
    /** [row]: the line of the route plan to change. [from]: the place a distance is measured from. */
    data class Search(val target: SearchTarget, val initialQuery: String = "", val row: Int = 0, val from: Place? = null) : Screen
    data object Saved : Screen
    data object Settings : Screen
    data object Offline : Screen
    data object Voices : Screen
    data object WorldMap : Screen
    data class WorldPicker(val firstRun: Boolean) : Screen
}

enum class SearchTarget {
    DESTINATION, STOP,
    /** Another place for one line of the route plan, the start included. */
    ROW,
    /** The other end of a distance. */
    DISTANCE,
}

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
        /** The line of the plan whose place is being picked on the map; [NEW_STOP] adds one. */
        val choosing: Int? = null,
    ) : MapMode {
        companion object { const val NEW_STOP = -1 }

        /** Straight line through all the stops; null while a position is unknown. */
        fun straightMeters(here: io.github.jeelnadaa.waypoint.core.model.GeoPoint?): Double? {
            val points = stops.map { it.place?.point ?: here ?: return null }
            return points.zipWithNext { a, b -> io.github.jeelnadaa.waypoint.core.model.Geo.distance(a, b) }.sum()
        }

        /** The plan begins somewhere else than where the phone is: it can be looked at, but not driven from here. */
        fun startsElsewhere(here: io.github.jeelnadaa.waypoint.core.model.GeoPoint?): Boolean {
            val start = stops.first().place ?: return false
            return here == null || io.github.jeelnadaa.waypoint.core.model.Geo.distance(start.point, here) > ELSEWHERE_M
        }

        val destination: Place? get() = stops.last().place
        val intermediate: List<PlanStop> get() = stops.drop(1).dropLast(1)
    }
    /** Navigating. Live route, guidance and remaining stops are in [AppUiState.nav]. */
    data class Trip(val stops: List<PlanStop>, val hud: Boolean = false) : MapMode
}

/** Farther from the start of a plan than this, "start" would send the driver there first. */
private const val ELSEWHERE_M = 300.0

sealed interface UpdateUi {
    data object Idle : UpdateUi
    data object Checking : UpdateUi
    data object UpToDate : UpdateUi
    data class Available(val update: AvailableUpdate) : UpdateUi
    data class Downloading(val update: AvailableUpdate, val progress: Float) : UpdateUi
    data class Ready(val update: AvailableUpdate) : UpdateUi
    data class Failed(val message: String) : UpdateUi
}

/** Finding the position again: under way, done, or the GPS is too weak for a good one here. */
enum class Calibration {
    RUNNING, DONE, WEAK;

    companion object { const val GOOD_M = 25f }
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
    /** False in the Google Play edition: Google Play brings its updates. */
    val selfUpdate: Boolean = io.github.jeelnadaa.waypoint.BuildConfig.SELF_UPDATE,
    val online: Boolean = true,
    val locationGranted: Boolean = false,
    /** A setting of the phone that makes the position worse than it could be. */
    val positionProblem: io.github.jeelnadaa.waypoint.core.location.PositionProblem? = null,
    val message: String? = null,
    val nav: io.github.jeelnadaa.waypoint.navigation.NavState? = null,
    val subtitle: io.github.jeelnadaa.waypoint.core.voice.Utterance? = null,
    val voices: List<io.github.jeelnadaa.waypoint.core.voice.VoicePack> = emptyList(),
    /** Downloadable theme and voice packs. */
    val packs: io.github.jeelnadaa.waypoint.core.packs.PacksState = io.github.jeelnadaa.waypoint.core.packs.PacksState(),
    /** Regions for offline routing (SPEC.md §7.2). */
    val routingAreas: io.github.jeelnadaa.waypoint.core.routing.AreasState = io.github.jeelnadaa.waypoint.core.routing.AreasState(),
    /** Whole countries of map and buildings (SPEC.md §4.2, §5.3). */
    val tiles: io.github.jeelnadaa.waypoint.core.map.OfflineTilesState = io.github.jeelnadaa.waypoint.core.map.OfflineTilesState(),
    /** Regions whose places can be downloaded (SPEC.md §7.3). */
    val searchAreas: io.github.jeelnadaa.waypoint.core.search.SearchAreasState = io.github.jeelnadaa.waypoint.core.search.SearchAreasState(),
    /** Resolved day/night flag for map style variants. */
    val mapIsNight: Boolean = true,
    val muted: Boolean = false,
    /** False when the phone has no speech service of its own; null until it was needed. */
    val phoneCanSpeak: Boolean? = null,
    /** World, voice and layers sheet over the map (also during a trip). */
    val quickOpen: Boolean = false,
    /** The position is being found again (sheet over the map); null = closed. */
    val calibration: Calibration? = null,
    /** The stops still ahead, open for changes during a trip; [stopsBusy] while a change is worked out. */
    val stopsOpen: Boolean = false,
    val stopsBusy: Boolean = false,
    /** A trip that was cut short and can go on. */
    val openTrip: io.github.jeelnadaa.waypoint.core.data.OpenTrip? = null,
    /** The app is a small window over another one. */
    val floating: Boolean = false,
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
) {
    /** Newer versions of what is on the phone. */
    val dataUpdates: DataUpdates by lazy { DataUpdates.of(tiles, routingAreas, searchAreas, packs) }
    val checkingData: Boolean get() = tiles.loading || routingAreas.loading || searchAreas.loading || packs.loading
    val dataCheckFailed: Boolean get() = routingAreas.catalogError != null || searchAreas.catalogError != null || packs.catalogError != null

    /** The voice picked: a pack id, [Settings.PHONE_VOICE], or null for the world's own. */
    val chosenVoice: String? get() = settings?.voiceWith(null)

    val worldVoiceName: String? get() = theme?.manifest?.defaultVoice?.let { voiceName(it) ?: packs.find(io.github.jeelnadaa.waypoint.core.packs.PackKind.VOICE, it)?.info?.name }

    /** Who is heard right now; null = the phone's own voice. The built-in voice stands in for one that is not there. */
    val speakingVoiceName: String?
        get() {
            val wanted = settings?.voiceWith(theme?.manifest?.defaultVoice)
            if (wanted == Settings.PHONE_VOICE && phoneCanSpeak != false) return null
            return voiceName(wanted) ?: voices.firstOrNull { !it.location.downloaded }?.manifest?.name
        }

    private fun voiceName(id: String?) = voices.firstOrNull { it.id == id }?.manifest?.name
}

/** Player state is separate from [AppUiState]: it changes ~20 times a second and only the map reads it. */
typealias PlayerFlowValue = PlayerState?
