package io.github.jeelnadaa.waypoint.core.map

import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.JamLevel

/** What the player arrow should show. */
data class PlayerMarker(
    val point: GeoPoint,
    val accuracyMeters: Float,
    val headingDeg: Double,
    val coneWidthDeg: Double,
    /** Speed and driving direction carry the arrow on between two fixes; null while unknown or standing. */
    val speedMps: Double? = null,
    val courseDeg: Double? = null,
    val timeMs: Long = 0,
    /** In a vehicle: on a road the arrow points along it, never where the phone points. */
    val locked: Boolean = false,
    /** The road the vehicle is really on, where that is not the trip's route. */
    val road: List<GeoPoint>? = null,
    /** When the position was true, on the clock that runs since the phone was started; 0 = just now. */
    val atMs: Long = 0,
)

data class MapRoute(
    val points: List<GeoPoint>,
    val primary: Boolean,
    /** Route index reported by [WaypointMap]'s `onRouteClick`. */
    val index: Int = 0,
    /** Optional label: a large first line and small ones below ("24 min", "18 km"). */
    val callout: String? = null,
    /** Where to place [callout] along the route. */
    val calloutPoint: GeoPoint? = null,
    /** True when an alternative is meaningfully faster than the active route. */
    val faster: Boolean = false,
    /** True for legs after the next stop on a multi-stop active trip (drawn softer/dashed). */
    val futureLeg: Boolean = false,
    /** Slow stretches, drawn over the line in the traffic colours. */
    val jams: List<JamLine> = emptyList(),
    /** The stretch between the player and the start of [points], redrawn every frame as the arrow moves. */
    val head: RouteHead? = null,
)

/** Metres along the trip's road, and the colour of a jam there. */
data class RouteHead(val from: Double, val to: Double, val jam: JamLevel? = null)

/** A place the app adds to the map: from the downloaded database, or a search result. [icon] is a sprite name. */
data class MapPlace(val id: String, val name: String, val icon: String, val point: GeoPoint, val rank: Int = 0)

/** A rendered shop, POI, landmark, park, peak, or building housenumber tapped directly on the map. */
data class TappedFeature(
    val name: String,
    val category: String,
    val point: GeoPoint,
    /** OpenStreetMap object (id * 10 + type) for the base map's own places, else 0. */
    val osm: Long = 0,
    val icon: String = "",
    /** [MapPlace.id] when it is one of the app's own places. */
    val placeId: String? = null,
    /** An accident, closure or roadworks sign; [name] says what happened. */
    val incident: Boolean = false,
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
    /** Text on the route's own colour, and the route's colour as text on a panel: always readable. */
    val onRoute: Int = onAccent,
    val routeText: Int = route,
    val traffic: TrafficOverlayColors = TrafficOverlayColors(
        free = 0xFF38E07A.toInt(),
        moderate = 0xFFFFB020.toInt(),
        heavy = 0xFFFF6B2B.toInt(),
        severe = 0xFFFF3B4E.toInt(),
    ),
    /** Shape of the player arrow and of pins, and whether the route glows (theme.json map.arrow, poiShape, routeGlow). */
    val arrow: String = "dart",
    val poiShape: String = "circle",
    val routeGlow: Boolean = false,
    /** The world's buttons and panels (theme.json ui), for labels on the map and for the car. */
    val accent: Int = route,
    val corners: String = "round",
    val radius: Float = 8f,
    /** The display font, a key for [WorldFonts]; null = the phone's own. */
    val font: String? = null,
    val fontScale: Float = 1f,
)
