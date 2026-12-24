package io.github.jeelnadaa.waypoint.core.nav

import io.github.jeelnadaa.waypoint.core.model.EdgeAttribute
import io.github.jeelnadaa.waypoint.core.model.LaneDirection
import io.github.jeelnadaa.waypoint.core.model.LaneInfo
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Maneuver
import io.github.jeelnadaa.waypoint.core.model.RoadLine
import io.github.jeelnadaa.waypoint.core.model.RoadMatch
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteAttributes
import io.github.jeelnadaa.waypoint.core.model.RouteLeg
import io.github.jeelnadaa.waypoint.core.model.RouteOptions
import io.github.jeelnadaa.waypoint.core.model.RouteStop
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.core.model.Units
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class RoutingException(message: String) : Exception(message)

/** Anything that turns stops into routes: the Valhalla server, Valhalla on the phone, or both. */
interface Router {
    /** Returns the main route first, then alternatives, when [others] are wanted. */
    suspend fun route(stops: List<RouteStop>, mode: TravelMode, units: Units = Units.METRIC, others: Boolean = true): List<Route>
}

/** Optional lookup of road speed limits and turn-lane guidance via Valhalla /trace_attributes. */
interface RouteAttributeLookup {
    suspend fun attributes(route: Route): RouteAttributes
}

/**
 * Routes from a Valhalla server. Route geometry, distances, times and turn instructions come from
 * Valhalla; everything else (progress, heading, announcements) is computed on the phone.
 */
