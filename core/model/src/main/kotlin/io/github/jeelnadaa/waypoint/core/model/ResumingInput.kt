package io.github.jeelnadaa.waypoint.core.model

import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream

/**
 * A long download that survives a lost connection: when the stream breaks, or ends before [size] bytes, it is opened again
 * at the byte it stopped at. Gives up after [tries] attempts in a row without a single new byte, sooner when nothing ever
 * came, and at once when the file does not exist.
 */
class ResumingInput(
    private val size: Long,
    private val tries: Int = 12,
    private val pause: (attempt: Int) -> Unit = { Thread.sleep(minOf(15_000L, 500L shl it)) },
    /** The stream from this byte on. */
    private val open: (Long) -> InputStream,
) : InputStream() {
    private var input: InputStream? = null
    private var at = 0L
    private var failed = 0

    override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xff }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        while (true) {
            try {
                val stream = input ?: open(at).also { input = it }
                val n = stream.read(b, off, len)
                if (n < 0 && at < size) throw IOException("ended at $at of $size bytes")
                if (n > 0) {
                    at += n
                    failed = 0
                }
                return n
            } catch (e: IOException) {
                close()
                if (e is FileNotFoundException || ++failed >= (if (at == 0L) minOf(tries, FIRST_TRIES) else tries)) throw e
                pause(failed)
            }
        }
    }

    override fun close() {
        try { input?.close() } catch (_: IOException) { }
        input = null
    }

    private companion object {
        const val FIRST_TRIES = 3
    }
}
