package io.github.jeelnadaa.waypoint.core.map

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest

/** A file of map tiles on a release. */
interface TileFile {
    val file: String
    val size: Long
    val sha256: String
    val url: String
}

/** A piece of a country's base map. */
@Serializable
data class MapPart(override val file: String, override val size: Long, override val sha256: String, override val url: String = "") : TileFile

/** The whole base map of a country (SPEC.md §4.2): one PMTiles file in parts. */
@Serializable
data class BaseMap(
    val id: String,
    val name: String,
    /** west, south, east, north. */
    val bbox: List<Double>,
    val version: Int,
    val parts: List<MapPart>,
    /** Zoom-8 squares that lie in this country only: there its file has the whole picture. */
    val own: List<List<Int>> = emptyList(),
) {
    val size: Long get() = parts.sumOf { it.size }
}

/** One zoom-8 square of buildings the base map does not have (SPEC.md §5.3): a PMTiles file. */
@Serializable
data class BuildingSquare(
    val x: Int,
    val y: Int,
    override val file: String,
    override val size: Long,
    override val sha256: String,
    val count: Long = 0,
    override val url: String = "",
) : TileFile

@Serializable
data class BuildingArea(val id: String, val name: String, val version: Int, val cells: List<BuildingSquare>) {
    val size: Long get() = cells.sumOf { it.size }
}

@Serializable
private data class BaseMapDoc(val schema: Int, val areas: List<BaseMap>)

@Serializable
private data class BuildingDoc(val schema: Int, val areas: List<BuildingArea>)

internal const val SQUARE_ZOOM = 8
internal fun squareKey(x: Int, y: Int): Long = (x.toLong() shl 32) or y.toLong()

enum class TilesError { NETWORK, CHECKSUM, NO_SPACE, TOO_NEW }

/** [gone]: the file is not on the release any more. */
class TilesException(val error: TilesError, message: String, val gone: Boolean = false) : Exception(message)

/** The lists of what there is (kept on the phone, so they are there without internet) and the downloaded files. */
class TileStore(private val http: OkHttpClient, private val root: File, private val mapsUrl: String, private val buildingsUrl: String) {
    private val mapsList = File(root, "basemap.json")
    private val buildingsList = File(root, "buildings.json")

    fun savedMaps(): List<BaseMap> = runCatching { parseMaps(mapsList.readText(), mapsUrl) }.getOrDefault(emptyList())
    fun savedBuildings(): List<BuildingArea> = runCatching { parseBuildings(buildingsList.readText(), buildingsUrl) }.getOrDefault(emptyList())
    fun savedAt(): Long = minOf(mapsList.lastModified(), buildingsList.lastModified())

    suspend fun fetchMaps(): List<BaseMap> = withContext(Dispatchers.IO) {
        val text = get(mapsUrl)
        parseMaps(text, mapsUrl).also { put(mapsList, text) }
    }

    suspend fun fetchBuildings(): List<BuildingArea> = withContext(Dispatchers.IO) {
        val text = get(buildingsUrl)
        parseBuildings(text, buildingsUrl).also { put(buildingsList, text) }
    }

