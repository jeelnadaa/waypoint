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
