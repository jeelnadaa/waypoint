package io.github.jeelnadaa.waypoint.core.nav

import io.github.jeelnadaa.waypoint.core.model.Format
import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteProgress
import io.github.jeelnadaa.waypoint.core.model.Units
import kotlin.math.abs
import kotlin.math.roundToInt

/** Helpers for live route comparison and tap-to-switch hit testing. */
object RouteAlternatives {

    /** Short ETA comparison badge relative to [reference] (e.g. "2 min faster", "+4 min", "Similar ETA"). */
    fun deltaLabel(candidate: Route, reference: Route): String = deltaLabel(candidate.durationSeconds - reference.durationSeconds)

    /** [seconds] more (or, negative, less) than the reference. */
    fun deltaLabel(seconds: Double): String {
        val diffMin = (seconds / 60.0).roundToInt()
        return when {
            diffMin <= -1 -> "${-diffMin} min faster"
            diffMin >= 1 -> "+$diffMin min"
            else -> "Similar ETA"
        }
    }

    /** Time, and below it the length; for another way also what it costs or saves: "22 min", "+4 min · 18 km". */
    fun calloutLabel(seconds: Double, meters: Double, units: Units, delta: Double? = null): String =
        Format.duration(seconds) + "\n" + listOfNotNull(delta?.let(::deltaLabel), Format.distance(meters, units)).joinToString(" · ")

    /** True when [candidate] is meaningfully faster than [current] (at least 60 s shorter). */
    fun isFaster(candidate: Route, current: Route, thresholdSeconds: Double = 60.0): Boolean =
        candidate.durationSeconds <= current.durationSeconds - thresholdSeconds

    /** Returns true when [candidate] diverges from [current] enough to show as a separate live alternative. */
    fun isDistinct(
        candidate: Route,
        current: Route,
        minDivergenceMeters: Double = 80.0,
        minRatio: Double = 0.15,
    ): Boolean {
        val candPts = sample(candidate.points, maxSamples = 32)
        val curPts = sample(current.points, maxSamples = 64)
        if (candPts.size < 2 || curPts.size < 2) return false
        val far = candPts.count { c -> curPts.minOf { Geo.distance(c, it) } > minDivergenceMeters }
        return far.toDouble() / candPts.size >= minRatio
    }

    /**
     * Filters [candidates] to routes distinct from [current] and from each other (up to [limit]).
     * Useful after a live periodic refresh while navigating.
     */
    fun distinctAlternatives(current: Route, candidates: List<Route>, limit: Int = 2): List<Route> {
        val kept = ArrayList<Route>(limit)
        for (c in candidates) {
            if (kept.size >= limit) break
            if (isDistinct(c, current) && kept.none { !isDistinct(c, it) }) {
                kept += c
            }
        }
        return kept
    }

    /**
     * Returns the index of the closest route in [routes] within [maxDistanceMeters] of [tap], or null if none.
     * Preferring non-primary routes when within tolerance feels natural when tapping an alternate line to switch.
     */
    fun nearestAlternativeIndex(
        tap: GeoPoint,
        routes: List<Route>,
        primaryIndex: Int,
        maxDistanceMeters: Double,
    ): Int? {
        var bestIdx: Int? = null
        var bestDist = maxDistanceMeters
        routes.forEachIndexed { i, r ->
            if (i == primaryIndex || r.points.size < 2) return@forEachIndexed
            val d = RouteProgress.compute(r.points, tap).offRouteDistance
            if (d <= bestDist) {
                bestDist = d
                bestIdx = i
            }
        }
        return bestIdx
    }

    /** Evenly subsamples [points] down to at most [maxSamples] items, preserving endpoints. */
    internal fun sample(points: List<GeoPoint>, maxSamples: Int): List<GeoPoint> {
        if (points.size <= maxSamples || maxSamples < 2) return points
        val out = ArrayList<GeoPoint>(maxSamples)
        val step = (points.lastIndex).toDouble() / (maxSamples - 1)
        for (i in 0 until maxSamples) {
            out += points[(i * step).roundToInt().coerceIn(0, points.lastIndex)]
        }
        return out
    }
}
