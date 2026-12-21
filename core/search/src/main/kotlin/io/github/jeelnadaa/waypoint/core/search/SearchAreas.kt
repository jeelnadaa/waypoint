package io.github.jeelnadaa.waypoint.core.search

import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** A region whose offline place search index can be downloaded (search.json). */
@Serializable
data class SearchArea(
    val id: String,
    val name: String,
    /** west, south, east, north. */
    val bbox: List<Double>,
    /** Build date as yyyymmdd. */
    val version: Int,
    /** Gzipped download file, relative to search.json. */
    val file: String,
    val downloadSize: Long,
    val downloadSha256: String,
    val indexSize: Long,
    val indexSha256: String,
    val url: String = "",
) {
    fun contains(p: GeoPoint): Boolean = bbox.size == 4 && p.lon in bbox[0]..bbox[2] && p.lat in bbox[1]..bbox[3]
}

@Serializable
data class SearchIndexCatalogDoc(val schema: Int, val areas: List<SearchArea>)

enum class SearchAreaError { NETWORK, CHECKSUM, NO_SPACE, TOO_NEW }

class SearchAreaException(val error: SearchAreaError, message: String) : Exception(message)

/** Reads search.json from the repo's "search" pre-release. */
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
                .filter { a -> ID.matches(a.id) && FILE.matches(a.file) && a.bbox.size == 4 }
                .map { a -> a.copy(url = base.resolve(a.file)!!.toString()) }
        }
    }
}
