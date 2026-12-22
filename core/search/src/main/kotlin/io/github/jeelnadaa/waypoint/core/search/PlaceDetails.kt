package io.github.jeelnadaa.waypoint.core.search

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** Live facts about one OpenStreetMap place. Empty strings and null mean "not known". */
data class PlaceDetails(
    val address: String = "",
    val phone: String = "",
    val website: String = "",
    val hours: OpeningHours? = null,
    val cuisine: String = "",
    val wheelchair: Boolean? = null,
    val takeaway: Boolean = false,
    val delivery: Boolean = false,
    val vegetarian: Boolean = false,
    val description: String = "",
)

/** Looks a place up by its OpenStreetMap id (Nominatim). One request per opened place page, cached by OkHttp. */
class PlaceDetailsClient(private val baseUrl: String, private val http: OkHttpClient) {
    /** [osm] = id * 10 + type, as in the map tiles. */
    suspend fun lookup(osm: Long): PlaceDetails? {
        val type = when (osm % 10) {
            1L -> "N"
            2L -> "W"
            3L -> "R"
            else -> return null
        }
        val url = "$baseUrl/lookup".toHttpUrl().newBuilder()
            .addQueryParameter("osm_ids", "$type${osm / 10}")
            .addQueryParameter("format", "jsonv2")
            .addQueryParameter("extratags", "1")
            .addQueryParameter("addressdetails", "1")
            .addQueryParameter("accept-language", "en")
            .build()
        return http.newCall(Request.Builder().url(url).build()).await().use { r ->
            if (!r.isSuccessful) throw HttpStatusException(r.code, "details HTTP ${r.code}")
            parse(r.body.string())
        }
    }

    companion object {
        fun parse(body: String): PlaceDetails? {
            val o = Json.parseToJsonElement(body).jsonArray.firstOrNull()?.jsonObject ?: return null
            val tags = o["extratags"] as? JsonObject ?: JsonObject(emptyMap())
            val parts = o["address"] as? JsonObject ?: JsonObject(emptyMap())
            fun tag(vararg keys: String) = keys.firstNotNullOfOrNull { tags[it]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank) }.orEmpty()
            fun part(vararg keys: String) = keys.firstNotNullOfOrNull { parts[it]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank) }
            val address = listOfNotNull(
                listOfNotNull(part("house_number"), part("road", "pedestrian")).joinToString(" ").ifBlank { null },
                part("neighbourhood", "quarter"), part("suburb", "city_district"), part("city", "town", "village"), part("postcode"),
            ).distinct().joinToString(", ")
            return PlaceDetails(
                address = address,
                phone = tag("phone", "contact:phone", "contact:mobile").substringBefore(';').trim(),
                website = tag("website", "contact:website", "url"),
                hours = tag("opening_hours").takeIf { it.isNotEmpty() }?.let(OpeningHours::parse),
                cuisine = tag("cuisine").split(';').take(3).joinToString(", ") { c -> c.trim().split('_', ' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } } },
                wheelchair = when (tag("wheelchair")) {
                    "yes", "designated" -> true
                    "no" -> false
                    else -> null
                },
                takeaway = tag("takeaway") in setOf("yes", "only"),
                delivery = tag("delivery") == "yes",
                vegetarian = tag("diet:vegetarian") in setOf("yes", "only"),
                description = tag("description:en", "description").take(240),
            )
        }
    }
}
