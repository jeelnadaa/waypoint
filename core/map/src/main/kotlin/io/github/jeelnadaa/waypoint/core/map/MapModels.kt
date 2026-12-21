package io.github.jeelnadaa.waypoint.core.map

import io.github.jeelnadaa.waypoint.core.model.GeoPoint

/** What the player arrow should show. */
data class PlayerMarker(
    val point: GeoPoint,
    val accuracyMeters: Float,
    val headingDeg: Double,
    val coneWidthDeg: Double,
)

data class MapRoute(
    val points: List<GeoPoint>,
    val primary: Boolean,
    /** Route index reported by [WaypointMap]'s `onRouteClick`. */
    val index: Int = 0,
    /** Optional pill label (e.g. "24 min", "22 min · 2 min faster"). */
    val callout: String? = null,
    /** Where to place [callout] along the route. */
    val calloutPoint: GeoPoint? = null,
    /** True when an alternative is meaningfully faster than the active route. */
    val faster: Boolean = false,
    /** True for legs after the next stop on a multi-stop active trip (drawn softer/dashed). */
    val futureLeg: Boolean = false,
)

/** A rendered shop, POI, landmark, park, peak, or building housenumber tapped directly on the map. */
data class TappedFeature(
    val name: String,
    val category: String,
    val point: GeoPoint,
)

/** Theme-matched traffic flow colors drawn over the road network. */
data class TrafficOverlayColors(
    val free: Int,
    val moderate: Int,
    val heavy: Int,
    val severe: Int,
)

enum class MarkerKind { DESTINATION, STOP, SAVED, SELECTED }

data class MapMarker(val id: String, val point: GeoPoint, val kind: MarkerKind, val label: String = "")

enum class FollowMode { NONE, FOLLOW, HEADING_UP }

/** A one-off camera move. A new [token] triggers it again even with the same target. */
sealed class CameraRequest(val token: Long) {
    class Center(val point: GeoPoint, val zoom: Double?, token: Long) : CameraRequest(token)
    class Fit(val points: List<GeoPoint>, token: Long) : CameraRequest(token)
    /** Moves the map by screen pixels (car touchpad and drag gestures). */
    class PanBy(val dxPx: Float, val dyPx: Float, token: Long) : CameraRequest(token)
    /** Zooms by [delta] levels, around the centre (car zoom buttons and pinch). */
    class ZoomBy(val delta: Double, token: Long) : CameraRequest(token)
}

data class VisibleArea(val center: GeoPoint, val zoom: Double, val south: Double, val west: Double, val north: Double, val east: Double)

/** Runtime colours for things the app draws on top of the style. */
data class MapOverlayColors(
    val route: Int,
    val routeCasing: Int,
    val routeAlt: Int,
    val player: Int,
    val playerStroke: Int,
    val routeDash: List<Float>?,
    /** Fog of war colour (usually the theme surface); drawn semi-transparent. */
    val fog: Int = 0xFF000000.toInt(),
    val surface: Int = fog,
    val onSurface: Int = 0xFFFFFFFF.toInt(),
    val onAccent: Int = 0xFF000000.toInt(),
    val border: Int = routeAlt,
    val traffic: TrafficOverlayColors = TrafficOverlayColors(
        free = 0xFF38E07A.toInt(),
        moderate = 0xFFFFB020.toInt(),
        heavy = 0xFFFF6B2B.toInt(),
        severe = 0xFFFF3B4E.toInt(),
    ),
)
