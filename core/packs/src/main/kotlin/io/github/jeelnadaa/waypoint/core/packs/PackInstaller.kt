package io.github.jeelnadaa.waypoint.core.packs

import io.github.jeelnadaa.waypoint.core.themes.ThemeManifest
import io.github.jeelnadaa.waypoint.core.themes.ThemeValidator
import io.github.jeelnadaa.waypoint.core.voice.VoiceManifest
import io.github.jeelnadaa.waypoint.core.voice.VoiceValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import kotlin.coroutines.coroutineContext

/**
 * Downloads, verifies and installs packs into [root]/<themes|voices>/<id>. A pack is used only after its size and
 * SHA-256 match the catalog, its zip stays inside its folder, and it passes the same validation as built-in packs.
 * Installing swaps the folder in at the end, so the app never sees a half-installed pack.
 */
class PackInstaller(private val http: OkHttpClient, private val root: File, private val appVersion: Int) {

    fun dir(kind: PackKind): File = File(root, kind.folder)

    /** Installed downloaded packs: key ("voices/outlaw") -> version. */
    fun installed(): Map<String, Int> = PackKind.entries.flatMap { kind ->
        dir(kind).listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith(".") }.mapNotNull { d ->
            File(d, VERSION_FILE).takeIf { it.isFile }?.readText()?.trim()?.toIntOrNull()?.let { "${kind.folder}/${d.name}" to it }
        }
    }.toMap()

    suspend fun install(info: PackInfo, onProgress: (Float) -> Unit = {}) = withContext(Dispatchers.IO) {
        if (info.minApp > appVersion) throw PackException(PackError.TOO_NEW, "${info.id} needs app ${info.minApp}")
        if (info.size > MAX_DOWNLOAD) throw PackException(PackError.INVALID, "${info.id} is too large")
        val tmp = File(root, ".tmp").apply { mkdirs() }
        val zip = File(tmp, "${info.kind.folder}-${info.id}.zip")
        val parent = dir(info.kind).apply { mkdirs() }
        val partial = File(parent, ".${info.id}.partial")
        try {
            download(info, zip, onProgress)
            partial.deleteRecursively()
            unzip(zip, partial, maxBytes = info.size * 20 + 1_000_000)
            validate(info, partial)
            if (info.kind == PackKind.THEME) localize(partial, File(parent, info.id))
            File(partial, VERSION_FILE).writeText(info.version.toString())
            val final = File(parent, info.id)
            val old = File(parent, ".${info.id}.old")
            old.deleteRecursively()
            if (final.exists() && !final.renameTo(old)) throw PackException(PackError.INVALID, "cannot replace ${info.id}")
            if (!partial.renameTo(final)) {
                old.renameTo(final)
                throw PackException(PackError.INVALID, "cannot install ${info.id}")
            }
            old.deleteRecursively()
        } finally {
            zip.delete()
            partial.deleteRecursively()
        }
    }

    /** Styles name their own files "wp-pack://sprite"; on the phone that is the folder the pack ends up in. */
    private fun localize(dir: File, home: File) = dir.listFiles().orEmpty().filter { it.extension == "json" && it.name.startsWith("style") }.forEach { f ->
        f.writeText(f.readText().replace("wp-pack://", "file://${home.absolutePath}/"))
    }

    fun remove(kind: PackKind, id: String): Boolean = File(dir(kind), id).takeIf { it.isDirectory }?.deleteRecursively() ?: false

    private suspend fun download(info: PackInfo, dest: File, onProgress: (Float) -> Unit) {
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            http.newCall(Request.Builder().url(info.url).build()).execute().use { r ->
                if (!r.isSuccessful) throw PackException(PackError.NETWORK, "HTTP ${r.code}")
                r.body.byteStream().use { input ->
                    dest.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > info.size) throw PackException(PackError.CHECKSUM, "${info.id}: larger than listed")
                            digest.update(buf, 0, n)
                            out.write(buf, 0, n)
                            onProgress(total.toFloat() / info.size)
                        }
                        if (total != info.size) throw PackException(PackError.CHECKSUM, "${info.id}: size $total != ${info.size}")
                    }
                }
            }
        } catch (e: java.io.IOException) {
            throw PackException(PackError.NETWORK, e.message ?: "download failed")
        }
        val hex = digest.digest().joinToString("") { "%02x".format(it) }
        if (!hex.equals(info.sha256, ignoreCase = true)) throw PackException(PackError.CHECKSUM, "${info.id}: checksum mismatch")
    }

    /** Extracts [zip] into [dest]; refuses entries that would land outside it, and zip bombs. */
    internal fun unzip(zip: File, dest: File, maxBytes: Long) {
        dest.mkdirs()
        val base = dest.canonicalFile
        var written = 0L
        var entries = 0
        ZipInputStream(zip.inputStream().buffered()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (++entries > MAX_ENTRIES) throw PackException(PackError.INVALID, "too many files")
                val name = e.name
                if (name.startsWith("/") || name.contains('\\') || name.split('/').any { it == ".." }) {
                    throw PackException(PackError.INVALID, "unsafe path '$name'")
                }
                val out = File(base, name).canonicalFile
                if (!out.path.startsWith(base.path + File.separator)) throw PackException(PackError.INVALID, "unsafe path '$name'")
                if (e.isDirectory) { out.mkdirs(); continue }
                out.parentFile?.mkdirs()
                out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = z.read(buf)
                        if (n < 0) break
                        written += n
                        if (written > maxBytes) throw PackException(PackError.INVALID, "pack expands too much")
                        o.write(buf, 0, n)
                    }
                }
            }
        }
    }

    private fun validate(info: PackInfo, dir: File) {
        val errors = try {
            when (info.kind) {
                PackKind.THEME -> {
                    val m = ThemeManifest.parse(File(dir, "theme.json").readText())
                    ThemeValidator.validate(m, info.id, { File(dir, it).isFile }, appVersion)
                }
                PackKind.VOICE -> {
                    val m = VoiceManifest.parse(File(dir, "voice.json").readText())
                    VoiceValidator.validate(m, info.id) { File(dir, it).isFile } +
                        (if (File(dir, "SOURCE.md").isFile) emptyList() else listOf("missing SOURCE.md"))
                }
            }
        } catch (e: Exception) {
            listOf(e.message ?: "unreadable manifest")
        }
        if (errors.isNotEmpty()) throw PackException(PackError.INVALID, "${info.id}: ${errors.take(3).joinToString("; ")}")
    }

    companion object {
        const val VERSION_FILE = ".pack-version"
        const val MAX_DOWNLOAD = 200L * 1024 * 1024
        const val MAX_ENTRIES = 5_000
    }
}