    private fun get(url: String): String = try {
        http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) throw TilesException(TilesError.NETWORK, "catalog HTTP ${r.code}")
            r.body.string()
        }
    } catch (e: IOException) {
        throw TilesException(TilesError.NETWORK, e.message ?: "no connection")
    }

    private fun put(file: File, text: String) {
        root.mkdirs()
        val partial = File(root, ".${file.name}")
        partial.writeText(text)
        if (!partial.renameTo(file)) {
            file.delete()
            partial.renameTo(file)
        }
    }

    fun files(): Map<String, File> = root.listFiles().orEmpty().filter { SQUARE.matches(it.name) || PART.matches(it.name) }.associateBy { it.name }

    /** Base maps whose every part is here, as they were when downloaded, whatever the list says now. */
    fun installedMaps(): List<BaseMap> = root.listFiles().orEmpty().filter { INSTALLED.matches(it.name) }
        .mapNotNull { runCatching { json.decodeFromString(BaseMap.serializer(), it.readText()) }.getOrNull() }
        .filter { m -> m.parts.all { File(root, it.file).length() == it.size } }

    /** All parts of [map] are here: from now on it is the one that is drawn, and an older version goes. */
    fun install(map: BaseMap) {
        put(File(root, "installed-${map.id}.json"), json.encodeToString(BaseMap.serializer(), map))
        val keep = map.parts.map { it.file }.toSet()
        partsOf(map.id).filter { it.name !in keep }.forEach { it.delete() }
    }

    private fun partsOf(id: String) = root.listFiles().orEmpty().filter { it.name.trimStart('.').startsWith("basemap-$id-") }

    /** Downloads one file, carrying on where an earlier try stopped, and keeps it only when it is what the list says. */
    suspend fun fetch(f: TileFile, onBytes: (have: Long) -> Unit): Unit = withContext(Dispatchers.IO) {
        root.mkdirs()
        val partial = File(root, ".${f.file}.partial")
        if (partial.length() > f.size) partial.delete()
        if (root.usableSpace < f.size - partial.length() + SPARE_BYTES) throw TilesException(TilesError.NO_SPACE, "needs ${f.size / 1_000_000} MB")
        try {
            var have = partial.length()
            onBytes(have)
            if (have < f.size) {
                val request = Request.Builder().url(f.url).apply { if (have > 0) header("Range", "bytes=$have-") }.build()
                http.newCall(request).execute().use { r ->
                    if (r.code == 404 || r.code == 410) {
                        partial.delete()
                        throw TilesException(TilesError.NETWORK, "${f.file} is gone", gone = true)
                    }
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code} for ${f.file}")
                    if (r.code != 206) have = 0
                    FileOutputStream(partial, have > 0).use { out ->
                        val buf = ByteArray(128 * 1024)
                        val input = r.body.byteStream()
                        while (true) {
                            ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            have += n
                            onBytes(have)
                        }
                    }
                }
            }
        } catch (e: IOException) {
            throw TilesException(TilesError.NETWORK, e.message ?: "download failed")
        }
        if (partial.length() < f.size) throw TilesException(TilesError.NETWORK, "${f.file} ended early")
        if (partial.length() != f.size || !partial.sha256().equals(f.sha256, ignoreCase = true)) {
            partial.delete()
            throw TilesException(TilesError.CHECKSUM, "${f.file} is damaged")
        }
        if (!partial.renameTo(File(root, f.file))) throw TilesException(TilesError.NETWORK, "cannot store ${f.file}")
        // Older versions of the same square.
        square(f.file)?.let { (_, key) -> files().values.filter { it.name != f.file && square(it.name)?.second == key }.forEach { it.delete() } }
    }

    fun removeMap(id: String) {
        File(root, "installed-$id.json").delete()
        partsOf(id).forEach { it.delete() }
    }

    fun removeBuildings() = root.listFiles().orEmpty().filter { it.name.trimStart('.').startsWith("buildings-") }.forEach { it.delete() }

    private fun File.sha256(): String {
        val digest = MessageDigest.getInstance("SHA-256")
        inputStream().use { input ->
            val buf = ByteArray(256 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val SUPPORTED_SCHEMA = 1
        private const val SPARE_BYTES = 200L * 1024 * 1024
        private val json = Json { ignoreUnknownKeys = true }
        private val SQUARE = Regex("buildings-[a-z0-9-]+-(\\d{8})-(\\d+)-(\\d+)\\.pmtiles")
        private val PART = Regex("basemap-[a-z0-9-]+-\\d{8}\\.pmtiles\\.\\d\\d")
        private val INSTALLED = Regex("installed-[a-z0-9-]+\\.json")

        /** The country a part of a base map belongs to. */
        internal fun mapOf(name: String): String? = PART.takeIf { it.matches(name) }?.let { name.removePrefix("basemap-").substringBeforeLast(".pmtiles").substringBeforeLast('-') }

        /** Version and square of a building file. */
        internal fun square(name: String): Pair<Int, Long>? = SQUARE.matchEntire(name)?.destructured?.let { (v, x, y) -> v.toInt() to squareKey(x.toInt(), y.toInt()) }

        private fun check(schema: Int) {
            if (schema > SUPPORTED_SCHEMA) throw TilesException(TilesError.TOO_NEW, "catalog schema $schema")
        }

        fun parseMaps(text: String, listUrl: String): List<BaseMap> {
            val doc = json.decodeFromString(BaseMapDoc.serializer(), text)
            check(doc.schema)
            val base = listUrl.toHttpUrl()
            return doc.areas.filter { a -> a.bbox.size == 4 && a.parts.isNotEmpty() && a.parts.all { PART.matches(it.file) } }
                .map { a -> a.copy(parts = a.parts.map { it.copy(url = base.resolve(it.file)!!.toString()) }) }
        }

        fun parseBuildings(text: String, listUrl: String): List<BuildingArea> {
            val doc = json.decodeFromString(BuildingDoc.serializer(), text)
            check(doc.schema)
            val base = listUrl.toHttpUrl()
            return doc.areas.map { a -> a.copy(cells = a.cells.filter { SQUARE.matches(it.file) }.map { it.copy(url = base.resolve(it.file)!!.toString()) }) }
                .filter { it.cells.isNotEmpty() }
        }
    }
}
