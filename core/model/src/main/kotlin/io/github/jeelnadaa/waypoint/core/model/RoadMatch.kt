package io.github.jeelnadaa.waypoint.core.model

/** The last few positions laid onto the road network. */
data class RoadMatch(
    /** The road driven, in the direction of travel, up to the last position. */
    val line: List<GeoPoint>,
    /** Where each position lies on its road, oldest first; null where no road was near. */
    val spots: List<Spot?>,
) {
    data class Spot(
        val point: GeoPoint,
        /** From the position to the road. */
        val distance: Double,
        /** Direction of travel along the road there. */
        val headingDeg: Double,
        /** Driven against a one-way road. */
        val against: Boolean,
    )
}

/** Which road the vehicle is on, as far as it is known. */
data class RoadSpot(
    val kind: Kind,
    /** The point on that road; null on the trip's route, which is known anyway. */
    val point: GeoPoint? = null,
    /** The road itself, in the direction of travel and a little further than it has been driven. */
    val line: List<GeoPoint>? = null,
    /** On the wrong side: against the direction of a one-way road. */
    val against: Boolean = false,
) {
    enum class Kind {
        /** On the trip's route. */
        ROUTE,
        /** On another road than the trip's route: beside it, or away from it. */
        OTHER,
        /** On a road, without a trip. */
        ROAD,
    }
}
