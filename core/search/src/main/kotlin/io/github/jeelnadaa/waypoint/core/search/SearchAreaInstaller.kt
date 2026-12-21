package io.github.jeelnadaa.waypoint.core.search

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import kotlin.coroutines.coroutineContext

@Serializable
data class InstalledSearchArea(val area: SearchArea, val indexPath: String)

data class SearchAreaEntry(
    val area: SearchArea,
    val installedVersion: Int?,
    val progress: Float? = null,
    val error: SearchAreaError? = null,
) {
    val installed: Boolean get() = installedVersion != null
    val updateAvailable: Boolean get() = installedVersion != null && area.version > installedVersion
}

data class SearchAreasState(
    val entries: List<SearchAreaEntry> = emptyList(),
    val installed: List<InstalledSearchArea> = emptyList(),
    val loading: Boolean = false,
    val catalogError: SearchAreaError? = null,
)

/** Downloads, verifies (SHA-256 on compressed + unpacked index), and atomically installs offline search indexes. */
class SearchAreaInstaller(private val http: OkHttpClient, private val root: File) {
    private val json = Json { ignoreUnknownKeys = true }

    fun installed(): List<InstalledSearchArea> = root.listFiles().orEmpty()
        .filter { it.isDirectory && !it.name.startsWith(".") }
        .mapNotNull { dir ->
            val idx = File(dir, INDEX_FILE)
            val meta = File(dir, META_FILE)
            if (!idx.isFile || !meta.isFile) return@mapNotNull null
            runCatching { InstalledSearchArea(json.decodeFromString(SearchArea.serializer(), meta.readText()), idx.absolutePath) }.getOrNull()
        }

    suspend fun install(area: SearchArea, onProgress: (Float) -> Unit = {}) = withContext(Dispatchers.IO) {
        root.mkdirs()
        if (root.usableSpace < area.indexSize + 100L * 1024 * 1024) {
            throw SearchAreaException(SearchAreaError.NO_SPACE, "needs ${area.indexSize / 1_000_000} MB free")
        }
        val dir = File(root, area.id).apply { mkdirs() }
        val partial = File(dir, ".$INDEX_FILE.partial")
        try {
            val response = http.newCall(Request.Builder().url(area.url).build()).execute()
            response.use { r ->
                if (!r.isSuccessful) throw IOException("HTTP ${r.code} for ${area.file}")
                val dlDigest = MessageDigest.getInstance("SHA-256")
                val idxDigest = MessageDigest.getInstance("SHA-256")
                var dlBytes = 0L
                val total = area.downloadSize.coerceAtLeast(1L).toFloat()
                val counting = object : java.io.FilterInputStream(r.body.byteStream()) {
                    private fun track(n: Int) {
                        if (n > 0) {
                            dlBytes += n
                            if (dlBytes > area.downloadSize) throw SearchAreaException(SearchAreaError.CHECKSUM, "download larger than listed")
                            onProgress(dlBytes / total)
                        }
                    }

                    override fun read(): Int {
                        val v = super.read()
                        if (v >= 0) {
                            dlDigest.update(v.toByte())
                            track(1)
                        }
                        return v
                    }

                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        val n = super.read(b, off, len)
                        if (n > 0) {
                            dlDigest.update(b, off, n)
                            track(n)
                        }
                        return n
                    }
                }
                var written = 0L
                GZIPInputStream(counting, 64 * 1024).use { gz ->
                    partial.outputStream().buffered(128 * 1024).use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = gz.read(buf)
                            if (n < 0) break
                            written += n
                            if (written > area.indexSize) throw SearchAreaException(SearchAreaError.CHECKSUM, "index larger than listed")
                            idxDigest.update(buf, 0, n)
                            out.write(buf, 0, n)
                        }
                    }
                    // Drain any trailing gzip bytes to finish the download SHA-256 check.
                    val drain = ByteArray(16 * 1024)
                    while (counting.read(drain) >= 0) {
                        // consume trailing bytes for SHA-256
                    }
                }
                val dlHex = dlDigest.digest().joinToString("") { "%02x".format(it) }
                if (dlBytes != area.downloadSize || !dlHex.equals(area.downloadSha256, ignoreCase = true)) {
                    throw SearchAreaException(SearchAreaError.CHECKSUM, "${area.id}: download checksum mismatch")
                }
                val idxHex = idxDigest.digest().joinToString("") { "%02x".format(it) }
                if (written != area.indexSize || !idxHex.equals(area.indexSha256, ignoreCase = true)) {
                    throw SearchAreaException(SearchAreaError.CHECKSUM, "${area.id}: index checksum mismatch")
                }
            }
            val dest = File(dir, INDEX_FILE)
            if (!partial.renameTo(dest)) {
                if (dest.exists()) dest.delete()
                if (!partial.renameTo(dest)) throw IOException("cannot install ${area.id}")
            }
            File(dir, META_FILE).writeText(json.encodeToString(SearchArea.serializer(), area))
        } catch (e: IOException) {
            throw SearchAreaException(SearchAreaError.NETWORK, e.message ?: "download failed")
        } finally {
            partial.delete()
        }
    }

    fun remove(id: String): Boolean = File(root, id).takeIf { it.isDirectory }?.deleteRecursively() ?: false

    companion object {
        const val INDEX_FILE = "places.wpsi"
        const val META_FILE = "search.json"
    }
}

class SearchAreaManager(
    private val catalog: SearchAreaCatalog,
    private val installer: SearchAreaInstaller,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(reload(SearchAreasState()))
    val state: StateFlow<SearchAreasState> = _state

    private fun reload(s: SearchAreasState, remote: List<SearchArea>? = null): SearchAreasState {
        val installed = installer.installed()
        val byId = installed.associateBy { it.area.id }
        val areas = remote ?: s.entries.map { it.area }.ifEmpty { installed.map { it.area } }
        return s.copy(
            installed = installed,
            entries = areas.map { a ->
                val prev = s.entries.firstOrNull { it.area.id == a.id }
                SearchAreaEntry(a, byId[a.id]?.area?.version, prev?.progress, prev?.error)
            },
        )
    }

    fun refresh() {
        _state.update { it.copy(loading = true, catalogError = null) }
        scope.launch {
            runCatching { catalog.fetch() }
                .onSuccess { list -> _state.update { reload(it, list).copy(loading = false) } }
                .onFailure { e ->
                    val err = (e as? SearchAreaException)?.error ?: SearchAreaError.NETWORK
                    _state.update { it.copy(loading = false, catalogError = err) }
                }
        }
    }

    fun install(area: SearchArea) {
        updateEntry(area.id) { it.copy(progress = 0f, error = null) }
        scope.launch {
            runCatching {
                installer.install(area) { p -> updateEntry(area.id) { it.copy(progress = p.coerceIn(0f, 1f)) } }
            }.onSuccess {
                _state.update { reload(it) }
                updateEntry(area.id) { it.copy(progress = null, error = null) }
            }.onFailure { e ->
                val err = (e as? SearchAreaException)?.error ?: SearchAreaError.NETWORK
                updateEntry(area.id) { it.copy(progress = null, error = err) }
            }
        }
    }

    fun remove(id: String) {
        installer.remove(id)
        _state.update { reload(it) }
    }

    private fun updateEntry(id: String, fn: (SearchAreaEntry) -> SearchAreaEntry) {
        _state.update { s -> s.copy(entries = s.entries.map { if (it.area.id == id) fn(it) else it }) }
    }
}
