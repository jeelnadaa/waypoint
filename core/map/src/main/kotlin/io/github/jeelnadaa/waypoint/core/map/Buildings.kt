package io.github.jeelnadaa.waypoint.core.map

import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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

/** One zoom-8 square of buildings the base map does not have (SPEC.md §5.3): a PMTiles file. */
@Serializable
data class BuildingSquare(val x: Int, val y: Int, val file: String, val size: Long, val sha256: String, val count: Long = 0, val url: String = "")

@Serializable
data class BuildingArea(val id: String, val name: String, val version: Int, val cells: List<BuildingSquare>) {
    val size: Long get() = cells.sumOf { it.size }
}

@Serializable
internal data class BuildingCatalogDoc(val schema: Int, val areas: List<BuildingArea>)

enum class BuildingError { NETWORK, CHECKSUM, NO_SPACE, TOO_NEW }

class BuildingException(val error: BuildingError, message: String) : Exception(message)

data class BuildingDownload(val done: Long, val total: Long) {
    val fraction: Float get() = if (total <= 0) 0f else (done.toFloat() / total).coerceIn(0f, 1f)
}

data class BuildingsState(
    val areas: List<BuildingArea> = emptyList(),
    /** Squares on the phone: "x/y" to the file. */
    val onPhone: Map<String, File> = emptyMap(),
    val download: BuildingDownload? = null,
    val error: BuildingError? = null,
    val loading: Boolean = false,
) {
    private val online: Map<String, BuildingSquare> by lazy { areas.flatMap { it.cells }.associateBy { "${it.x}/${it.y}" } }

    /** Tile addresses of the squares a map view needs: from the phone when downloaded, else from the release. */
    fun inView(area: VisibleArea): List<String> {
        if (area.zoom < MIN_ZOOM || (online.isEmpty() && onPhone.isEmpty())) return emptyList()
        // A tilted map sees to the horizon; buildings that far away are not drawn.
        val c = area.center
        return squares(maxOf(area.south, c.lat - REACH), maxOf(area.west, c.lon - REACH), minOf(area.north, c.lat + REACH), minOf(area.east, c.lon + REACH))
            .mapNotNull { key -> onPhone[key]?.let { "pmtiles://file://${it.absolutePath}" } ?: online[key]?.let { "pmtiles://${it.url}" } }
    }

    /** What can be downloaded for a box on the map. */
    fun within(south: Double, west: Double, north: Double, east: Double): List<BuildingSquare> = squares(south, west, north, east).mapNotNull { online[it] }

    /** The squares within a day's reach of [p]. */
    fun around(p: GeoPoint): List<BuildingSquare> = within(p.lat - AROUND, p.lon - AROUND, p.lat + AROUND, p.lon + AROUND)

    /** Not on the phone, or there in an older version. */
    fun missing(squares: List<BuildingSquare>): List<BuildingSquare> = squares.filter { onPhone["${it.x}/${it.y}"]?.name != it.file }

    val sizeOnPhone: Long by lazy { onPhone.values.sumOf { it.length() } }

    companion object {
        const val CELL_ZOOM = 8
        const val MIN_ZOOM = 13.5
        private const val REACH = 0.12
        private const val AROUND = 0.6

        private fun squares(south: Double, west: Double, north: Double, east: Double): List<String> {
            if (north < south || east < west) return emptyList()
            return (TileMath.tileX(west, CELL_ZOOM)..TileMath.tileX(east, CELL_ZOOM)).flatMap { x ->
                (TileMath.tileY(north, CELL_ZOOM)..TileMath.tileY(south, CELL_ZOOM)).map { y -> "$x/$y" }
            }
        }
    }
}

/** The list of squares (kept on the phone, so it is there without internet) and the downloaded files. */
class BuildingStore(private val http: OkHttpClient, private val root: File, private val indexUrl: String) {
    private val listFile = File(root, "buildings.json")

