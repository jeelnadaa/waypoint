package io.github.jeelnadaa.waypoint.core.search

import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Place
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** Place search and reverse geocoding with Photon (OpenStreetMap data). */
class PhotonClient(
    private val baseUrl: String,
    private val http: OkHttpClient,
    private val language: String = "en",
) {
    suspend fun search(query: String, near: GeoPoint?, limit: Int = 8): List<Place> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val url = "$baseUrl/api/".toHttpUrl().newBuilder()
            .addQueryParameter("q", q)
            .addQueryParameter("limit", limit.toString())
            .addQueryParameter("lang", language)
            .apply {
                if (near != null) {
                    addQueryParameter("lat", near.lat.toString())
                    addQueryParameter("lon", near.lon.toString())
                }
            }.build()
        return fetch(url.toString())
    }

    suspend fun reverse(point: GeoPoint): Place? {
        val url = "$baseUrl/reverse".toHttpUrl().newBuilder()
            .addQueryParameter("lat", point.lat.toString())
            .addQueryParameter("lon", point.lon.toString())
            .addQueryParameter("lang", language)
            .build()
        return fetch(url.toString()).firstOrNull()
    }

    private suspend fun fetch(url: String): List<Place> {
        val response = http.newCall(Request.Builder().url(url).build()).await()
        response.use {
            if (!it.isSuccessful) throw HttpStatusException(it.code, "Photon returned ${it.code}")
            return parse(it.body.string())
        }
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** Parses a Photon GeoJSON FeatureCollection. Features without a usable name or point are skipped. */
        fun parse(body: String): List<Place> {
            val root = json.parseToJsonElement(body).jsonObject
            val features = root["features"] as? JsonArray ?: return emptyList()
            return features.mapNotNull { f ->
                val obj = f as? JsonObject ?: return@mapNotNull null
                val coords = obj["geometry"]?.jsonObject?.get("coordinates")?.jsonArray ?: return@mapNotNull null
                val lon = coords.getOrNull(0)?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                val lat = coords.getOrNull(1)?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                val p = obj["properties"]?.jsonObject ?: JsonObject(emptyMap())
                fun s(key: String) = p[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                val street = listOfNotNull(s("housenumber"), s("street")).joinToString(" ").takeIf { it.isNotBlank() }
                val name = s("name") ?: street ?: return@mapNotNull null
                val subtitle = listOfNotNull(
                    street.takeIf { it != name },
                    s("district") ?: s("locality"),
                    s("city"),
                    s("country"),
                ).distinct().joinToString(", ")
                val category = s("osm_value")?.replace('_', ' ')?.replaceFirstChar { it.uppercase() } ?: ""
                val id = listOfNotNull(s("osm_type"), p["osm_id"]?.jsonPrimitive?.contentOrNull).joinToString(":")
                    .ifEmpty { "$lat,$lon" }
                Place(id = id, name = name, point = GeoPoint(lat, lon), subtitle = subtitle, category = category)
            }
        }
    }
}
