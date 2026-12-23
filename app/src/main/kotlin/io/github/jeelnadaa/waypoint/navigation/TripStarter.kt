package io.github.jeelnadaa.waypoint.navigation

import android.app.Application
import android.util.Log
import io.github.jeelnadaa.waypoint.AppGraph
import io.github.jeelnadaa.waypoint.core.data.Settings
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Place
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteStop
import io.github.jeelnadaa.waypoint.core.model.SavedPlaceKind
import io.github.jeelnadaa.waypoint.core.model.StopOrder
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.core.nav.ValhallaClient
import io.github.jeelnadaa.waypoint.core.themes.ThemePack
import io.github.jeelnadaa.waypoint.core.voice.VoiceDirector
import io.github.jeelnadaa.waypoint.core.voice.VoicePack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Starts and ends trips the same way from the phone and from Android Auto: the world's words,
 * the chosen voice, the navigation session and its foreground service.
 */
class TripStarter(private val app: Application, private val graph: AppGraph) {

    suspend fun start(route: Route, stops: List<RouteStop>, mode: TravelMode, alternatives: List<Route> = emptyList()) {
        val settings = graph.settings.settings.first()
        val theme = graph.themes.byId(settings.themeId)
        // Driving off: the car is no longer where it was parked.
        if (mode == TravelMode.DRIVE) graph.places.deleteKind(SavedPlaceKind.PARKED)
        graph.navigation.start(route, stops, mode, settings.units, director(settings, theme), alternatives)
        followSettings()
        graph.fetchVoice()
        remember()
        try {
            NavigationService.start(app)
        } catch (e: IllegalStateException) {
            // Android 12+ refuses a foreground service started from the background. The car session
            // keeps guidance running while it is connected; the phone starts it from the foreground.
            Log.w("Waypoint", "Navigation service not started: ${e.message}")
        }
    }

    private val stopLock = Mutex()

    /** Adds a stop to the running trip where it costs the least extra way. See [changeStops]. */
    suspend fun addStop(place: Place, here: GeoPoint?, units: Units): String? =
        changeStops(here, units) { from, left ->
            if (left.size - 1 >= ValhallaClient.MAX_STOPS) return@changeStops null
            val at = StopOrder.insertAt(listOf(from) + left.map { it.point }, place.point) - 1
            left.toMutableList().apply { add(at.coerceIn(0, left.lastIndex), RouteStop(place.point, place.name)) }
        }.also { if (it == null) graph.places.addRecent(place) }

    /** Takes a stop that is still ahead out of the running trip. Without the last one, the trip ends at the one before. */
    suspend fun removeStop(stop: RouteStop, here: GeoPoint?, units: Units): String? =
        changeStops(here, units) { _, left -> if (left.size < 2 || stop !in left) null else left - stop }

    /** Moves a stop that is still ahead [by] places. */
    suspend fun moveStop(stop: RouteStop, by: Int, here: GeoPoint?, units: Units): String? =
        changeStops(here, units) { _, left ->
            val from = left.indexOf(stop)
            if (from < 0 || from + by !in left.indices) null else left.toMutableList().apply { add(from + by, removeAt(from)) }
        }

    /**
     * Other stops for the running trip, worked out from the ones still ahead. One change at a time, so two quick ones
     * both count. Null when it worked, else why not ("" when there was nothing to change or the trip is over).
     */
    private suspend fun changeStops(here: GeoPoint?, units: Units, edit: (from: GeoPoint, left: List<RouteStop>) -> List<RouteStop>?): String? = stopLock.withLock {
        repeat(3) {
            val nav = graph.navigation.state.value ?: return ""
            val left = nav.remainingStops
            if (left.isEmpty() || nav.guidance?.arrived == true) return ""
            val from = here ?: graph.navigation.lastPoint ?: nav.route.points.first()
            // A trip never ends at a place that is only driven through.
            val stops = edit(from, left)?.let { it.dropLast(1) + it.last().copy(passThrough = false) } ?: return ""
            val routes = try {
                graph.route(listOf(RouteStop(from)) + stops, nav.mode, units)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return e.message ?: e.javaClass.simpleName
            }
            val route = routes.firstOrNull() ?: return ""
            // A stop was reached while the route was on its way: work it out again from there.
            if (graph.navigation.state.value?.remainingStops != left) return@repeat
            graph.navigation.replaceStops(route, stops, routes.drop(1))
            return null
        }
        ""
    }

    private var memoryJob: Job? = null

    /** What is still ahead is written down, so the trip can go on after Android closed the app or the phone restarted. */
    private fun remember() {
        memoryJob?.cancel()
        memoryJob = graph.appScope.launch {
            graph.navigation.state.filterNotNull().map { if (it.guidance?.arrived == true) null else it.remainingStops to it.mode }.distinctUntilChanged()
                .collect { open -> withContext(Dispatchers.IO) { runCatching { if (open == null) graph.tripMemory.clear() else graph.tripMemory.save(open.first, open.second) } } }
        }
    }

    private var settingsJob: Job? = null

    private suspend fun director(settings: Settings, theme: ThemePack) = VoiceDirector(voiceFor(settings, theme), theme.lexicon, settings.units, backup = graph.voices.builtIn())

    /** World, voice or units changed mid-trip (or a voice finished downloading): guidance switches at once. */
    private fun followSettings() {
        settingsJob?.cancel()
        settingsJob = graph.appScope.launch {
            combine(
                graph.settings.settings.distinctUntilChangedBy { listOf(it.themeId, it.voiceFollowsTheme, it.voiceId, it.units) },
                graph.packsChanged.map { }.onStart { emit(Unit) },
            ) { s, _ -> s }.drop(1).collect { s ->
                graph.navigation.setDirector(director(s, graph.themes.byId(s.themeId)), s.units)
            }
        }
    }

    fun end() {
        rememberParking()
        settingsJob?.cancel()
        memoryJob?.cancel()
        graph.appScope.launch(Dispatchers.IO) { graph.tripMemory.clear() }
        graph.navigation.stop()
        NavigationService.stop(app)
    }

    /** A drive that reached its end leaves the car here. */
    private fun rememberParking() {
        val nav = graph.navigation.state.value ?: return
        if (nav.mode != TravelMode.DRIVE || nav.guidance?.arrived != true) return
        val here = graph.navigation.lastPoint ?: nav.route.points.lastOrNull() ?: return
        val by = nav.remainingStops.lastOrNull()?.name.orEmpty()
        graph.appScope.launch { graph.places.save("", Place("parked", "", here, by), SavedPlaceKind.PARKED) }
    }

    /** The voice in use; the built-in one while that is not on the phone. Null = the phone's own voice. */
    suspend fun voiceFor(settings: Settings, theme: ThemePack?): VoicePack? {
        val id = settings.voiceWith(theme?.manifest?.defaultVoice)
        return if (id == Settings.PHONE_VOICE) null else graph.voices.byId(id) ?: graph.voices.builtIn()
    }
}