    fun saved(): List<BuildingArea> = runCatching { parse(listFile.readText(), indexUrl) }.getOrDefault(emptyList())

    fun savedAt(): Long = listFile.lastModified()

    suspend fun fetch(): List<BuildingArea> = withContext(Dispatchers.IO) {
        val text = try {
            http.newCall(Request.Builder().url(indexUrl).build()).execute().use { r ->
                if (!r.isSuccessful) throw BuildingException(BuildingError.NETWORK, "catalog HTTP ${r.code}")
                r.body.string()
            }
        } catch (e: IOException) {
            throw BuildingException(BuildingError.NETWORK, e.message ?: "no connection")
        }
        parse(text, indexUrl).also {
            root.mkdirs()
            val partial = File(root, ".buildings.json")
            partial.writeText(text)
            partial.renameTo(listFile)
        }
    }

    /** The newest file of every square. */
    fun onPhone(): Map<String, File> = root.listFiles().orEmpty()
        .mapNotNull { f -> NAME.matchEntire(f.name)?.let { m -> Triple("${m.groupValues[2]}/${m.groupValues[3]}", m.groupValues[1].toInt(), f) } }
        .sortedBy { it.second }.associate { it.first to it.third }

    /** Downloads one square, carrying on where an earlier try stopped, and keeps it only when it is what the catalog says. */
    suspend fun install(s: BuildingSquare, onBytes: (Long) -> Unit) = withContext(Dispatchers.IO) {
        root.mkdirs()
        val dest = File(root, s.file)
        val partial = File(root, ".${s.file}.partial")
        if (partial.length() > s.size) partial.delete()
        if (root.usableSpace < s.size - partial.length() + SPARE_BYTES) throw BuildingException(BuildingError.NO_SPACE, "needs ${s.size / 1_000_000} MB")
        try {
            var have = partial.length()
            if (have < s.size) {
                val request = Request.Builder().url(s.url).apply { if (have > 0) header("Range", "bytes=$have-") }.build()
                http.newCall(request).execute().use { r ->
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code} for ${s.file}")
                    if (r.code != 206) have = 0
                    onBytes(have)
                    FileOutputStream(partial, have > 0).use { out ->
                        val buf = ByteArray(128 * 1024)
                        val input = r.body.byteStream()
                        while (true) {
                            ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            onBytes(n.toLong())
                        }
                    }
                }
            } else onBytes(have)
        } catch (e: IOException) {
            throw BuildingException(BuildingError.NETWORK, e.message ?: "download failed")
        }
        if (partial.length() < s.size) throw BuildingException(BuildingError.NETWORK, "${s.file} ended early")
        if (partial.length() != s.size || !partial.sha256().equals(s.sha256, ignoreCase = true)) {
            partial.delete()
            throw BuildingException(BuildingError.CHECKSUM, "${s.file} is damaged")
        }
        if (!partial.renameTo(dest)) throw BuildingException(BuildingError.NETWORK, "cannot store ${s.file}")
        // Older versions of this square.
        root.listFiles().orEmpty().filter { it.name != s.file && NAME.matchEntire(it.name)?.groupValues?.drop(2) == listOf("${s.x}", "${s.y}") }.forEach { it.delete() }
    }

    fun removeAll() = root.listFiles().orEmpty().filter { it.name.trimStart('.').startsWith("buildings-") }.forEach { it.delete() }

    private fun File.sha256(): String {
        val digest = MessageDigest.getInstance("SHA-256")
        inputStream().use { input ->
            val buf = ByteArray(128 * 1024)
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
        private val NAME = Regex("buildings-[a-z0-9-]+-(\\d{8})-(\\d+)-(\\d+)\\.pmtiles")

        fun parse(text: String, indexUrl: String): List<BuildingArea> {
            val doc = json.decodeFromString(BuildingCatalogDoc.serializer(), text)
            if (doc.schema > SUPPORTED_SCHEMA) throw BuildingException(BuildingError.TOO_NEW, "catalog schema ${doc.schema}")
            val base = indexUrl.toHttpUrl()
            return doc.areas.map { a -> a.copy(cells = a.cells.filter { NAME.matches(it.file) }.map { it.copy(url = base.resolve(it.file)!!.toString()) }) }
                .filter { it.cells.isNotEmpty() }
        }
    }
}

