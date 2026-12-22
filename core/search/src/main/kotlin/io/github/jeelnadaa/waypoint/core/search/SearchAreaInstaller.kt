package io.github.jeelnadaa.waypoint.core.search

import io.github.jeelnadaa.waypoint.core.model.ResumingInput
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
import java.io.InputStream
import java.io.SequenceInputStream
import java.security.MessageDigest
import java.util.Enumeration
import java.util.zip.GZIPInputStream
import kotlin.coroutines.coroutineContext

@Serializable
data class InstalledSearchArea(val area: SearchArea, val path: String)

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

/**
 * Downloads the parts one after another, checks each part's size and SHA-256 while streaming, unpacks on the fly (no
 * second copy on disk) and swaps the database in only when the whole of it matches the catalog.
 */
class SearchAreaInstaller(private val http: OkHttpClient, private val root: File) {
    private val json = Json { ignoreUnknownKeys = true }

    fun installed(): List<InstalledSearchArea> = root.listFiles().orEmpty()
        .filter { it.isDirectory && !it.name.startsWith(".") }
        .mapNotNull { dir ->
            val meta = File(dir, META_FILE)
            if (!meta.isFile) return@mapNotNull null
            runCatching { json.decodeFromString(SearchArea.serializer(), meta.readText()) }.getOrNull()
                ?.let { area -> InstalledSearchArea(area, File(dir, fileName(area)).absolutePath) }?.takeIf { File(it.path).isFile }
        }

    suspend fun install(area: SearchArea, onProgress: (Float) -> Unit = {}) = withContext(Dispatchers.IO) {
        val dir = File(root, area.id).apply { mkdirs() }
        if (dir.usableSpace < area.size + 100L * 1024 * 1024) {
            throw SearchAreaException(SearchAreaError.NO_SPACE, "needs ${area.size / 1_000_000} MB free")
        }
        val partial = File(dir, ".partial")
        val total = area.downloadSize.coerceAtLeast(1).toFloat()
        var downloaded = 0L
        try {
            val parts = Parts(area.parts) { n -> downloaded += n; onProgress(downloaded / total) }
            val digest = MessageDigest.getInstance("SHA-256")
            var written = 0L
            GZIPInputStream(SequenceInputStream(parts), 64 * 1024).use { gz ->
                partial.outputStream().buffered(256 * 1024).use { out ->
                    val buf = ByteArray(128 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = gz.read(buf)
                        if (n < 0) break
                        written += n
                        if (written > area.size) throw SearchAreaException(SearchAreaError.CHECKSUM, "database larger than listed")
                        digest.update(buf, 0, n)
                        out.write(buf, 0, n)
                    }
                }
                parts.finish()
            }
            if (written != area.size || !digest.hex().equals(area.sha256, ignoreCase = true)) {
                throw SearchAreaException(SearchAreaError.CHECKSUM, "${area.id}: checksum mismatch")
            }
            // The version is in the file name: the old database may still be open while the new one lands.
            val dest = File(dir, fileName(area))
            dest.delete()
            if (!partial.renameTo(dest)) throw IOException("cannot install ${area.id}")
            File(dir, META_FILE).writeText(json.encodeToString(SearchArea.serializer(), area))
            dir.listFiles().orEmpty().filter { it.name != dest.name && it.name != META_FILE }.forEach { it.delete() }
        } catch (e: IOException) {
            throw SearchAreaException(SearchAreaError.NETWORK, e.message ?: "download failed")
        } finally {
            partial.delete()
        }
    }

    fun remove(id: String): Boolean = File(root, id).takeIf { it.isDirectory }?.deleteRecursively() ?: false

    private inner class Parts(private val parts: List<SearchPart>, private val onBytes: (Int) -> Unit) : Enumeration<InputStream> {
        private var index = 0
        private var current: InputStream? = null

        override fun hasMoreElements() = index < parts.size

        override fun nextElement(): InputStream {
            current?.close()
            val part = parts[index++]
            val stream = ResumingInput(part.size) { from ->
                val r = http.newCall(Request.Builder().url(part.url).apply { if (from > 0) header("Range", "bytes=$from-") }.build()).execute()
                if (!r.isSuccessful || (from > 0 && r.code != 206)) {
                    r.close()
                    throw if (r.code in 400..499) java.io.FileNotFoundException("${part.file}: HTTP ${r.code}") else IOException("HTTP ${r.code} for ${part.file}")
                }
                r.body.byteStream()
            }
            return Checked(part, stream, onBytes).also { current = it }
        }

        /** Reads what the unzipper left, so the last part is checked to its last byte. */
        fun finish() {
            val buf = ByteArray(16 * 1024)
            current?.let { while (it.read(buf) >= 0) Unit }
            while (hasMoreElements()) nextElement().let { while (it.read(buf) >= 0) Unit }
        }
    }

    private class Checked(private val part: SearchPart, private val input: InputStream, private val onBytes: (Int) -> Unit) : InputStream() {
        private val digest = MessageDigest.getInstance("SHA-256")
        private var count = 0L
        private var done = false

        override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xff }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (done) return -1
            val n = input.read(b, off, len)
            if (n < 0) {
                done = true
                if (count != part.size || !digest.hex().equals(part.sha256, ignoreCase = true)) {
                    throw SearchAreaException(SearchAreaError.CHECKSUM, "${part.file} is damaged")
                }
                return -1
            }
            count += n
            if (count > part.size) throw SearchAreaException(SearchAreaError.CHECKSUM, "${part.file} is larger than listed")
            digest.update(b, off, n)
            onBytes(n)
            return n
        }

        override fun close() = input.close()
    }

    companion object {
        const val META_FILE = "area.json"
        private fun fileName(a: SearchArea) = "places-${a.version}.db"
        private fun MessageDigest.hex() = digest().joinToString("") { "%02x".format(it) }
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
