package io.github.jeelnadaa.waypoint.core.model

/** One location of a route request: start, a stop, or the destination. */
data class RouteStop(
    val point: GeoPoint,
    val name: String = "",
    /** true: the route passes via this point without ending a leg ("through"). */
    val passThrough: Boolean = false,
    /** Direction of travel at this point (degrees), used when rerouting so the route does not start backwards. */
    val headingDeg: Double? = null,
)

data class Maneuver(
    val type: Int,
    val instruction: String,
    val streetNames: List<String>,
    val lengthMeters: Double,
    val timeSeconds: Double,
    val beginShapeIndex: Int,
    /** Which exit to take, for roundabouts (1 = first). */
    val roundaboutExit: Int? = null,
)

data class RouteLeg(
    val points: List<GeoPoint>,
    val distanceMeters: Double,
    val durationSeconds: Double,
    val maneuvers: List<Maneuver>,
)

data class Route(
    val legs: List<RouteLeg>,
    val distanceMeters: Double,
    val durationSeconds: Double,
    val mode: TravelMode,
    /** Speed limits and turn lanes from Valhalla trace_attributes (empty until loaded or unavailable). */
    val attributes: RouteAttributes = RouteAttributes(),
    /** Live traffic, when known; the durations above then already include it (see [withTraffic]). */
    val traffic: RouteTraffic? = null,
    /** Travel time without traffic. */
    val freeFlowSeconds: Double = durationSeconds,
) {
    /** Whole route geometry, legs joined (shared endpoints not repeated). */
    val points: List<GeoPoint> by lazy {
        buildList {
            legs.forEachIndexed { i, leg -> addAll(if (i == 0) leg.points else leg.points.drop(1)) }
        }
    }

    /** Where in [points] each leg ends: the stops, and last the destination. */
    val stopIndices: List<Int> by lazy { legs.runningFold(0) { at, leg -> at + (leg.points.size - 1).coerceAtLeast(0) }.drop(1) }

    /** Main streets used, for labels such as "via Grand Blvd". */
    val viaStreets: List<String> by lazy {
        legs.flatMap { it.maneuvers }
            .sortedByDescending { it.lengthMeters }
            .flatMap { it.streetNames }
            .distinct()
            .take(2)
    }
}
