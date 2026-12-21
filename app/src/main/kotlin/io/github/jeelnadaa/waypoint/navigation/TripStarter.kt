package io.github.jeelnadaa.waypoint.navigation

import android.app.Application
import android.util.Log
import io.github.jeelnadaa.waypoint.AppGraph
import io.github.jeelnadaa.waypoint.core.data.Settings
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteStop
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.core.themes.ThemePack
import io.github.jeelnadaa.waypoint.core.voice.VoiceDirector
import io.github.jeelnadaa.waypoint.core.voice.VoicePack
import kotlinx.coroutines.flow.first

/**
 * Starts and ends trips the same way from the phone and from Android Auto: the world's words,
 * the chosen voice, the navigation session and its foreground service.
 */
class TripStarter(private val app: Application, private val graph: AppGraph) {

    suspend fun start(route: Route, stops: List<RouteStop>, mode: TravelMode, alternatives: List<Route> = emptyList()) {
        val settings = graph.settings.settings.first()
        val theme = graph.themes.byId(settings.themeId)
        val director = VoiceDirector(voiceFor(settings, theme), theme.lexicon, settings.units)
        graph.navigation.start(route, stops, mode, settings.units, director, alternatives)
        try {
            NavigationService.start(app)
        } catch (e: IllegalStateException) {
            // Android 12+ refuses a foreground service started from the background. The car session
            // keeps guidance running while it is connected; the phone starts it from the foreground.
            Log.w("Waypoint", "Navigation service not started: ${e.message}")
        }
    }

    fun end() {
        graph.navigation.stop()
        NavigationService.stop(app)
    }

    /** The world's own voice when "voice follows world" is on, else the chosen one (null = phone TTS). */
    suspend fun voiceFor(settings: Settings, theme: ThemePack?): VoicePack? {
        val id = if (settings.voiceFollowsTheme) theme?.manifest?.defaultVoice else settings.voiceId
        return graph.voices.byId(id)
    }
}
