package io.github.jeelnadaa.waypoint.navigation

import android.os.SystemClock
import io.github.jeelnadaa.waypoint.core.map.VisibleArea
import io.github.jeelnadaa.waypoint.core.model.TrafficIncident
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Accidents, closures and road works around the map. Phone and car share one list, so nothing is asked for twice. */
class TrafficSigns(
    private val scope: CoroutineScope,
    private val ask: suspend (south: Double, west: Double, north: Double, east: Double) -> List<TrafficIncident>,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) {
    private val _incidents = MutableStateFlow<List<TrafficIncident>>(emptyList())
    val incidents: StateFlow<List<TrafficIncident>> = _incidents.asStateFlow()
    private var job: Job? = null
    private var asked: VisibleArea? = null
    private var askedAt = 0L

    fun lookAt(area: VisibleArea) {
        if (area.zoom < MIN_ZOOM) return
        val now = clock()
        if (asked?.covers(area) == true && now - askedAt < EVERY_MS) return
        job?.cancel()
        job = scope.launch {
            delay(700)
            // The free key allows 2,500 of these a month: one big box, so a drive stays inside it for a while.
            val box = widened(area)
            asked = box
            askedAt = now
            try {
                _incidents.value = ask(box.south, box.west, box.north, box.east)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Used up for this month, or no internet: what is known stays, and it is asked again later.
            }
        }
    }

    fun clear() {
        job?.cancel()
        asked = null
        _incidents.value = emptyList()
    }

    private fun VisibleArea.covers(a: VisibleArea) = a.south >= south && a.north <= north && a.west >= west && a.east <= east

    /** At least [HALF_DEG] degrees to every side of the middle. */
    private fun widened(a: VisibleArea): VisibleArea {
        val c = a.center
        return a.copy(south = minOf(a.south, c.lat - HALF_DEG), north = maxOf(a.north, c.lat + HALF_DEG), west = minOf(a.west, c.lon - HALF_DEG), east = maxOf(a.east, c.lon + HALF_DEG))
    }

    private companion object {
        const val EVERY_MS = 300_000L
        const val HALF_DEG = 0.15
        const val MIN_ZOOM = 10.0
    }
}
