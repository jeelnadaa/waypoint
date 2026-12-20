package io.github.jeelnadaa.waypoint.core.routing

import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** One part of a region's gzipped tile extract (GitHub release files are capped at 2 GB). */
@Serializable
data class TilePart(val file: String, val size: Long, val sha256: String, val url: String = "")

/** A region whose routing tiles can be downloaded (routing.json, SPEC.md §7.2). */
@Serializable
data class RoutingArea(
    val id: String,
    val name: String,
    /** west, south, east, north. */
    val bbox: List<Double>,
    /** Build date as yyyymmdd: newer data has a higher number. */
    val version: Int,
    /** Valhalla version that built the tiles; must match the engine in the app. */
    val valhalla: String,
    /** Size and SHA-256 of the unpacked tiles.tar. */
    val tarSize: Long,
    val tarSha256: String,
    val parts: List<TilePart>,
) {
    val downloadSize: Long get() = parts.sumOf { it.size }

    fun contains(p: GeoPoint): Boolean = bbox.size == 4 && p.lon in bbox[0]..bbox[2] && p.lat in bbox[1]..bbox[3]
}

@Serializable
data class RoutingIndex(val schema: Int, val areas: List<RoutingArea>)

/** Reads routing.json from the repo's "routing" release. */
class RoutingCatalog(private val http: OkHttpClient, private val indexUrl: String) {

    suspend fun fetch(): List<RoutingArea> = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url(indexUrl).build()).execute().use { r ->
            if (!r.isSuccessful) throw RoutingAreaException(AreaError.NETWORK, "catalog HTTP ${r.code}")
            parse(r.body.string(), indexUrl)
        }
    }

    companion object {
        const val SUPPORTED_SCHEMA = 1
        /** The Valhalla version inside io.github.rallista:valhalla-mobile (tiles must match). */
        const val ENGINE_VALHALLA = "3.9.2"
        private val json = Json { ignoreUnknownKeys = true }
        private val ID = Regex("[a-z0-9][a-z0-9-]{0,39}")
        private val FILE = Regex("[A-Za-z0-9._-]+")

        /** Parses routing.json, keeping only safe areas built for this app's engine. */
        fun parse(text: String, indexUrl: String, engine: String = ENGINE_VALHALLA): List<RoutingArea> {
            val index = json.decodeFromString(RoutingIndex.serializer(), text)
            if (index.schema > SUPPORTED_SCHEMA) throw RoutingAreaException(AreaError.TOO_NEW, "catalog schema ${index.schema}")
            val base = indexUrl.toHttpUrl()
            return index.areas
                .filter { a -> ID.matches(a.id) && a.valhalla == engine && a.bbox.size == 4 && a.parts.isNotEmpty() && a.parts.all { FILE.matches(it.file) } }
                .map { a -> a.copy(parts = a.parts.map { it.copy(url = base.resolve(it.file)!!.toString()) }) }
        }
    }
}

enum class AreaError { NETWORK, CHECKSUM, NO_SPACE, TOO_NEW }

class RoutingAreaException(val error: AreaError, message: String) : Exception(message)
