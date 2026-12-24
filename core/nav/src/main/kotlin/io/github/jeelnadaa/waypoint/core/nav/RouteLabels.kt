package io.github.jeelnadaa.waypoint.core.nav

import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.RoadLine
import kotlin.math.min

/** Where the time and the length of each route stand on the map, so that no label covers another. */
object RouteLabels {
    /**
     * For looking at all [lines] at once: each label on a stretch only its own route takes, and all of them apart from
     * each other and from both ends, where the pin and the arrow are.
     */
    fun spread(lines: List<List<GeoPoint>>): List<GeoPoint?> {
        val roads = lines.map { l -> l.takeIf { it.size >= 2 }?.let(::RoadLine) }
        val all = lines.flatten()
        if (all.isEmpty()) return lines.map { null }
        val span = Geo.distance(GeoPoint(all.minOf { it.lat }, all.minOf { it.lon }), GeoPoint(all.maxOf { it.lat }, all.maxOf { it.lon })).coerceAtLeast(1.0)
        val sampled = roads.map { r -> r?.let { evenly(it, OTHERS) }.orEmpty() }
        val taken = ArrayList<GeoPoint>()
        val ends = roads.filterNotNull().flatMap { listOf(it.points.first(), it.points.last()) }
        return roads.mapIndexed { i, road ->
            if (road == null) return@mapIndexed null
            val others = sampled.filterIndexed { j, _ -> j != i }.flatten()
            evenly(road, CANDIDATES).drop(1).dropLast(1).maxByOrNull { p ->
                val own = min(1.0, (others.minOfOrNull { Geo.distance(p, it) } ?: span) / (span * OWN))
                val apart = min(1.0, (taken.minOfOrNull { Geo.distance(p, it) } ?: span) / (span * APART))
                val inside = min(1.0, (ends.minOfOrNull { Geo.distance(p, it) } ?: span) / (span * INSIDE))
                2 * own + 2 * apart + inside
            }?.also { taken += it }
        }
    }

    /** For driving: each label just after its way leaves [route], where the driver has to decide. */
    fun atForks(route: List<GeoPoint>, others: List<List<GeoPoint>>): List<GeoPoint?> {
        if (route.size < 2) return others.map { null }
        val main = RoadLine(route)
        val taken = ArrayList<GeoPoint>()
        return others.map { line ->
            if (line.size < 2) return@map null
            val road = RoadLine(line)
            var at = 0.0
            while (at < road.length) {
                val p = road.pointAt(at)
                val away = main.match(p).nearestDistance
                if (away >= FORKED_M && taken.all { Geo.distance(it, p) >= NEIGHBOUR_M }) return@map p.also { taken += it }
                // No place nearer than this can be far enough away.
                at += (FORKED_M - away).coerceAtLeast(STEP_M)
            }
            null
        }
    }

    private fun evenly(road: RoadLine, n: Int): List<GeoPoint> = (0..n).map { road.pointAt(road.length * it / n) }

    private const val CANDIDATES = 40
    private const val OTHERS = 160
    /** Parts of the picture's diagonal: a label is about a fifth of it wide. */
    private const val OWN = 0.05
    private const val APART = 0.3
    private const val INSIDE = 0.12
    private const val FORKED_M = 45.0
    private const val NEIGHBOUR_M = 140.0
    private const val STEP_M = 12.0
}
