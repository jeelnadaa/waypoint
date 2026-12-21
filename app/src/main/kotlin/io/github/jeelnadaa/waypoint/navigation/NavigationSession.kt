package io.github.jeelnadaa.waypoint.navigation

import io.github.jeelnadaa.waypoint.core.location.LocationFix
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteAttributes
import io.github.jeelnadaa.waypoint.core.model.RouteStop
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.core.nav.GuidanceEngine
import io.github.jeelnadaa.waypoint.core.nav.GuidanceEventType
import io.github.jeelnadaa.waypoint.core.nav.GuidanceState
import io.github.jeelnadaa.waypoint.core.nav.RouteAlternatives
import io.github.jeelnadaa.waypoint.core.voice.Utterance
import io.github.jeelnadaa.waypoint.core.voice.VoiceDirector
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
    /** Live alternative routes displayed on the map so the driver can switch with one tap. */
    val alternatives: List<Route> = emptyList(),
    /** Game-layer heat level (0..5) when speeding above posted speed limits. */
    val heatLevel: Int = 0,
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
    private val attributeLookup: (suspend (Route) -> RouteAttributes)? = null,
) {
    private var tracker: TripTracker? = null
    private val _state = MutableStateFlow<NavState?>(null)
    val state: StateFlow<NavState?> = _state

    private var engine: GuidanceEngine? = null
    private var director: VoiceDirector? = null
    private var units = Units.METRIC
    private var rerouteJob: Job? = null
    private var altRefreshJob: Job? = null
    private var attrJob: Job? = null
    private var lastAltRefreshMs = Long.MIN_VALUE / 2
    private var lastFix: LocationFix? = null

    val active: Boolean get() = _state.value != null

    fun start(
        route: Route,
        stops: List<RouteStop>,
        mode: TravelMode,
        units: Units,
        director: VoiceDirector,
        alternatives: List<Route> = emptyList(),
    ) {
        this.units = units
        this.director = director
        rerouteJob?.cancel()
        altRefreshJob?.cancel()
        attrJob?.cancel()
        lastAltRefreshMs = clock()
        engine = GuidanceEngine(route, units, clock)
        tracker = game?.takeIf { it.ready }?.startTrip(clock())
        val distinctAlts = if (stops.size <= 2) RouteAlternatives.distinctAlternatives(route, alternatives) else emptyList()
        _state.value = NavState(route, stops.drop(1), mode, guidance = null, alternatives = distinctAlts)
        fetchAttributes(route)
    }

    fun stop() {
        // A trip ended early still counts its distance (no arrival bonus).
        val t = tracker
        if (t != null && _state.value?.result == null && t.meters > 100) {
            scope.launch { game?.finish(t, arrived = false, nowMs = clock()) }
        }
        tracker = null
        rerouteJob?.cancel()
        altRefreshJob?.cancel()
        attrJob?.cancel()
        engine = null
        director = null
        lastFix = null
        _state.value = null
    }

    /**
     * Switches live to alternative route [index] (1-based: 0 is already active, 1..n are [NavState.alternatives]).
     * Keeps the previously active route available as an alternative so the driver can switch back easily.
     */
    fun switchRoute(index: Int): Boolean {
        val s = _state.value ?: return false
        if (index <= 0) return false
        val chosen = s.alternatives.getOrNull(index - 1) ?: return false
        val newAlts = buildList {
            add(s.route)
            s.alternatives.forEachIndexed { i, r -> if (i != index - 1) add(r) }
        }
        rerouteJob?.cancel()
        engine?.replaceRoute(chosen)
        _state.update { cur ->
            cur?.copy(
                route = chosen,
                alternatives = RouteAlternatives.distinctAlternatives(chosen, newAlts),
                rerouting = false,
                rerouteError = null,
            )
        }
        lastFix?.let { fix -> onFix(fix) }
        if (chosen.attributes.isEmpty) fetchAttributes(chosen)
        return true
    }

    /** Replaces the active trip after adding/editing stops while navigating (e.g. from Android Auto). */
    fun replaceStops(newRoute: Route, remainingStops: List<RouteStop>, alternatives: List<Route> = emptyList()) {
        if (_state.value == null) return
        rerouteJob?.cancel()
        altRefreshJob?.cancel()
        engine?.replaceRoute(newRoute)
        val distinctAlts = if (remainingStops.size <= 1) RouteAlternatives.distinctAlternatives(newRoute, alternatives) else emptyList()
        _state.update { cur ->
            cur?.copy(
                route = newRoute,
                remainingStops = remainingStops,
                alternatives = distinctAlts,
                rerouting = false,
                rerouteError = null,
            )
        }
        if (newRoute.attributes.isEmpty) fetchAttributes(newRoute)
    }

    fun onFix(fix: LocationFix) {
        val e = engine ?: return
        lastFix = fix
        val now = clock()
        val update = e.update(fix.point, fix.speedMps, fix.accuracyMeters.toDouble())
        tracker?.onFix(fix.point, fix.accuracyMeters.toDouble(), fix.speedMps)
        val heat = tracker?.onSpeedSample(fix.speedMps, update.state.speedLimitKmh, now) ?: 0
        update.events.forEach { ev ->
            director?.utteranceFor(ev)?.let(say)
            if (ev.type == GuidanceEventType.ARRIVED_STOP) {
                tracker?.let { it.stopsReached++ }
                _state.update { s -> s?.copy(remainingStops = s.remainingStops.drop(1), stopsDone = s.stopsDone + 1) }
            }
            if (ev.type == GuidanceEventType.SPEEDING) {
                tracker?.let { it.speedingViolations++ }
            }
            if (ev.type == GuidanceEventType.ARRIVED) {
                altRefreshJob?.cancel()
                val t = tracker
                if (t != null && game != null) scope.launch {
                    val result = game.finish(t, arrived = true, nowMs = now)
                    _state.update { it?.copy(result = result, alternatives = emptyList()) }
                } else {
                    _state.update { it?.copy(alternatives = emptyList()) }
                }
                tracker = null
            }
        }
        _state.update { it?.copy(guidance = update.state, heatLevel = heat) }
        if (update.rerouteNeeded) {
            reroute(fix)
        } else {
            maybeRefreshAlternatives(fix, update.state, now)
        }
    }

    private fun fetchAttributes(route: Route) {
        val lookup = attributeLookup ?: return
        if (route.points.size < 2 || !route.attributes.isEmpty) return
        attrJob?.cancel()
        attrJob = scope.launch {
            val attrs = runCatching { lookup(route) }.getOrNull() ?: return@launch
            if (!attrs.isEmpty && _state.value?.route === route) {
                engine?.updateAttributes(attrs)
                _state.update { s -> if (s?.route === route) s.copy(route = route.copy(attributes = attrs)) else s }
            }
        }
    }

    private fun maybeRefreshAlternatives(fix: LocationFix, guidance: GuidanceState, now: Long) {
        val s = _state.value ?: return
        if (guidance.arrived || guidance.offRoute || s.rerouting) return
        // Valhalla returns alternatives only for single-destination trips (SPEC.md §7).
        if (s.remainingStops.size != 1) return
        if (guidance.distanceRemaining < ALT_REFRESH_MIN_REMAINING_M) return
        if (now - lastAltRefreshMs < ALT_REFRESH_EVERY_MS) return
        if (altRefreshJob?.isActive == true) return
        lastAltRefreshMs = now
        altRefreshJob = scope.launch {
            val from = RouteStop(fix.point, headingDeg = fix.bearingDeg)
            val fetched = runCatching { router(listOf(from) + s.remainingStops, s.mode, units) }.getOrNull() ?: return@launch
            _state.update { cur ->
                if (cur == null || cur.rerouting || cur.guidance?.arrived == true) return@update cur
                val alts = RouteAlternatives.distinctAlternatives(cur.route, fetched)
                cur.copy(alternatives = alts)
            }
        }
    }

    private fun reroute(fix: LocationFix) {
        val s = _state.value ?: return
        if (rerouteJob?.isActive == true) return
        altRefreshJob?.cancel()
        _state.update { it?.copy(rerouting = true, rerouteError = null, alternatives = emptyList()) }
        rerouteJob = scope.launch {
            val from = RouteStop(fix.point, headingDeg = fix.bearingDeg)
            val result = runCatching { router(listOf(from) + s.remainingStops, s.mode, units) }
            result.onSuccess { routes ->
                val r = routes.firstOrNull() ?: return@onSuccess
                engine?.replaceRoute(r)
                val alts = if (s.remainingStops.size == 1) RouteAlternatives.distinctAlternatives(r, routes.drop(1)) else emptyList()
                lastAltRefreshMs = clock()
                _state.update { it?.copy(route = r, rerouting = false, alternatives = alts) }
                fetchAttributes(r)
            }.onFailure { err ->
                _state.update { it?.copy(rerouting = false, rerouteError = err.message ?: "offline") }
            }
        }
    }

    companion object {
        const val ALT_REFRESH_EVERY_MS = 120_000L
        const val ALT_REFRESH_MIN_REMAINING_M = 800.0
    }
}
