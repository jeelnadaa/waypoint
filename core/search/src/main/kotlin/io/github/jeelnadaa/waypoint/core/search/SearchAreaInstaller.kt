package io.github.jeelnadaa.waypoint.core.search

import io.github.jeelnadaa.waypoint.core.model.KeptInput
import io.github.jeelnadaa.waypoint.core.model.ResumingInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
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
 * Downloads the parts one after another, checks each part's size and SHA-256 while streaming, unpacks on the fly and
 * swaps the database in only when the whole of it matches the catalog. With room to spare the parts are kept until the
 * end, so an interrupted download carries on.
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
        KeptInput.forget(dir, area.parts.map { it.file })
        if (dir.usableSpace < area.size + MARGIN) {
            throw SearchAreaException(SearchAreaError.NO_SPACE, "needs ${area.size / 1_000_000} MB free")
        }
        val keep = dir.usableSpace > area.size + area.downloadSize + MARGIN
        val partial = File(dir, ".partial")
        val total = area.downloadSize.coerceAtLeast(1).toFloat()
        var downloaded = 0L
        var damaged = false
        val parts = Parts(area.parts, dir.takeIf { keep }) { n -> downloaded += n; onProgress(downloaded / total) }
        try {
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
        } catch (e: SearchAreaException) {
            damaged = e.error == SearchAreaError.CHECKSUM
            throw e
        } catch (e: java.util.zip.ZipException) {
            damaged = true
            throw SearchAreaException(SearchAreaError.CHECKSUM, "${area.id} is damaged")
        } catch (e: IOException) {
            throw SearchAreaException(SearchAreaError.NETWORK, e.message ?: "download failed")
        } finally {
            parts.close()
            partial.delete()
            // Not what was published: starting over helps, carrying on never would.
            if (damaged) KeptInput.forget(dir)
        }
    }

    fun remove(id: String): Boolean = File(root, id).takeIf { it.isDirectory }?.deleteRecursively() ?: false

    private inner class Parts(private val parts: List<SearchPart>, private val keepIn: File?, private val onBytes: (Int) -> Unit) : Enumeration<InputStream> {
        private var index = 0
        private var current: InputStream? = null

        override fun hasMoreElements() = index < parts.size

        override fun nextElement(): InputStream {
            current?.close()
            val part = parts[index++]
            val open = { from: Long ->
                val r = http.newCall(Request.Builder().url(part.url).apply { if (from > 0) header("Range", "bytes=$from-") }.build()).execute()
                if (!r.isSuccessful || (from > 0 && r.code != 206)) {
                    r.close()
                    throw if (r.code in 400..499) java.io.FileNotFoundException("${part.file}: HTTP ${r.code}") else IOException("HTTP ${r.code} for ${part.file}")
                }
                r.body.byteStream()
            }
            val stream = if (keepIn == null) ResumingInput(part.size, open = open) else KeptInput(KeptInput.file(keepIn, part.file), part.size, open = open)
            return Checked(part, stream, onBytes).also { current = it }
        }

        fun close() {
            try { current?.close() } catch (_: IOException) { }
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
        private const val MARGIN = 100L * 1024 * 1024
        private fun fileName(a: SearchArea) = "places-${a.version}.db"
        private fun MessageDigest.hex() = digest().joinToString("") { "%02x".format(it) }
    }
}

/** Keeps the list of regions and runs downloads. Without internet the list is what is on the phone. */
class SearchAreaManager(
    private val catalog: SearchAreaCatalog,
    private val installer: SearchAreaInstaller,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(reload(SearchAreasState()))
    val state: StateFlow<SearchAreasState> = _state
    private val jobs = java.util.concurrent.ConcurrentHashMap<String, Job>()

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

    /** Asks for the list again. What is on the phone says nothing about what is new: that takes the list. */
    fun refresh(): Job = scope.launch {
        _state.update { it.copy(loading = true, catalogError = null) }
        runCatching { catalog.fetch() }
            .onSuccess { list -> _state.update { reload(it, list).copy(loading = false) } }
            .onFailure { e ->
                val err = (e as? SearchAreaException)?.error ?: SearchAreaError.NETWORK
                _state.update { it.copy(loading = false, catalogError = err) }
            }
    }

    fun install(area: SearchArea): Job = jobs[area.id]?.takeIf { it.isActive } ?: scope.launch(start = CoroutineStart.LAZY) {
        updateEntry(area.id) { it.copy(progress = 0f, error = null) }
        val e = runCatching { installNewest(area) }.exceptionOrNull()
        val error = e?.takeUnless { it is kotlin.coroutines.cancellation.CancellationException }?.let { (it as? SearchAreaException)?.error ?: SearchAreaError.NETWORK }
        // Off the list first: whoever sees the result and asks again gets a new download, not this one that is over.
        jobs.remove(area.id, coroutineContext.job)
        _state.update { s -> reload(s).let { r -> r.copy(entries = r.entries.map { if (it.area.id == area.id) it.copy(progress = null, error = error) else it }) } }
    }.also { jobs[area.id] = it; it.start() }

    /** A release keeps only its newest files, so an older list leads nowhere: then the list is asked for again. */
    private suspend fun installNewest(area: SearchArea) {
        val onProgress = { p: Float -> updateEntry(area.id) { it.copy(progress = p.coerceIn(0f, 1f)) } }
        try {
            installer.install(area, onProgress)
        } catch (e: SearchAreaException) {
            if (e.error != SearchAreaError.NETWORK && e.error != SearchAreaError.CHECKSUM) throw e
            val list = runCatching { catalog.fetch() }.getOrNull() ?: throw e
            _state.update { reload(it, list) }
            installer.install(list.firstOrNull { it.id == area.id && it.sha256 != area.sha256 } ?: throw e, onProgress)
        }
    }

    /** Stops a download; what has arrived is used the next time. */
    fun stop(id: String) { jobs[id]?.cancel() }

    fun remove(id: String) {
        installer.remove(id)
        _state.update { reload(it) }
    }

    private fun updateEntry(id: String, fn: (SearchAreaEntry) -> SearchAreaEntry) {
        _state.update { s -> s.copy(entries = s.entries.map { if (it.area.id == id) fn(it) else it }) }
    }
}
