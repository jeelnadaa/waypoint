package io.github.jeelnadaa.waypoint.core.routing

import io.github.jeelnadaa.waypoint.core.model.KeptInput
import io.github.jeelnadaa.waypoint.core.model.ResumingInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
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

/** A region downloaded to the phone: [tiles] is the tile extract the on-device engine opens. */
@Serializable
data class InstalledArea(val area: RoutingArea, val tilesPath: String)

/**
 * Downloads a region's tile parts, checks every part's SHA-256 while streaming, unpacks them on the fly (with room to
 * spare the parts are kept until the end, so an interrupted download carries on) and checks the unpacked tiles.tar's size and SHA-256 before it replaces the old one.
 * Layout: [root]/<id>/tiles.tar + area.json.
 */
class RoutingAreaInstaller(private val http: OkHttpClient, private val root: File) {
    private val json = Json { ignoreUnknownKeys = true }

    fun installed(): List<InstalledArea> = root.listFiles().orEmpty()
        .filter { it.isDirectory && !it.name.startsWith(".") }
        .mapNotNull { dir ->
            val tiles = File(dir, TILES)
            val meta = File(dir, META)
            if (!tiles.isFile || !meta.isFile) return@mapNotNull null
            runCatching { InstalledArea(json.decodeFromString(RoutingArea.serializer(), meta.readText()), tiles.absolutePath) }.getOrNull()
        }

    suspend fun install(area: RoutingArea, onProgress: (Float) -> Unit = {}) = withContext(Dispatchers.IO) {
        root.mkdirs()
        val dir = File(root, area.id).apply { mkdirs() }
        KeptInput.forget(dir, area.parts.map { it.file })
        // Room for the unpacked tiles plus a margin.
        if (root.usableSpace < area.tarSize + MARGIN) {
            throw RoutingAreaException(AreaError.NO_SPACE, "needs ${area.tarSize / 1_000_000} MB free")
        }
        val keep = root.usableSpace > area.tarSize + area.downloadSize + MARGIN
        val partial = File(dir, ".$TILES.partial")
        val total = area.downloadSize.toFloat()
        var downloaded = 0L
        var damaged = false
        val parts = VerifiedParts(area.parts, dir.takeIf { keep }) { n -> downloaded += n; onProgress(downloaded / total) }
        try {
            val tarDigest = MessageDigest.getInstance("SHA-256")
            var written = 0L
            GZIPInputStream(SequenceInputStream(parts), 64 * 1024).use { gz ->
                partial.outputStream().buffered(256 * 1024).use { out ->
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = gz.read(buf)
                        if (n < 0) break
                        written += n
                        if (written > area.tarSize) throw RoutingAreaException(AreaError.CHECKSUM, "tiles larger than listed")
                        tarDigest.update(buf, 0, n)
                        out.write(buf, 0, n)
                    }
                }
                parts.drain() // verify the last part's tail (gzip trailer) as well
            }
            val hex = tarDigest.digest().joinToString("") { "%02x".format(it) }
            if (written != area.tarSize || !hex.equals(area.tarSha256, ignoreCase = true)) {
                throw RoutingAreaException(AreaError.CHECKSUM, "${area.id}: tiles do not match the catalog")
            }
            val tiles = File(dir, TILES)
            // POSIX rename overwrites atomically without deleting the old extract first; fall back if needed.
            if (!partial.renameTo(tiles)) {
                if (tiles.exists()) tiles.delete()
                if (!partial.renameTo(tiles)) throw IOException("cannot install ${area.id}")
            }
            File(dir, META).writeText(json.encodeToString(RoutingArea.serializer(), area))
            KeptInput.forget(dir)
        } catch (e: RoutingAreaException) {
            damaged = e.error == AreaError.CHECKSUM
            throw e
        } catch (e: java.util.zip.ZipException) {
            damaged = true
            throw RoutingAreaException(AreaError.CHECKSUM, "${area.id} is damaged")
        } catch (e: IOException) {
            throw RoutingAreaException(AreaError.NETWORK, e.message ?: "download failed")
        } finally {
            parts.close()
            partial.delete()
            // Not what was published: starting over helps, carrying on never would.
            if (damaged) KeptInput.forget(dir)
        }
    }

    fun remove(id: String): Boolean = File(root, id).takeIf { it.isDirectory }?.deleteRecursively() ?: false

    /** Streams the parts one after another, failing as soon as a part's size or SHA-256 is wrong. */
    private inner class VerifiedParts(private val parts: List<TilePart>, private val keepIn: File?, private val onBytes: (Int) -> Unit) : Enumeration<InputStream> {
        private var index = 0
        private var current: InputStream? = null

        override fun hasMoreElements() = index < parts.size

        override fun nextElement(): InputStream {
            current?.close()
            val part = parts[index++]
            val open = { from: Long ->
                val r = http.newCall(Request.Builder().url(part.url).apply { if (from > 0) header("Range", "bytes=$from-") }.build()).execute()
                if (!r.isSuccessful || (from > 0 && r.code != 206)) { r.close(); throw if (r.code in 400..499) java.io.FileNotFoundException("${part.file}: HTTP ${r.code}") else IOException("HTTP ${r.code} for ${part.file}") }
                r.body.byteStream()
            }
            val stream = if (keepIn == null) ResumingInput(part.size, open = open) else KeptInput(KeptInput.file(keepIn, part.file), part.size, open = open)
            return PartStream(part, stream, onBytes).also { current = it }
        }

        fun drain() {
            val buf = ByteArray(64 * 1024)
            current?.let { while (it.read(buf) >= 0) Unit }
            while (hasMoreElements()) nextElement().let { while (it.read(buf) >= 0) Unit }
            close()
        }

        fun close() {
            try { current?.close() } catch (_: Exception) { }
            current = null
        }
    }

    private class PartStream(private val part: TilePart, private val input: InputStream, private val onBytes: (Int) -> Unit) : InputStream() {
        private val digest = MessageDigest.getInstance("SHA-256")
        private var count = 0L
        private var done = false

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (done) return -1
            val n = input.read(b, off, len)
            if (n < 0) {
                done = true
                val hex = digest.digest().joinToString("") { "%02x".format(it) }
                if (count != part.size || !hex.equals(part.sha256, ignoreCase = true)) {
                    throw RoutingAreaException(AreaError.CHECKSUM, "${part.file} is damaged")
                }
                return -1
            }
            count += n
            if (count > part.size) throw RoutingAreaException(AreaError.CHECKSUM, "${part.file} is larger than listed")
            digest.update(b, off, n)
            onBytes(n)
            return n
        }

        override fun close() = input.close()
    }

    companion object {
        const val TILES = "tiles.tar"
        const val META = "area.json"
        private const val MARGIN = 200L * 1024 * 1024
    }
}
