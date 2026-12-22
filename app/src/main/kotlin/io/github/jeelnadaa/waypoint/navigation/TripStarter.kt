package io.github.jeelnadaa.waypoint.navigation

import android.app.Application
import android.util.Log
import io.github.jeelnadaa.waypoint.AppGraph
import io.github.jeelnadaa.waypoint.core.data.Settings
import io.github.jeelnadaa.waypoint.core.model.Place
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteStop
import io.github.jeelnadaa.waypoint.core.model.SavedPlaceKind
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.core.themes.ThemePack
import io.github.jeelnadaa.waypoint.core.voice.VoiceDirector
import io.github.jeelnadaa.waypoint.core.voice.VoicePack
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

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
        try {
            NavigationService.start(app)
        } catch (e: IllegalStateException) {
            // Android 12+ refuses a foreground service started from the background. The car session
            // keeps guidance running while it is connected; the phone starts it from the foreground.
            Log.w("Waypoint", "Navigation service not started: ${e.message}")
        }
    }

    private val stopLock = kotlinx.coroutines.sync.Mutex()

    /**
     * Adds a stop to the running trip where it costs the least extra way. One at a time, so two quick ones both stay.
     * Null when it worked, else why not ("" when the trip is full or over).
     */
    suspend fun addStop(place: Place, here: io.github.jeelnadaa.waypoint.core.model.GeoPoint?, units: io.github.jeelnadaa.waypoint.core.model.Units): String? {
        stopLock.lock()
        try {
            repeat(3) {
                val nav = graph.navigation.state.value ?: return ""
                val left = nav.remainingStops
                if (left.isEmpty() || nav.guidance?.arrived == true || left.size - 1 >= io.github.jeelnadaa.waypoint.core.nav.ValhallaClient.MAX_STOPS) return ""
                val from = here ?: graph.navigation.lastPoint ?: nav.route.points.first()
                val at = io.github.jeelnadaa.waypoint.core.model.StopOrder.insertAt(listOf(from) + left.map { it.point }, place.point) - 1
                val stops = left.toMutableList().apply { add(at.coerceIn(0, left.lastIndex), RouteStop(place.point, place.name)) }
                val routes = try {
                    graph.route(listOf(RouteStop(from)) + stops, nav.mode, units)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    return e.message ?: e.javaClass.simpleName
                }
                val route = routes.firstOrNull() ?: return ""
                // A stop was reached while the route was on its way: work it out again from there.
                if (graph.navigation.state.value?.remainingStops != left) return@repeat
                graph.navigation.replaceStops(route, stops, routes.drop(1))
                graph.places.addRecent(place)
                return null
            }
            return ""
        } finally {
            stopLock.unlock()
        }
    }

    private var settingsJob: Job? = null

    private suspend fun director(settings: Settings, theme: ThemePack) = VoiceDirector(voiceFor(settings, theme), theme.lexicon, settings.units)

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

    /** The world's own voice when "voice follows world" is on, else the chosen one (null = phone TTS). */
    suspend fun voiceFor(settings: Settings, theme: ThemePack?): VoicePack? {
        val id = if (settings.voiceFollowsTheme) theme?.manifest?.defaultVoice else settings.voiceId
        return graph.voices.byId(id)
    }
}
