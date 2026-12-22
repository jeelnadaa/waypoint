package io.github.jeelnadaa.waypoint.core.routing

import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteAttributes
import io.github.jeelnadaa.waypoint.core.model.RouteStop
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.core.nav.RoadTimes
import io.github.jeelnadaa.waypoint.core.nav.RouteAttributeLookup
import io.github.jeelnadaa.waypoint.core.nav.Router
import io.github.jeelnadaa.waypoint.core.nav.RoutingException
import io.github.jeelnadaa.waypoint.core.nav.ValhallaClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Valhalla's /route and /trace_attributes on some tiles: the phone's engine in the app, a fake in tests. */
fun interface RouteEngine : AutoCloseable {
    fun routeJson(request: String): String
    fun traceAttributesJson(request: String): String = """{"edges":[]}"""
    override fun close() = Unit
}

/**
 * Routes on the phone when a downloaded region covers every stop (no network, no rate limit), otherwise with the
 * online server. If the phone's engine fails, the online server is tried; if the network fails and a region
 * covers the trip, the phone's engine is used (SPEC.md §7.2).
 */
class HybridRouter(
    private val online: Router,
    private val request: ValhallaClient,
    private val areas: () -> List<InstalledArea>,
    private val onlineAttributes: RouteAttributeLookup? = null,
    private val engineFor: (InstalledArea) -> RouteEngine,
) : Router, RouteAttributeLookup {
    private val lock = Mutex()
    private var open: Pair<String, RouteEngine>? = null

    /** Which engine answered the last request (shown in the planner, used by tests). */
    @Volatile var lastSource: Source = Source.ONLINE
        private set

    enum class Source { DEVICE, ONLINE }

    override suspend fun route(stops: List<RouteStop>, mode: TravelMode, units: Units): List<Route> {
        val area = areas().firstOrNull { a -> stops.all { a.area.contains(it.point) } }
        if (area != null) {
            val local = runCatching { onDevice(area, stops, mode, units) }
            local.getOrNull()?.let { lastSource = Source.DEVICE; return it }
        }
        return online.route(stops, mode, units).also { lastSource = Source.ONLINE }
    }

    private suspend fun onDevice(area: InstalledArea, stops: List<RouteStop>, mode: TravelMode, units: Units): List<Route> =
        withContext(Dispatchers.Default) {
            lock.withLock {
                val engine = open?.takeIf { it.first == area.tilesPath + area.area.version }?.second ?: run {
                    open?.second?.close()
                    engineFor(area).also { open = area.tilesPath + area.area.version to it }
                }
                val body = engine.routeJson(request.requestJson(stops, mode, units))
                ValhallaClient.errorMessage(body)?.takeIf { !body.contains("\"trip\"") }?.let { throw RoutingException(it) }
                val routes = ValhallaClient.parse(body, mode).map { route ->
                    if (!RoadTimes.applies(route)) return@map route
                    // What roads it takes decides the time; the engine answers in milliseconds, but not over 200 km.
                    val roads = runCatching { ValhallaClient.parseTraceAttributes(engine.traceAttributesJson(ValhallaClient.traceAttributesRequestJson(route))) }.getOrDefault(RouteAttributes())
                    RoadTimes.onPhone(route.copy(attributes = roads))
                }
                if (routes.any(RoadTimes::applies)) routes.sortedBy { it.durationSeconds } else routes
            }
        }

    override suspend fun attributes(route: Route): RouteAttributes {
        val pts = route.points
        if (pts.size < 2) return RouteAttributes()
        val samples = listOf(pts.first(), pts[pts.size / 2], pts.last())
        val area = areas().firstOrNull { a -> samples.all { a.area.contains(it) } }
        if (area != null) {
            val local = runCatching {
                withContext(Dispatchers.Default) {
                    val body = lock.withLock {
                        val engine = open?.takeIf { it.first == area.tilesPath + area.area.version }?.second ?: run {
                            open?.second?.close()
                            engineFor(area).also { open = area.tilesPath + area.area.version to it }
                        }
                        engine.traceAttributesJson(ValhallaClient.traceAttributesRequestJson(route))
                    }
                    ValhallaClient.parseTraceAttributes(body)
                }
            }.getOrNull()
            if (local != null && !local.isEmpty) return local
        }
        return runCatching { onlineAttributes?.attributes(route) }.getOrNull() ?: RouteAttributes()
    }

    /** Close the phone's engine (region removed or replaced). */
    suspend fun reset() = lock.withLock {
        open?.second?.close()
        open = null
    }
}
