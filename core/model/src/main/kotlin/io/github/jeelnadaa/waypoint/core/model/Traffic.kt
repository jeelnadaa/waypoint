package io.github.jeelnadaa.waypoint.core.model

enum class JamLevel { SLOW, HEAVY, STOPPED }

/** A slow stretch of a route: shape points [begin]..[end] of [Route.points]. */
data class TrafficJam(val begin: Int, val end: Int, val level: JamLevel, val delaySeconds: Double)

/** Live traffic on one route. [seconds] is the travel time with traffic, of which [delaySeconds] is caused by it. */
data class RouteTraffic(val seconds: Double, val delaySeconds: Double, val jams: List<TrafficJam> = emptyList())

enum class IncidentKind { ACCIDENT, CLOSED, ROADWORKS, JAM, HAZARD }

/** An accident, closure or other event on the road right now. */
data class TrafficIncident(
    val id: String,
    val kind: IncidentKind,
    val point: GeoPoint,
    val description: String,
    val road: String = "",
    val delaySeconds: Int = 0,
)

/** What the driver wants to avoid. Applies to driving routes, on the phone and online. */
data class RouteOptions(val avoidTolls: Boolean = false, val avoidHighways: Boolean = false, val avoidFerries: Boolean = false)

/** The same route with its times replaced by the live ones, so every ETA and comparison includes traffic. */
fun Route.withTraffic(live: RouteTraffic): Route {
    if (durationSeconds <= 0 || live.seconds <= 0) return this
    val base = freeFlowSeconds
    val factor = live.seconds / durationSeconds
    return copy(
        durationSeconds = live.seconds,
        legs = legs.map { it.copy(durationSeconds = it.durationSeconds * factor) },
        traffic = live,
        freeFlowSeconds = base,
    )
}

/**
 * Seconds from the start to every point of [Route.points]: slow streets take longer per metre than highways, and a
 * jam's delay sits where the jam is, so the remaining time drops when the jam is behind you, not before.
 */
fun Route.timeline(): DoubleArray {
    val pts = points
    val out = DoubleArray(pts.size)
    if (pts.size < 2) return out
    val weight = DoubleArray(pts.size) // seconds of the segment ending at this point, before scaling
    var offset = 0
    for (leg in legs) {
        val last = offset + leg.points.size - 1
        val starts = leg.maneuvers.map { offset + it.beginShapeIndex.coerceIn(0, leg.points.size - 1) }
        var covered = offset
        leg.maneuvers.forEachIndexed { i, m ->
            val from = starts[i]
            val to = starts.getOrElse(i + 1) { last }
            if (to > from) {
                val meters = (from + 1..to).sumOf { Geo.distance(pts[it - 1], pts[it]) }
                for (k in from + 1..to) if (meters > 0) weight[k] = m.timeSeconds * Geo.distance(pts[k - 1], pts[k]) / meters
                covered = to
            }
        }
        // No usable step times: spread the leg's time evenly over its length.
        if (covered == offset || (offset + 1..last).sumOf { weight[it] } <= 0) {
            val meters = (offset + 1..last).sumOf { Geo.distance(pts[it - 1], pts[it]) }
            for (k in offset + 1..last) weight[k] = if (meters > 0) leg.durationSeconds * Geo.distance(pts[k - 1], pts[k]) / meters else 0.0
        }
        offset = last
    }
    val jams = traffic?.jams.orEmpty().filter { it.delaySeconds > 0 && it.end > it.begin && it.end < pts.size }
    val delays = jams.sumOf { it.delaySeconds }.coerceAtMost(durationSeconds * 0.9)
    val sum = weight.sum()
    val scale = if (sum > 0) (durationSeconds - delays) / sum else 0.0
    for (i in weight.indices) weight[i] *= scale
    val share = if (jams.isEmpty()) 0.0 else delays / jams.sumOf { it.delaySeconds }
    for (j in jams) {
        val meters = (j.begin + 1..j.end).sumOf { Geo.distance(pts[it - 1], pts[it]) }
        for (k in j.begin + 1..j.end) if (meters > 0) weight[k] += j.delaySeconds * share * Geo.distance(pts[k - 1], pts[k]) / meters
    }
    for (i in 1 until pts.size) out[i] = out[i - 1] + weight[i]
    return out
}

/** Seconds still to be lost in jams ahead of shape point [segment]. */
fun Route.delayAhead(segment: Int): Double = traffic?.jams.orEmpty().sumOf { j ->
    when {
        segment >= j.end -> 0.0
        segment <= j.begin -> j.delaySeconds
        else -> j.delaySeconds * (j.end - segment) / (j.end - j.begin)
    }
}
