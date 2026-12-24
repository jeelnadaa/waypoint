package io.github.jeelnadaa.waypoint.navigation

import io.github.jeelnadaa.waypoint.core.location.LocationFix
import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.RoadSpot
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteAttributes
import io.github.jeelnadaa.waypoint.core.model.RouteProgress
import io.github.jeelnadaa.waypoint.core.model.RouteStop
import io.github.jeelnadaa.waypoint.core.model.RouteTraffic
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.core.model.withTraffic
import io.github.jeelnadaa.waypoint.core.nav.GuidanceEngine
import io.github.jeelnadaa.waypoint.core.nav.GuidanceEventType
import io.github.jeelnadaa.waypoint.core.nav.GuidanceState
import io.github.jeelnadaa.waypoint.core.nav.OwnPace
import io.github.jeelnadaa.waypoint.core.nav.RoadSense
import io.github.jeelnadaa.waypoint.core.nav.RouteAlternatives
import io.github.jeelnadaa.waypoint.core.voice.Utterance
import io.github.jeelnadaa.waypoint.core.voice.VoiceDirector
import io.github.jeelnadaa.waypoint.feature.game.TripResult
import io.github.jeelnadaa.waypoint.feature.game.TripTracker
import io.github.jeelnadaa.waypoint.game.GameRecorder
import kotlinx.coroutines.CancellationException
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
    /** For each alternative, seconds it takes more (or, negative, less) than staying on this route from here. */
    val alternativeDeltas: List<Double> = emptyList(),
    /** Game-layer heat level (0..5) when speeding above posted speed limits. */
    val heatLevel: Int = 0,
    /** Driving against the direction of a one-way road; the route shown is the legal way on from there. */
    val wrongSide: Boolean = false,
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
    private val trafficLookup: (suspend (Route) -> RouteTraffic?)? = null,
    /** One route as fast as possible, without live traffic; that and other ways follow once it is shown. */
    private val quickRouter: (suspend (stops: List<RouteStop>, mode: TravelMode, units: Units) -> List<Route>)? = null,
    /** Learns from every trip how long this driver takes. */
    private val ownPace: OwnPace? = null,
    private val onLearned: () -> Unit = {},
) {
    private var tracker: TripTracker? = null
    private val _state = MutableStateFlow<NavState?>(null)
    val state: StateFlow<NavState?> = _state

    private var engine: GuidanceEngine? = null
    private var director: VoiceDirector? = null
    private var units = Units.METRIC
    private var rerouteJob: Job? = null
    private var reroutingFrom: GeoPoint? = null
    private var routedFromWrongSide = false
    private var altRefreshJob: Job? = null
    private var attrJob: Job? = null
    private var lastAltRefreshMs = Long.MIN_VALUE / 2
    private var lastFix: LocationFix? = null

    /** The last position guidance saw. */
    val lastPoint: io.github.jeelnadaa.waypoint.core.model.GeoPoint? get() = lastFix?.point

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
        engine = GuidanceEngine(route, units, clock, own = ownPace)
        tracker = game?.takeIf { it.ready }?.startTrip(clock())
        val distinctAlts = if (stops.size <= 2) RouteAlternatives.distinctAlternatives(route, alternatives) else emptyList()
        _state.value = NavState(route, stops.drop(1), mode, guidance = null, alternatives = distinctAlts, alternativeDeltas = distinctAlts.map { it.durationSeconds - route.durationSeconds })
        fetchAttributes(route)
    }

    /** A new voice, world or unit setting while driving: the next line is already spoken by it. */
    fun setDirector(director: VoiceDirector, units: Units) {
        if (engine == null) return
        this.director = director
        this.units = units
    }

    private fun learnPace() {
        if (ownPace?.learn() == true) onLearned()
    }

    fun stop() {
        if (engine != null) learnPace()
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
        rematching = false
        routedFromWrongSide = false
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
        val gained = s.alternativeDeltas.getOrElse(index - 1) { 0.0 }
        val others = listOf(s.route to 0.0) + s.alternatives.mapIndexed { i, r -> r to s.alternativeDeltas.getOrElse(i) { 0.0 } }.filterIndexed { i, _ -> i != index - 1 }
        val kept = RouteAlternatives.distinctAlternatives(chosen, others.map { it.first })
        rerouteJob?.cancel()
        altRefreshJob?.cancel()
        engine?.replaceRoute(chosen)
        _state.update { cur ->
            cur?.copy(
                route = chosen,
                alternatives = kept,
                alternativeDeltas = kept.map { r -> others.first { it.first === r }.second - gained },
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
                alternativeDeltas = distinctAlts.map { it.durationSeconds - newRoute.durationSeconds },
                rerouting = false,
                rerouteError = null,
            )
        }
        if (newRoute.attributes.isEmpty) fetchAttributes(newRoute)
    }

    private var rematching = false

    /** The next fix is matched to the route as if it were the first; off the route, a new way is found at once. */
    fun rematch() {
        if (engine == null) return
        rematching = true
        lastFix = null
    }

    fun onFix(fix: LocationFix) {
        val e = engine ?: return
        lastFix = fix
        val now = clock()
        val fresh = rematching.also { rematching = false }
        if (fresh) e.rematch()
        val update = e.update(fix.point, fix.speedMps, fix.accuracyMeters.toDouble(), fix.bearingDeg, senseOf(fix))
        tracker?.onFix(fix.point, fix.accuracyMeters.toDouble(), fix.speedMps)
        val heat = tracker?.onSpeedSample(fix.speedMps, update.state.speedLimitKmh, now) ?: 0
        update.events.forEach { ev ->
            director?.utterancesFor(ev)?.forEach(say)
            if (ev.type == GuidanceEventType.ARRIVED_STOP) {
                tracker?.let { it.stopsReached++ }
                // Pass-through stops on the way there have no arrival of their own.
                _state.update { s -> s?.passed(s.remainingStops.indexOfFirst { !it.passThrough } + 1) }
            }
            if (ev.type == GuidanceEventType.SPEEDING) {
                tracker?.let { it.speedingViolations++ }
            }
            if (ev.type == GuidanceEventType.ARRIVED) {
                learnPace()
                altRefreshJob?.cancel()
                val t = tracker
                if (t != null && game != null) scope.launch {
                    val result = game.finish(t, arrived = true, nowMs = now)
                    _state.update { it?.copy(result = result, alternatives = emptyList(), alternativeDeltas = emptyList()) }
                } else {
                    _state.update { it?.copy(alternatives = emptyList(), alternativeDeltas = emptyList()) }
                }
                tracker = null
            }
        }
        dropPassedThrough(update.state)
        _state.update { it?.copy(guidance = update.state, heatLevel = heat, wrongSide = fix.road?.against == true && !update.state.arrived) }
        val lost = fresh && !update.state.arrived && (update.state.progress?.offRouteDistance ?: 0.0) > maxOf(GuidanceEngine.OFF_ROUTE_MIN_M, 1.5 * fix.accuracyMeters)
        if (update.rerouteNeeded || lost) {
            reroute(fix)
        } else {
            dropPassedAlternatives(fix)
            maybeRefresh(fix, update.state, now)
        }
    }

    private fun senseOf(fix: LocationFix): RoadSense {
        val road = fix.road ?: return RoadSense.UNKNOWN
        if (!road.against) routedFromWrongSide = false
        return when {
            road.kind == RoadSpot.Kind.ROUTE -> RoadSense.ON_ROUTE
            road.kind != RoadSpot.Kind.OTHER -> RoadSense.UNKNOWN
            // The way on from the wrong side is worked out once; from then on only getting off it changes anything.
            road.against && routedFromWrongSide -> RoadSense.WAIT
            else -> RoadSense.LEFT
        }
    }

    private fun NavState.passed(count: Int) = copy(remainingStops = remainingStops.drop(count), stopsDone = stopsDone + count)

    /** A pass-through stop behind the driver is done: a reroute must not lead back to it. */
    private fun dropPassedThrough(g: GuidanceState) {
        val s = _state.value ?: return
        val stop = s.remainingStops.firstOrNull()?.takeIf { it.passThrough && s.remainingStops.size > 1 } ?: return
        val along = g.progress?.takeIf { !g.offRoute && it.offRouteDistance <= GuidanceEngine.NEAR_M }?.distanceAlong ?: return
        if (along > RouteProgress.compute(s.route.points, stop.point).distanceAlong + 30) _state.update { it?.passed(1) }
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

    /** Once the driver has passed the fork, an alternative can no longer be taken: it leaves the map. */
    private fun dropPassedAlternatives(fix: LocationFix) {
        val s = _state.value ?: return
        if (s.alternatives.isEmpty()) return
        val open = s.alternatives.indices.filter { RouteProgress.compute(s.alternatives[it].points, fix.point).offRouteDistance <= PASSED_ALTERNATIVE_M }
        if (open.size == s.alternatives.size) return
        _state.update { it?.copy(alternatives = open.map(s.alternatives::get), alternativeDeltas = open.map { i -> s.alternativeDeltas.getOrElse(i) { 0.0 } }) }
    }

    /** Every two minutes: live traffic on this route, and other ways from here with their times compared to staying. */
    private fun maybeRefresh(fix: LocationFix, guidance: GuidanceState, now: Long) {
        val s = _state.value ?: return
        if (guidance.arrived || guidance.offRoute || s.rerouting) return
        if (guidance.distanceRemaining < ALT_REFRESH_MIN_REMAINING_M) return
        if (now - lastAltRefreshMs < ALT_REFRESH_EVERY_MS) return
        if (altRefreshJob?.isActive == true) return
        lastAltRefreshMs = now
        altRefreshJob = scope.launch {
            trafficLookup?.let { lookup ->
                val live = runCatching { lookup(s.route) }.getOrNull()
                if (live != null && _state.value?.route === s.route) {
                    engine?.updateTraffic(live)
                    _state.update { it?.copy(route = s.route.withTraffic(live).copy(attributes = it.route.attributes)) }
                    lastFix?.let(::onFix)
                }
            }
            // Valhalla returns alternatives only for single-destination trips (SPEC.md §7).
            if (s.remainingStops.size != 1) return@launch
            val from = startAt(fix, s.mode)
            val fetched = runCatching { router(listOf(from) + s.remainingStops, s.mode, units) }.getOrNull() ?: return@launch
            _state.update { cur ->
                if (cur == null || cur.rerouting || cur.guidance?.arrived == true) return@update cur
                val alts = RouteAlternatives.distinctAlternatives(cur.route, fetched)
                // The new routes start here, so they compare with what is left of this one, not with all of it.
                val left = cur.guidance?.plannedSecondsRemaining ?: cur.route.durationSeconds
                cur.copy(alternatives = alts, alternativeDeltas = alts.map { it.durationSeconds - left })
            }
        }
    }

    /** On foot any direction is as good as another, and slowly moving its GPS direction is noise. */
    private fun startAt(fix: LocationFix, mode: TravelMode) =
        // On the very road that was recognised: a few metres decide between two sides of it.
        RouteStop(fix.road?.point ?: fix.point, headingDeg = fix.bearingDeg?.takeIf { mode != TravelMode.WALK && (fix.speedMps ?: 0.0) >= GuidanceEngine.COURSE_MIN_MPS })

    private fun reroute(fix: LocationFix) {
        val s = _state.value ?: return
        // A second wrong turn while the first is still being worked out: what comes back would be out of date.
        if (rerouteJob?.isActive == true && reroutingFrom?.let { Geo.distance(it, fix.point) < OUTDATED_M } != false) return
        rerouteJob?.cancel()
        reroutingFrom = fix.point
        routedFromWrongSide = fix.road?.against == true
        altRefreshJob?.cancel()
        _state.update { it?.copy(rerouting = true, rerouteError = null, alternatives = emptyList(), alternativeDeltas = emptyList()) }
        rerouteJob = scope.launch {
            val from = startAt(fix, s.mode)
            val stops = listOf(from) + s.remainingStops
            val result = try {
                Result.success((quickRouter ?: router)(stops, s.mode, units))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            result.onSuccess { routes ->
                val r = routes.firstOrNull() ?: return@onSuccess
                engine?.replaceRoute(r)
                val alts = if (s.remainingStops.size == 1) RouteAlternatives.distinctAlternatives(r, routes.drop(1)) else emptyList()
                // Live traffic and other ways are looked up with the next position.
                lastAltRefreshMs = if (quickRouter == null) clock() else Long.MIN_VALUE / 2
                _state.update { it?.copy(route = r, rerouting = false, alternatives = alts, alternativeDeltas = alts.map { a -> a.durationSeconds - r.durationSeconds }) }
                fetchAttributes(r)
            }.onFailure { err ->
                _state.update { it?.copy(rerouting = false, rerouteError = err.message ?: "offline") }
            }
        }
    }

    companion object {
        const val OUTDATED_M = 60.0
        const val ALT_REFRESH_EVERY_MS = 120_000L
        const val ALT_REFRESH_MIN_REMAINING_M = 800.0
        /** This far from an alternative's line, its fork is behind the driver. */
        const val PASSED_ALTERNATIVE_M = 120.0
    }
}
