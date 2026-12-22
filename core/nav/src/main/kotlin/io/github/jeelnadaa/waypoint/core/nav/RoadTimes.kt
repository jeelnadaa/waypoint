package io.github.jeelnadaa.waypoint.core.nav

import io.github.jeelnadaa.waypoint.core.model.EdgeAttribute
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.TravelMode

/**
 * Realistic driving times for India (SPEC.md §7.2). Neither source is usable as it is: the phone's data drives through
 * a city at the empty-road speed (43-57 km/h), the online server at 8 km/h in side streets and 19 km/h on main roads.
 * Measured city averages are 20-25 km/h (TomTom Traffic Index 2025: 10 km take 29 min in Ahmedabad, Mumbai and Jaipur,
 * 24 min in Delhi). Live traffic, when there is a key for it, replaces these times afterwards.
 */
object RoadTimes {
    /** km/h in a city and outside, door to door: signals, cows and queues included. */
    private val SPEEDS = mapOf(
        "motorway" to (60.0 to 85.0),
        "trunk" to (36.0 to 62.0),
        "primary" to (26.0 to 48.0),
        "secondary" to (23.0 to 42.0),
        "tertiary" to (21.0 to 35.0),
        "unclassified" to (18.0 to 30.0),
        "residential" to (16.0 to 22.0),
        "service_other" to (12.0 to 15.0),
    )

    /** The online server's speed over a stretch, and the real one. */
    private val ONLINE = listOf(5.0 to 11.0, 8.0 to 16.0, 14.0 to 21.0, 17.0 to 22.5, 19.0 to 23.5, 20.0 to 26.0, 23.0 to 30.0, 26.0 to 40.0, 45.0 to 62.0, 62.0 to 75.0, 90.0 to 90.0)
    /** The phone's speed over a stretch when its roads are not known (trips over 200 km), in a city and on long stretches outside. */
    private val PHONE_CITY = listOf(5.0 to 5.0, 20.0 to 12.0, 30.0 to 16.0, 40.0 to 21.0, 49.0 to 23.0, 57.0 to 26.0, 73.0 to 36.0, 90.0 to 60.0)
    private val PHONE_COUNTRY = listOf(5.0 to 5.0, 25.0 to 15.0, 35.0 to 22.0, 50.0 to 35.0, 75.0 to 48.0, 90.0 to 62.0, 110.0 to 85.0)
    private const val COUNTRY_STRETCH_M = 5_000.0

    fun applies(route: Route): Boolean = route.mode.motor && route.points.firstOrNull()?.let(::inIndia) == true

    /** The subcontinent; its neighbours drive alike. */
    fun inIndia(p: GeoPoint) = p.lat in 6.0..37.0 && p.lon in 68.0..97.5

    /** Times of a route from the online server. */
    fun online(route: Route): Route = if (!applies(route)) route else retime(route) { m, _ -> stretch(m.lengthMeters, m.timeSeconds, ONLINE, route.mode) }

    /** Times of a route worked out on the phone; its [Route.attributes] say what roads it takes. */
    fun onPhone(route: Route): Route {
        if (!applies(route)) return route
        val roads = route.attributes.edges.filter { it.roadClass != null && it.lengthMeters != null && (it.advisorySpeedKmh ?: 0.0) > 0 }
        if (roads.sumOf { it.lengthMeters!! } < route.distanceMeters * 0.9) {
            return retime(route) { m, _ -> stretch(m.lengthMeters, m.timeSeconds, if (m.lengthMeters >= COUNTRY_STRETCH_M) PHONE_COUNTRY else PHONE_CITY, route.mode) }
        }
        return retime(route) { m, range ->
            val mine = roads.filter { it.beginShapeIndex in range }
            // What the engine adds for turning and waiting at crossings stays.
            val turning = (m.timeSeconds - mine.sumOf { it.lengthMeters!! / it.advisorySpeedKmh!! * 3.6 }).coerceAtLeast(0.0)
            if (mine.isEmpty()) m.timeSeconds else turning + mine.sumOf { it.lengthMeters!! / speed(it, route.mode) * 3.6 }
        }
    }

    private fun speed(e: EdgeAttribute, mode: TravelMode): Double {
        val (city, country) = SPEEDS[e.roadClass] ?: SPEEDS.getValue("unclassified")
        return minOf(e.advisorySpeedKmh!!, if (e.urban) onTwoWheels(city, mode) else onTwoWheels(country, mode))
    }

    /** A motorbike slips through where cars queue, and is ridden slower than a car on the highway. */
    private fun onTwoWheels(kmh: Double, mode: TravelMode) = if (mode == TravelMode.MOTORBIKE) (if (kmh < 45) kmh * 1.1 else minOf(kmh, 55.0)) else kmh

    private fun stretch(meters: Double, seconds: Double, table: List<Pair<Double, Double>>, mode: TravelMode): Double {
        if (seconds <= 0 || meters < 1) return seconds
        val real = onTwoWheels(between(table, meters / seconds * 3.6), mode)
        return meters / real * 3.6
    }

    private fun between(table: List<Pair<Double, Double>>, x: Double): Double {
        if (x <= table.first().first) return table.first().second
        val i = table.indexOfFirst { it.first >= x }
        if (i < 0) return x.coerceAtLeast(table.last().second)
        val (x0, y0) = table[i - 1]
        val (x1, y1) = table[i]
        return y0 + (y1 - y0) * (x - x0) / (x1 - x0)
    }

    /** [time] gets each step and the points of the whole route it covers. */
    private fun retime(route: Route, time: (io.github.jeelnadaa.waypoint.core.model.Maneuver, IntRange) -> Double): Route {
        var offset = 0
        val legs = route.legs.map { leg ->
            val steps = leg.maneuvers.mapIndexed { i, m ->
                val end = leg.maneuvers.getOrNull(i + 1)?.beginShapeIndex ?: leg.points.lastIndex
                m.copy(timeSeconds = time(m, offset + m.beginShapeIndex until offset + end))
            }
            offset += (leg.points.size - 1).coerceAtLeast(0)
            leg.copy(maneuvers = steps, durationSeconds = steps.sumOf { it.timeSeconds }.takeIf { it > 0 } ?: leg.durationSeconds)
        }
        val total = legs.sumOf { it.durationSeconds }
        return route.copy(legs = legs, durationSeconds = total, freeFlowSeconds = total)
    }
}
