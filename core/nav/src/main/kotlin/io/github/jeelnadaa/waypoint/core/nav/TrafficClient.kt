package io.github.jeelnadaa.waypoint.core.nav

import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.IncidentKind
import io.github.jeelnadaa.waypoint.core.model.JamLevel
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteProgress
import io.github.jeelnadaa.waypoint.core.model.RouteTraffic
import io.github.jeelnadaa.waypoint.core.model.TrafficIncident
import io.github.jeelnadaa.waypoint.core.model.TrafficJam
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.core.model.withTraffic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import kotlin.math.cos

/**
 * Live traffic from TomTom (the owner's free key, SPEC.md §7.4). Our own routes are sent as they are and come back with
 * the time they take right now, where the jams are and how bad; the route itself never changes.
 */
class TrafficClient(
    private val http: OkHttpClient,
    private val key: () -> String?,
    private val baseUrl: String = "https://api.tomtom.com",
) {
    val enabled: Boolean get() = !key().isNullOrBlank()

    /** Every route with live times, quickest first. Routes that could not be checked keep their normal time. */
    suspend fun apply(routes: List<Route>): List<Route> {
        if (!enabled || routes.isEmpty() || routes.first().mode != TravelMode.DRIVE) return routes
        val live = coroutineScope { routes.map { r -> async { attempt { onRoute(r) } } }.awaitAll() }
        // Never compare a live time with a traffic-free one: that would crown the route we know least about.
        if (live.any { it == null }) return routes.mapIndexed { i, r -> live[i]?.let(r::withTraffic) ?: r }
        return routes.mapIndexed { i, r -> r.withTraffic(live[i]!!) }.sortedBy { it.durationSeconds }
    }

    suspend fun onRoute(route: Route): RouteTraffic? {
        val k = key()?.takeIf { it.isNotBlank() } ?: return null
        val pts = route.points
        if (pts.size < 2) return null
        val ends = "${pts.first().lat},${pts.first().lon}:${pts.last().lat},${pts.last().lon}"
        val url = "$baseUrl/routing/1/calculateRoute/$ends/json".toHttpUrl().newBuilder()
            .addQueryParameter("key", k).addQueryParameter("traffic", "true").addQueryParameter("travelMode", "car")
            .addQueryParameter("sectionType", "traffic").addQueryParameter("computeTravelTimeFor", "all").build()
        val body = buildJsonObject {
            putJsonArray("supportingPoints") {
                thin(pts).forEach { p -> addJsonObject { put("latitude", p.lat); put("longitude", p.lon) } }
            }
        }.toString()
        val request = Request.Builder().url(url).post(body.toRequestBody("application/json".toMediaType())).build()
        return http.newCall(request).await().use { r ->
            if (!r.isSuccessful) throw RoutingException("traffic HTTP ${r.code}")
            parseRoute(r.body.string(), route)
        }
    }

    /** Accidents, closures and road works in a box (south, west, north, east); empty when the box is too large. */
    suspend fun incidents(south: Double, west: Double, north: Double, east: Double): List<TrafficIncident> {
        val k = key()?.takeIf { it.isNotBlank() } ?: return emptyList()
        val km2 = (north - south) * 111.2 * (east - west) * 111.2 * cos(Math.toRadians((north + south) / 2))
        if (km2 <= 0 || km2 > MAX_BOX_KM2) return emptyList()
        val url = "$baseUrl/traffic/services/5/incidentDetails".toHttpUrl().newBuilder()
            .addQueryParameter("key", k).addQueryParameter("bbox", "$west,$south,$east,$north")
            .addQueryParameter("fields", FIELDS).addQueryParameter("language", "en-GB").addQueryParameter("timeValidityFilter", "present").build()
        return http.newCall(Request.Builder().url(url).build()).await().use { r ->
            if (!r.isSuccessful) throw RoutingException("incidents HTTP ${r.code}")
            parseIncidents(r.body.string())
        }
    }

    private suspend fun <T> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    companion object {
        private const val MAX_BOX_KM2 = 9_500.0
        private const val MAX_POINTS = 1_500
        private const val FIELDS = "{incidents{type,geometry{type,coordinates},properties{id,iconCategory,magnitudeOfDelay,events{description},roadNumbers,from,delay}}}"
        private val json = Json { ignoreUnknownKeys = true }

        private fun JsonObject.num(k: String) = this[k]?.jsonPrimitive?.doubleOrNull
        private fun JsonObject.text(k: String) = this[k]?.jsonPrimitive?.contentOrNull

        /** Points no closer than 25 m, and never more than the service takes. */
        internal fun thin(points: List<GeoPoint>): List<GeoPoint> {
            val out = ArrayList<GeoPoint>()
            for (p in points) if (out.isEmpty() || Geo.distance(out.last(), p) >= 25) out += p
            if (out.last() != points.last()) out += points.last()
            return RouteAlternatives.sample(out, MAX_POINTS)
        }

        internal fun parseRoute(body: String, route: Route): RouteTraffic? {
            val r = json.parseToJsonElement(body).jsonObject["routes"]?.jsonArray?.firstOrNull()?.jsonObject ?: return null
            val summary = r["summary"]?.jsonObject ?: return null
            val seconds = summary.num("travelTimeInSeconds") ?: return null
            val length = summary.num("lengthInMeters") ?: 0.0
            // The service rebuilt our route from its points. If it came out a different length it is a different road.
            if (route.distanceMeters > 0 && length !in route.distanceMeters * 0.85..route.distanceMeters * 1.15) return null
            val theirs = r["legs"]?.jsonArray.orEmpty().flatMap { it.jsonObject["points"]?.jsonArray.orEmpty() }
                .map { GeoPoint(it.jsonObject.num("latitude") ?: 0.0, it.jsonObject.num("longitude") ?: 0.0) }
            val jams = r["sections"]?.jsonArray.orEmpty().map { it.jsonObject }.filter { it.text("sectionType") == "TRAFFIC" }.mapNotNull { s ->
                val a = theirs.getOrNull(s["startPointIndex"]?.jsonPrimitive?.intOrNull ?: -1) ?: return@mapNotNull null
                val b = theirs.getOrNull(s["endPointIndex"]?.jsonPrimitive?.intOrNull ?: -1) ?: return@mapNotNull null
                val begin = RouteProgress.compute(route.points, a).segmentIndex
                val end = (RouteProgress.compute(route.points, b).segmentIndex + 1).coerceAtMost(route.points.lastIndex)
                if (end <= begin) return@mapNotNull null
                val level = when (s["magnitudeOfDelay"]?.jsonPrimitive?.intOrNull) {
                    0, 1 -> JamLevel.SLOW
                    2 -> JamLevel.HEAVY
                    else -> JamLevel.STOPPED
                }
                TrafficJam(begin, end, level, s.num("delayInSeconds") ?: 0.0)
            }
            return RouteTraffic(seconds, summary.num("trafficDelayInSeconds") ?: 0.0, jams)
        }

        internal fun parseIncidents(body: String): List<TrafficIncident> =
            json.parseToJsonElement(body).jsonObject["incidents"]?.jsonArray.orEmpty().mapNotNull { el ->
                val p = el.jsonObject["properties"]?.jsonObject ?: return@mapNotNull null
                val coordinates = el.jsonObject["geometry"]?.jsonObject?.get("coordinates") as? JsonArray ?: return@mapNotNull null
                val first = (coordinates.firstOrNull() as? JsonArray) ?: coordinates
                val point = GeoPoint(first.getOrNull(1)?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null, first.getOrNull(0)?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null)
                val kind = when (p["iconCategory"]?.jsonPrimitive?.intOrNull) {
                    1, 14 -> IncidentKind.ACCIDENT
                    8 -> IncidentKind.CLOSED
                    7, 9 -> IncidentKind.ROADWORKS
                    6 -> IncidentKind.JAM
                    else -> IncidentKind.HAZARD
                }
                TrafficIncident(
                    id = p.text("id") ?: "$point", kind = kind, point = point,
                    description = p["events"]?.jsonArray?.firstOrNull()?.jsonObject?.text("description").orEmpty(),
                    road = (p["roadNumbers"] as? JsonArray)?.firstOrNull()?.jsonPrimitive?.contentOrNull ?: p.text("from").orEmpty(),
                    delaySeconds = p.num("delay")?.toInt() ?: 0,
                )
            }

        private fun JsonArray?.orEmpty(): List<kotlinx.serialization.json.JsonElement> = this ?: emptyList()
    }
}
