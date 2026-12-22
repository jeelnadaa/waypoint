package io.github.jeelnadaa.waypoint.core.data

import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.SavedPlace
import io.github.jeelnadaa.waypoint.core.model.SavedPlaceKind
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/** Saved places as a file: Waypoint's own backup, and the "Saved Places.json" Google hands out through Takeout. */
object PlacesBackup {
    @Serializable
    private data class Doc(val waypoint: Int, val saved: List<SavedPlace>)

    private const val VERSION = 1
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }

    /** Where the car stands is not worth keeping. */
    fun write(saved: List<SavedPlace>): String = json.encodeToString(Doc.serializer(), Doc(VERSION, saved.filter { it.kind != SavedPlaceKind.PARKED }))

    /** Null when the file is neither of the two. */
    fun read(text: String): List<SavedPlace>? {
        val root = runCatching { json.parseToJsonElement(text.removePrefix("\uFEFF")).jsonObject }.getOrNull() ?: return null
        return when {
            "waypoint" in root -> runCatching { json.decodeFromJsonElement(Doc.serializer(), root).saved }.getOrNull()?.filter { it.point.isReal() }
            "features" in root -> runCatching { root["features"]!!.jsonArray.mapNotNull { takeout(it) } }.getOrNull()
            else -> null
        }
    }

    private fun JsonElement?.obj(): JsonObject? = this as? JsonObject
    private fun JsonElement?.text(): String = (this as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
    private fun GeoPoint.isReal() = lat in -90.0..90.0 && lon in -180.0..180.0 && (lat != 0.0 || lon != 0.0)

    /** Both the present format (properties.location.name) and the older one (properties.Title). Lists without coordinates are left out. */
    private fun takeout(feature: JsonElement): SavedPlace? {
        val properties = feature.obj()?.get("properties").obj() ?: return null
        val location = (properties["location"] ?: properties["Location"]).obj()
        val at = feature.obj()?.get("geometry").obj()?.get("coordinates")?.let { c ->
            runCatching { c.jsonArray.map { (it as JsonPrimitive).doubleOrNull!! } }.getOrNull()?.takeIf { it.size >= 2 }?.let { GeoPoint(it[1], it[0]) }
        }?.takeIf { it.isReal() } ?: location?.get("Geo Coordinates").obj()?.let { g ->
            GeoPoint(g["Latitude"].text().toDoubleOrNull() ?: return null, g["Longitude"].text().toDoubleOrNull() ?: return null)
        }?.takeIf { it.isReal() } ?: return null
        val address = (location?.get("address") ?: location?.get("Address")).text()
        val name = sequenceOf(location?.get("name"), properties["Title"], location?.get("Business Name")).map { it.text() }.firstOrNull { it.isNotEmpty() }
            ?: address.substringBefore(',').ifEmpty { "%.5f, %.5f".format(java.util.Locale.ROOT, at.lat, at.lon) }
        return SavedPlace(id = "", name = name, point = at, address = address)
    }

    /** [incoming] without what is saved already. A home or work that is set stays; the other one comes in as an ordinary place. */
    fun news(saved: List<SavedPlace>, incoming: List<SavedPlace>): List<SavedPlace> {
        val all = saved.toMutableList()
        val added = mutableListOf<SavedPlace>()
        for (p in incoming) {
            if (all.any { Geo.distance(it.point, p.point) < SAME_M && (it.name.equals(p.name, ignoreCase = true) || (it.kind == p.kind && p.kind != SavedPlaceKind.CUSTOM)) }) continue
            val taken = p.kind == SavedPlaceKind.PARKED || (p.kind != SavedPlaceKind.CUSTOM && all.any { it.kind == p.kind })
            val entry = if (taken) p.copy(kind = SavedPlaceKind.CUSTOM) else p
            all += entry
            added += entry
        }
        return added
    }

    private const val SAME_M = 30.0
}
