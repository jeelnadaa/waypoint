package io.github.jeelnadaa.waypoint.core.model

import java.io.File
import java.io.FileOutputStream
import java.io.InputStream

/**
 * A download of [size] bytes that is kept in [file] while it is read: after the app was closed or stopped, what had
 * arrived is read from there and only the rest is fetched. Whoever reads it checks the content, and deletes [file] when
 * it is wrong or no longer needed.
 */
class KeptInput(
    private val file: File,
    size: Long,
    pause: ((attempt: Int) -> Unit)? = null,
    /** The stream from this byte on. */
    open: (Long) -> InputStream,
) : InputStream() {
    private val here = file.length().let { if (it > size) 0L.also { file.delete() } else it }
    private val missing = size - here
    private var kept: InputStream? = if (here > 0) file.inputStream() else null
    private val rest = if (pause == null) ResumingInput(missing) { open(here + it) } else ResumingInput(missing, pause = pause) { open(here + it) }
    private var out: FileOutputStream? = null

    override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xff }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        kept?.let {
            val n = it.read(b, off, len)
            if (n >= 0) return n
            it.close()
            kept = null
        }
        if (missing == 0L) return -1
        val n = rest.read(b, off, len)
        if (n > 0) (out ?: FileOutputStream(file, true).also { out = it }).write(b, off, n)
        return n
    }

    override fun close() {
        kept?.close()
        rest.close()
        out?.close()
    }

    companion object {
        /** Where the part [name] of a download into [dir] is kept. */
        fun file(dir: File, name: String) = File(dir, PREFIX + name)

        /** Forgets kept parts in [dir], but for those called [names]. */
        fun forget(dir: File, names: Collection<String> = emptyList()) {
            dir.listFiles().orEmpty().filter { it.name.startsWith(PREFIX) && it.name.removePrefix(PREFIX) !in names }.forEach { it.delete() }
        }

        private const val PREFIX = ".kept-"
    }
}
