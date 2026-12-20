package io.github.jeelnadaa.waypoint.core.nav

import io.github.jeelnadaa.waypoint.core.model.Maneuver
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteLeg
import io.github.jeelnadaa.waypoint.core.model.RouteStop
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.core.model.Units
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
    /** Returns the main route first, then alternatives. */
    suspend fun route(stops: List<RouteStop>, mode: TravelMode, units: Units = Units.METRIC): List<Route>
}

/**
 * Routes from a Valhalla server. Route geometry, distances, times and turn instructions come from
 * Valhalla; everything else (progress, heading, announcements) is computed on the phone.
 */
class ValhallaClient(
    private val baseUrl: String,
    private val http: OkHttpClient,
    private val language: String = "en-US",
) : Router {
    /** Returns the main route first, then alternatives (only requested when there are no stops). */
    override suspend fun route(stops: List<RouteStop>, mode: TravelMode, units: Units): List<Route> {
        require(stops.size >= 2) { "need a start and a destination" }
        require(stops.size <= MAX_LOCATIONS) { "at most ${MAX_STOPS} stops between start and destination" }
        val body = requestJson(stops, mode, units)
        val request = Request.Builder()
            .url("$baseUrl/route")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        val response = http.newCall(request).await()
        response.use {
            val text = it.body.string()
            if (!it.isSuccessful) throw RoutingException(errorMessage(text) ?: "Routing failed (${it.code})")
            return parse(text, mode)
        }
    }

    /** The /route request body; the on-device engine takes the same JSON. */
    fun requestJson(stops: List<RouteStop>, mode: TravelMode, units: Units): String = buildJsonObject {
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
        if (stops.size == 2) put("alternates", 2)
        putJsonObject("directions_options") {
            put("units", if (units == Units.METRIC) "kilometers" else "miles")
            put("language", language)
        }
    }.toString()

    companion object {
        const val MAX_STOPS = 8
        const val MAX_LOCATIONS = MAX_STOPS + 2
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

        private fun JsonArray?.orEmpty(): List<kotlinx.serialization.json.JsonElement> = this ?: emptyList()
    }
}