class BuildingManager(private val store: BuildingStore, private val scope: CoroutineScope, private val clock: () -> Long = System::currentTimeMillis) {
    private val _state = MutableStateFlow(BuildingsState())
    val state: StateFlow<BuildingsState> = _state
    private var job: Job? = null
    private val wanted = LinkedHashMap<String, BuildingSquare>()
    private var finished = 0L

    init {
        scope.launch {
            val (areas, files) = withContext(Dispatchers.IO) { store.saved() to store.onPhone() }
            _state.update { it.copy(areas = areas.ifEmpty { it.areas }, onPhone = files + it.onPhone) }
        }
    }

    /** Asks for the list again when it is older than a day, or [now]. */
    fun refresh(now: Boolean = false) {
        if (_state.value.loading) return
        if (!now && _state.value.areas.isNotEmpty() && clock() - store.savedAt() < DAY_MS) return
        _state.update { it.copy(loading = true, error = null) }
        scope.launch {
            runCatching { store.fetch() }
                .onSuccess { list -> _state.update { it.copy(areas = list, loading = false) } }
                .onFailure { e -> _state.update { it.copy(loading = false, error = (e as? BuildingException)?.error ?: BuildingError.NETWORK) } }
        }
    }

    /** Adds these squares to the download, one after another. Those already on the phone are skipped. */
    fun download(squares: List<BuildingSquare>) {
        _state.value.missing(squares).forEach { wanted.putIfAbsent(it.file, it) }
        if (wanted.isEmpty() || job?.isActive == true) return publish(0)
        finished = 0
        _state.update { it.copy(error = null) }
        publish(0)
        job = scope.launch {
            try {
                while (wanted.isNotEmpty()) {
                    val next = wanted.values.first()
                    fetchWithRetry(next)
                    wanted.remove(next.file)
                    finished += next.size
                    val files = withContext(Dispatchers.IO) { store.onPhone() }
                    _state.update { it.copy(onPhone = files) }
                    publish(0)
                }
            } catch (e: BuildingException) {
                _state.update { it.copy(error = e.error) }
            } finally {
                wanted.clear()
                _state.update { it.copy(download = null) }
            }
        }
    }

    private suspend fun fetchWithRetry(s: BuildingSquare) {
        for (attempt in 1..TRIES) {
            var got = 0L
            var shown = 0L
            try {
                store.install(s) { n ->
                    got += n
                    if (got - shown > 512 * 1024) {
                        shown = got
                        publish(got)
                    }
                }
                return
            } catch (e: BuildingException) {
                if (attempt == TRIES || e.error == BuildingError.NO_SPACE) throw e
                kotlinx.coroutines.delay(attempt * RETRY_MS)
            }
        }
    }

    private fun publish(current: Long) {
        if (wanted.isEmpty()) return
        val total = finished + synchronized(wanted) { wanted.values.sumOf { it.size } }
        _state.update { it.copy(download = BuildingDownload((finished + current).coerceAtMost(total), total)) }
    }

    /** Stops; what is complete stays, and the square in progress carries on from there next time. */
    fun stop() {
        job?.cancel()
        job = null
    }

    fun removeAll() {
        stop()
        store.removeAll()
        _state.update { it.copy(onPhone = emptyMap(), download = null, error = null) }
    }

    private companion object {
        const val DAY_MS = 24 * 3600 * 1000L
        const val TRIES = 4
        const val RETRY_MS = 1_500L
    }
}
