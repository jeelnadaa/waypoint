package io.github.jeelnadaa.waypoint.core.model

import kotlinx.serialization.Serializable

/** A place found by search or by tapping the map. */
@Serializable
data class Place(
    val id: String,
    val name: String,
    val point: GeoPoint,
    val subtitle: String = "",
    val category: String = "",
)

@Serializable
enum class SavedPlaceKind { HOME, WORK, CUSTOM }

/** A place the owner saved. [name] is the owner's own words and is never renamed by themes. */
@Serializable
data class SavedPlace(
    val id: String,
    val name: String,
    val point: GeoPoint,
    val kind: SavedPlaceKind = SavedPlaceKind.CUSTOM,
    val address: String = "",
    val createdAt: Long = 0L,
)

enum class TravelMode(val valhallaCosting: String) {
    DRIVE("auto"),
    WALK("pedestrian"),
    BIKE("bicycle"),
}

enum class Units { METRIC, IMPERIAL }
