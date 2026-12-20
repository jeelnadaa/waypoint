package io.github.jeelnadaa.waypoint.navigation

import io.github.jeelnadaa.waypoint.core.location.LocationFix
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteStop
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.core.nav.GuidanceEngine
import io.github.jeelnadaa.waypoint.core.nav.GuidanceEventType
import io.github.jeelnadaa.waypoint.core.nav.GuidanceState
import io.github.jeelnadaa.waypoint.core.voice.VoiceDirector
import io.github.jeelnadaa.waypoint.core.voice.Utterance
import io.github.jeelnadaa.waypoint.feature.game.TripResult
import io.github.jeelnadaa.waypoint.feature.game.TripTracker
import io.github.jeelnadaa.waypoint.game.GameRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Everything the trip screen, the notification and Android Auto show while navigating. */
data class NavState(
    val route: Route,
    /** Remaining stops including the destination (first = next). */
    val remainingStops: List<RouteStop>,
    val mode: TravelMode,
    val guidance: GuidanceState?,
    val rerouting: Boolean = false,
    val rerouteError: String? = null,
    /** Stops reached so far (mission checklist). */
    val stopsDone: Int = 0,
    /** What the trip earned, once arrived (SPEC.md Phase 2b). */
    val result: TripResult? = null,
)

/**
 * One navigation trip. Lives in the application (not a screen), so guidance and voice continue
 * when the screen is off; [NavigationService] feeds it GPS fixes.
 */
class NavigationSession(
    private val scope: CoroutineScope,
    private val router: suspend (stops: List<RouteStop>, mode: TravelMode, units: Units) -> List<Route>,
    private val say: (Utterance) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
    private val game: GameRecorder? = null,
) {
    private var tracker: TripTracker? = null
    private val _state = MutableStateFlow<NavState?>(null)
    val state: StateFlow<NavState?> = _state

    private var engine: GuidanceEngine? = null
    private var director: VoiceDirector? = null
    private var units = Units.METRIC
    private var rerouteJob: Job? = null

    val active: Boolean get() = _state.value != null

    fun start(route: Route, stops: List<RouteStop>, mode: TravelMode, units: Units, director: VoiceDirector) {
        this.units = units
        this.director = director
        engine = GuidanceEngine(route, units, clock)
        tracker = game?.takeIf { it.ready }?.startTrip(clock())
        _state.value = NavState(route, stops.drop(1), mode, guidance = null)
    }

    fun stop() {
        // A trip ended early still counts its distance (no arrival bonus).
        val t = tracker
        if (t != null && _state.value?.result == null && t.meters > 100) {
            scope.launch { game?.finish(t, arrived = false, nowMs = clock()) }
        }
        tracker = null
        rerouteJob?.cancel()
        engine = null
        director = null
        _state.value = null
    }

    fun onFix(fix: LocationFix) {
        val e = engine ?: return
        val update = e.update(fix.point, fix.speedMps, fix.accuracyMeters.toDouble())
        tracker?.onFix(fix.point, fix.accuracyMeters.toDouble(), fix.speedMps)
        update.events.forEach { ev ->
            director?.utteranceFor(ev)?.let(say)
            if (ev.type == GuidanceEventType.ARRIVED_STOP) {
                tracker?.let { it.stopsReached++ }
                _state.update { s -> s?.copy(remainingStops = s.remainingStops.drop(1), stopsDone = s.stopsDone + 1) }
            }
            if (ev.type == GuidanceEventType.ARRIVED) {
                val t = tracker
                if (t != null && game != null) scope.launch {
                    val result = game.finish(t, arrived = true, nowMs = clock())
                    _state.update { it?.copy(result = result) }
                }
                tracker = null
            }
        }
        _state.update { it?.copy(guidance = update.state) }
        if (update.rerouteNeeded) reroute(fix)
    }

    private fun reroute(fix: LocationFix) {
        val s = _state.value ?: return
        if (rerouteJob?.isActive == true) return
        _state.update { it?.copy(rerouting = true, rerouteError = null) }
        rerouteJob = scope.launch {
            val from = RouteStop(fix.point, headingDeg = fix.bearingDeg)
            val result = runCatching { router(listOf(from) + s.remainingStops, s.mode, units) }
            result.onSuccess { routes ->
                val r = routes.firstOrNull() ?: return@onSuccess
                engine?.replaceRoute(r)
                _state.update { it?.copy(route = r, rerouting = false) }
            }.onFailure { err ->
                _state.update { it?.copy(rerouting = false, rerouteError = err.message ?: "offline") }
            }
        }
    }
}