class ValhallaClient(
    private val baseUrl: String,
    private val http: OkHttpClient,
    private val language: String = "en-US",
    /** Read for every request, so a changed setting applies to the next route (also on the phone's own engine). */
    private val options: () -> RouteOptions = { RouteOptions() },
    /** The traffic to expect; without it all times are averages. */
    private val traffic: Traffic = Traffic.AVERAGE,
) : Router, RouteAttributeLookup {
    /** Returns the main route first, then alternatives (only requested when there are no stops). */
    override suspend fun route(stops: List<RouteStop>, mode: TravelMode, units: Units, others: Boolean): List<Route> {
        require(stops.size >= 2) { "need a start and a destination" }
        require(stops.size <= MAX_LOCATIONS) { "at most ${MAX_STOPS} stops between start and destination" }
        val body = requestJson(stops, mode, units, others)
        val request = Request.Builder()
            .url("$baseUrl/route")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        val response = http.newCall(request).await()
        response.use {
            val text = it.body.string()
            if (!it.isSuccessful) throw RoutingException(errorMessage(text) ?: "Routing failed (${it.code})")
            val routes = parse(text, mode).map { r -> RoadTimes.online(r, traffic) }
            return if (routes.any(RoadTimes::applies)) routes.sortedBy { r -> r.durationSeconds } else routes
        }
    }

    override suspend fun attributes(route: Route): RouteAttributes {
        if (route.points.size < 2) return RouteAttributes()
        val body = traceAttributesRequestJson(route)
        val request = Request.Builder()
            .url("$baseUrl/trace_attributes")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        val response = http.newCall(request).await()
        response.use {
            if (!it.isSuccessful) return RouteAttributes()
            return parseTraceAttributes(it.body.string())
        }
    }

    /** The /route request body; the on-device engine takes the same JSON. */
    fun requestJson(stops: List<RouteStop>, mode: TravelMode, units: Units, others: Boolean = true): String = buildJsonObject {
        putJsonArray("locations") {
            stops.forEachIndexed { i, s ->
                addJsonObject {
                    put("lat", s.point.lat)
                    put("lon", s.point.lon)
                    // First and last are always breaks; middle stops can be pass-through.
                    put("type", if (i != 0 && i != stops.lastIndex && s.passThrough) "through" else "break")
                    if (s.name.isNotBlank()) put("name", s.name)
                    s.headingDeg?.let {
                        put("heading", Math.round(it).toInt() % 360)
                        put("heading_tolerance", 45)
                    }
                }
            }
        }
        put("costing", mode.valhallaCosting)
        val avoid = options()
        if (mode.motor && avoid != RouteOptions()) putJsonObject("costing_options") {
            putJsonObject(mode.valhallaCosting) {
                // 0 = only when there is no other way.
                if (avoid.avoidTolls) put("use_tolls", 0)
                if (avoid.avoidHighways) put("use_highways", 0)
                if (avoid.avoidFerries) put("use_ferry", 0)
            }
        }
        if (stops.size == 2 && others) put("alternates", 2)
        putJsonObject("directions_options") {
            put("units", if (units == Units.METRIC) "kilometers" else "miles")
            put("language", language)
        }
    }.toString()

    companion object {
        const val MAX_STOPS = 8
        const val MAX_LOCATIONS = MAX_STOPS + 2
        /** Valhalla counts the roads around, 0 to 15. */
        private const val CITY_DENSITY = 8.0
        private val UNPAVED = setOf("compacted", "dirt", "gravel", "path")
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(body: String, mode: TravelMode): List<Route> {
            val root = json.parseToJsonElement(body).jsonObject
            val main = root["trip"]?.jsonObject ?: throw RoutingException("No route found")
            val alternates = (root["alternates"] as? JsonArray).orEmpty()
                .mapNotNull { (it as? JsonObject)?.get("trip")?.jsonObject }
            return (listOf(main) + alternates).map { parseTrip(it, mode) }
        }

        private fun parseTrip(trip: JsonObject, mode: TravelMode): Route {
            val unitsFactor = if (trip["units"]?.jsonPrimitive?.contentOrNull == "miles") 1609.344 else 1000.0
            val legs = trip["legs"]?.jsonArray.orEmpty().map { legEl ->
                val leg = legEl.jsonObject
                val summary = leg["summary"]?.jsonObject
                RouteLeg(
                    points = Polyline.decode(leg["shape"]?.jsonPrimitive?.contentOrNull ?: ""),
                    distanceMeters = (summary?.num("length") ?: 0.0) * unitsFactor,
                    durationSeconds = summary?.num("time") ?: 0.0,
                    maneuvers = leg["maneuvers"]?.jsonArray.orEmpty().map { m ->
                        val o = m.jsonObject
                        Maneuver(
                            type = o["type"]?.jsonPrimitive?.intOrNull ?: 0,
                            instruction = o["instruction"]?.jsonPrimitive?.contentOrNull ?: "",
                            streetNames = o["street_names"]?.jsonArray.orEmpty()
                                .mapNotNull { it.jsonPrimitive.contentOrNull },
                            lengthMeters = (o.num("length") ?: 0.0) * unitsFactor,
                            timeSeconds = o.num("time") ?: 0.0,
                            beginShapeIndex = o["begin_shape_index"]?.jsonPrimitive?.intOrNull ?: 0,
                            roundaboutExit = o["roundabout_exit_count"]?.jsonPrimitive?.intOrNull,
                        )
                    },
                )
            }
            val summary = trip["summary"]?.jsonObject
            return Route(
                legs = legs,
                distanceMeters = summary?.num("length")?.times(unitsFactor) ?: legs.sumOf { it.distanceMeters },
                durationSeconds = summary?.num("time") ?: legs.sumOf { it.durationSeconds },
                mode = mode,
            )
        }

        private fun JsonObject.num(key: String) = this[key]?.jsonPrimitive?.doubleOrNull

        fun errorMessage(body: String): String? = runCatching {
            json.parseToJsonElement(body).jsonObject["error"]?.jsonPrimitive?.contentOrNull
        }.getOrNull()

        /** Builds a Valhalla /trace_attributes request using precision-6 polyline matching. */
        fun traceAttributesRequestJson(route: Route): String = buildJsonObject {
            put("encoded_polyline", Polyline.encode(route.points, precision = 6))
            put("costing", route.mode.valhallaCosting)
            put("shape_match", "walk_or_snap")
            put("units", "kilometers")
            putJsonObject("filters") {
                put("action", "include")
                putJsonArray("attributes") {
                    add("edge.way_id")
                    add("edge.speed_limit")
                    add("edge.speed")
                    add("edge.lane_count")
                    add("edge.turn_lanes")
                    add("edge.begin_shape_index")
                    add("edge.end_shape_index")
                    add("edge.length")
                    add("edge.road_class")
                    add("edge.density")
                    add("edge.tunnel")
                    add("edge.surface")
                }
            }
        }.toString()

        /** A /trace_attributes request that lays a few positions onto the roads; [free] also against one-way roads. */
        fun matchRequestJson(trace: List<GeoPoint>, mode: TravelMode, free: Boolean): String = buildJsonObject {
            putJsonArray("shape") { trace.forEachIndexed { i, p -> addJsonObject { put("lat", p.lat); put("lon", p.lon); put("time", i) } } }
            put("costing", mode.valhallaCosting)
            if (free) putJsonObject("costing_options") { putJsonObject(mode.valhallaCosting) { put("ignore_oneways", true) } }
            put("shape_match", "map_snap")
            putJsonObject("trace_options") { put("search_radius", 30); put("gps_accuracy", 5) }
            putJsonObject("filters") {
                put("action", "include")
                putJsonArray("attributes") {
                    listOf("shape", "edge.end_heading", "edge.begin_heading", "edge.forward", "edge.traversability",
                        "matched.point", "matched.type", "matched.edge_index", "matched.distance_from_trace_point", "matched.distance_along_edge").forEach { add(it) }
                }
            }
        }.toString()

        /** Null when the positions fit no road. */
        fun parseMatch(body: String): RoadMatch? = runCatching {
            val root = json.parseToJsonElement(body).jsonObject
            val edges = root["edges"]?.jsonArray.orEmpty().map { it.jsonObject }
            val line = Polyline.decode(root["shape"]?.jsonPrimitive?.contentOrNull ?: return null)
            if (line.size < 2) return null
            val spots = root["matched_points"]?.jsonArray.orEmpty().map { el ->
                val m = el.jsonObject
                val edge = m["edge_index"]?.jsonPrimitive?.longOrNull?.let { edges.getOrNull(it.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()) }
                if (edge == null || m["type"]?.jsonPrimitive?.contentOrNull == "unmatched") return@map null
                val forward = edge["forward"]?.jsonPrimitive?.booleanOrNull ?: true
                val open = edge["traversability"]?.jsonPrimitive?.contentOrNull
                val point = GeoPoint(m.num("lat") ?: return@map null, m.num("lon") ?: return@map null)
                RoadMatch.Spot(
                    point = point, distance = m.num("distance_from_trace_point") ?: return@map null,
                    // The line itself knows the direction within a long bend; an edge only knows its ends.
                    headingDeg = RoadLine(line).run { bearingAt(match(point).progress.distanceAlong) },
                    against = open == if (forward) "backward" else "forward",
                )
            }
            RoadMatch(line, spots)
        }.getOrNull()

        /** Parses speed limits (km/h) and turn lanes from a Valhalla /trace_attributes JSON response. */
        fun parseTraceAttributes(body: String): RouteAttributes = runCatching {
            val root = json.parseToJsonElement(body).jsonObject
            val edges = (root["edges"] as? JsonArray).orEmpty().mapNotNull { el ->
                val e = el as? JsonObject ?: return@mapNotNull null
                val begin = e["begin_shape_index"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
                val end = e["end_shape_index"]?.jsonPrimitive?.intOrNull ?: begin
                val limit = e.num("speed_limit")?.takeIf { it in 5.0..200.0 }
                val advisory = e.num("speed")?.takeIf { it in 5.0..200.0 }
                val laneCount = e["lane_count"]?.jsonPrimitive?.intOrNull?.takeIf { it in 1..12 }
                val wayId = e["way_id"]?.jsonPrimitive?.longOrNull
                val lanes = parseTurnLanes(e["turn_lanes"])
                EdgeAttribute(
                    begin, end, limit, advisory, laneCount, lanes, wayId,
                    lengthMeters = e.num("length")?.times(1000),
                    roadClass = e["road_class"]?.jsonPrimitive?.contentOrNull,
                    urban = (e.num("density") ?: 0.0) >= CITY_DENSITY,
                    tunnel = e["tunnel"]?.jsonPrimitive?.booleanOrNull ?: false,
                    unpaved = e["surface"]?.jsonPrimitive?.contentOrNull in UNPAVED,
                )
            }
            RouteAttributes(edges)
        }.getOrDefault(RouteAttributes())

        private fun parseTurnLanes(el: JsonElement?): List<LaneInfo> = when (el) {
            is JsonArray -> el.mapNotNull { item ->
                val o = item as? JsonObject ?: return@mapNotNull null
                val dirs = (o["directions"] as? JsonArray).orEmpty()
                    .mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.let(::parseLaneDirection) }
                if (dirs.isEmpty()) return@mapNotNull null
                val active = (o["active"] as? JsonPrimitive)?.booleanOrNull ?: false
                LaneInfo(dirs, active)
            }
            is JsonPrimitive -> el.contentOrNull.orEmpty().split('|').mapNotNull { raw ->
                val dirs = raw.split(';').mapNotNull { parseLaneDirection(it.trim()) }
                if (dirs.isEmpty()) null else LaneInfo(dirs, active = false)
            }
            else -> emptyList()
        }

        private fun parseLaneDirection(raw: String): LaneDirection? = when (raw.lowercase()) {
            "through", "straight" -> LaneDirection.THROUGH
            "slight_left" -> LaneDirection.SLIGHT_LEFT
            "left" -> LaneDirection.LEFT
            "sharp_left" -> LaneDirection.SHARP_LEFT
            "slight_right" -> LaneDirection.SLIGHT_RIGHT
            "right" -> LaneDirection.RIGHT
            "sharp_right" -> LaneDirection.SHARP_RIGHT
            "uturn", "reverse" -> LaneDirection.UTURN
            "merge_to_left", "merge_left" -> LaneDirection.MERGE_LEFT
            "merge_to_right", "merge_right" -> LaneDirection.MERGE_RIGHT
            else -> null
        }

        private fun JsonArray?.orEmpty(): List<JsonElement> = this ?: emptyList()
    }
}
