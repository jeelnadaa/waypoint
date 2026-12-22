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
    /** Map badge name (tools/themegen/categories.py), e.g. "cafe"; empty = unknown. */
    val icon: String = "",
    val phone: String = "",
    val website: String = "",
    /** OpenStreetMap object: id * 10 + type (1 node, 2 way, 3 relation), as in the map tiles; 0 = none. */
    val osm: Long = 0,
)

@Serializable
enum class SavedPlaceKind {
    /** Where the car was left. One at a time, set by itself after a drive. Stored by name, so the order only sorts lists. */
    PARKED,
    HOME, WORK, CUSTOM,
}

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
    MOTORBIKE("motorcycle"),
    WALK("pedestrian"),
    BIKE("bicycle");

    /** Uses the roads for cars: road times, live traffic and "avoid tolls" apply. */
    val motor: Boolean get() = this == DRIVE || this == MOTORBIKE
}

enum class Units { METRIC, IMPERIAL }
