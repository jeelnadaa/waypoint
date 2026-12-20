package io.github.jeelnadaa.waypoint.core.packs

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

@Serializable
enum class PackKind(val folder: String) {
    @SerialName("theme") THEME("themes"),
    @SerialName("voice") VOICE("voices"),
}

/** One downloadable pack, as listed in packs.json (SPEC.md §5.4). */
@Serializable
data class PackInfo(
    val kind: PackKind,
    val id: String,
    val name: String,
    val description: String = "",
    /** Voice packs: the world they were written for. */
    val theme: String? = null,
    val version: Int,
    /** Lowest app versionCode that can use the pack. */
    val minApp: Int = 0,
    val size: Long,
    val sha256: String,
    /** Zip file name, relative to packs.json. */
    val file: String,
    /** Absolute download URL; filled in from [file] when the catalog is read. */
    val url: String = "",
) {
    val key: String get() = "${kind.folder}/$id"
}

@Serializable
data class PackIndex(val schema: Int, val packs: List<PackInfo>)

/** Reads the pack catalog (packs.json on the repo's "packs" release). */
class PackCatalog(private val http: OkHttpClient, private val indexUrl: String) {

    suspend fun fetch(): List<PackInfo> = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url(indexUrl).build()).execute().use { r ->
            if (!r.isSuccessful) throw PackException(PackError.NETWORK, "catalog HTTP ${r.code}")
            parse(r.body.string(), indexUrl)
        }
    }

    companion object {
        const val SUPPORTED_SCHEMA = 1
        private val json = Json { ignoreUnknownKeys = true }
        private val ID = Regex("[a-z0-9][a-z0-9-]{0,39}")

        /** Parses packs.json; entries with unsafe ids or file names are dropped. */
        fun parse(text: String, indexUrl: String): List<PackInfo> {
            val index = json.decodeFromString(PackIndex.serializer(), text)
            if (index.schema > SUPPORTED_SCHEMA) throw PackException(PackError.TOO_NEW, "catalog schema ${index.schema}")
            val base = indexUrl.toHttpUrl()
            return index.packs.filter { ID.matches(it.id) && it.file.matches(Regex("[A-Za-z0-9._-]+\\.zip")) && it.size > 0 }
                .map { it.copy(url = base.resolve(it.file)!!.toString()) }
        }
    }
}

enum class PackError { NETWORK, CHECKSUM, INVALID, TOO_NEW }

class PackException(val error: PackError, message: String) : Exception(message)
