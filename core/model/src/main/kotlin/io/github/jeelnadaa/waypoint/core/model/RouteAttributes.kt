package io.github.jeelnadaa.waypoint.core.model

/** Individual arrow movement inside a driving lane (from Valhalla trace_attributes). */
enum class LaneDirection {
    THROUGH,
    SLIGHT_LEFT,
    LEFT,
    SHARP_LEFT,
    SLIGHT_RIGHT,
    RIGHT,
    SHARP_RIGHT,
    UTURN,
    MERGE_LEFT,
    MERGE_RIGHT,
}

/** One lane ordered left-to-right; [active] marks lanes valid for the upcoming maneuver. */
data class LaneInfo(
    val directions: List<LaneDirection>,
    val active: Boolean = false,
)

/** Road attributes covering [beginShapeIndex]..[endShapeIndex] along [Route.points]. */
data class EdgeAttribute(
    val beginShapeIndex: Int,
    val endShapeIndex: Int,
    val speedLimitKmh: Double? = null,
    val advisorySpeedKmh: Double? = null,
    val laneCount: Int? = null,
    val lanes: List<LaneInfo> = emptyList(),
    val wayId: Long? = null,
    val lengthMeters: Double? = null,
    /** Valhalla's class: motorway, trunk, primary … service_other. */
    val roadClass: String? = null,
    /** Many roads around: a town or city. */
    val urban: Boolean = false,
    val tunnel: Boolean = false,
    /** Dirt, gravel or worse. */
    val unpaved: Boolean = false,
)

/** Optional edge-level speed limit and turn-lane data fetched via Valhalla trace_attributes. */
data class RouteAttributes(
    val edges: List<EdgeAttribute> = emptyList(),
) {
    val isEmpty: Boolean get() = edges.isEmpty()

    /** First and last point of each tunnel on the way. */
    val tunnels: List<IntRange> by lazy {
        buildList {
            edges.filter { it.tunnel }.forEach { e ->
                val before = lastOrNull()
                if (before != null && e.beginShapeIndex <= before.last) set(lastIndex, before.first..maxOf(before.last, e.endShapeIndex))
                else add(e.beginShapeIndex..e.endShapeIndex)
            }
        }
    }

    fun edgeAt(shapeIndex: Int): EdgeAttribute? =
        edges.firstOrNull { shapeIndex in it.beginShapeIndex..it.endShapeIndex }
}
