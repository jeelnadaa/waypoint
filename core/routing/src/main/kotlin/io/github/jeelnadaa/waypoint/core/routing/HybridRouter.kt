package io.github.jeelnadaa.waypoint.core.routing

import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteStop
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.core.nav.Router
import io.github.jeelnadaa.waypoint.core.nav.RoutingException
import io.github.jeelnadaa.waypoint.core.nav.ValhallaClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Valhalla's /route on some tiles: the phone's engine in the app, a fake in tests. */
fun interface RouteEngine : AutoCloseable {
    fun routeJson(request: String): String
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
    private val engineFor: (InstalledArea) -> RouteEngine,
) : Router {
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
            val body = lock.withLock {
                val engine = open?.takeIf { it.first == area.tilesPath + area.area.version }?.second ?: run {
                    open?.second?.close()
                    engineFor(area).also { open = area.tilesPath + area.area.version to it }
                }
                engine.routeJson(request.requestJson(stops, mode, units))
            }
            ValhallaClient.errorMessage(body)?.takeIf { !body.contains("\"trip\"") }?.let { throw RoutingException(it) }
            ValhallaClient.parse(body, mode)
        }

    /** Close the phone's engine (region removed or replaced). */
    suspend fun reset() = lock.withLock {
        open?.second?.close()
        open = null
    }
}
