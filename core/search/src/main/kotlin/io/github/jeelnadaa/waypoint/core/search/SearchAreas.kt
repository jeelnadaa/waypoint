package io.github.jeelnadaa.waypoint.core.search

import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** One piece of the compressed database (GitHub release files are capped at 2 GB). */
@Serializable
data class SearchPart(val file: String, val size: Long, val sha256: String, val url: String = "")

/** A region whose offline places database can be downloaded (places.json, SPEC.md §7.3). */
@Serializable
data class SearchArea(
    val id: String,
    val name: String,
    /** west, south, east, north. */
    val bbox: List<Double>,
    /** Build date as yyyymmdd. */
    val version: Int,
    /** Database layout; must match [PlacesDb.FORMAT]. */
    val format: Int,
    /** Number of places in it. */
    val count: Long = 0,
    /** Unpacked size and SHA-256. */
    val size: Long,
    val sha256: String,
    val parts: List<SearchPart>,
) {
    val downloadSize: Long get() = parts.sumOf { it.size }

    fun contains(p: GeoPoint): Boolean = bbox.size == 4 && p.lon in bbox[0]..bbox[2] && p.lat in bbox[1]..bbox[3]
}

@Serializable
data class SearchIndexCatalogDoc(val schema: Int, val areas: List<SearchArea>)

enum class SearchAreaError { NETWORK, CHECKSUM, NO_SPACE, TOO_NEW }

class SearchAreaException(val error: SearchAreaError, message: String) : Exception(message)

/** Reads places.json from the repo's "places" pre-release. */
class SearchAreaCatalog(private val http: OkHttpClient, private val indexUrl: String) {
    suspend fun fetch(): List<SearchArea> = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url(indexUrl).build()).execute().use { r ->
            if (!r.isSuccessful) throw SearchAreaException(SearchAreaError.NETWORK, "catalog HTTP ${r.code}")
            parse(r.body.string(), indexUrl)
        }
    }

    companion object {
        const val SUPPORTED_SCHEMA = 1
        private val json = Json { ignoreUnknownKeys = true }
        private val ID = Regex("[a-z0-9][a-z0-9-]{0,39}")
        private val FILE = Regex("[A-Za-z0-9._-]+")

        fun parse(text: String, indexUrl: String): List<SearchArea> {
            val doc = json.decodeFromString(SearchIndexCatalogDoc.serializer(), text)
            if (doc.schema > SUPPORTED_SCHEMA) throw SearchAreaException(SearchAreaError.TOO_NEW, "catalog schema ${doc.schema}")
            val base = indexUrl.toHttpUrl()
            return doc.areas
                .filter { a -> ID.matches(a.id) && a.format == PlacesDb.FORMAT && a.bbox.size == 4 && a.parts.isNotEmpty() && a.parts.all { FILE.matches(it.file) } }
                .map { a -> a.copy(parts = a.parts.map { it.copy(url = base.resolve(it.file)!!.toString()) }) }
        }
    }
}
