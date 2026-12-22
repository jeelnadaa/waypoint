package io.github.jeelnadaa.waypoint.core.map

import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPInputStream

/** Bytes at a position of a file, wherever it lives. */
internal fun interface Bytes {
    fun read(offset: Long, length: Int): ByteArray
}

/** One file cut in pieces (release files are capped at 2 GB), read as if it were whole. Safe from several threads. */
internal class PartBytes(files: List<File>) : Bytes, Closeable {
    private val channels = files.map { RandomAccessFile(it, "r").channel }
    private val starts = channels.runningFold(0L) { at, c -> at + c.size() }

    override fun read(offset: Long, length: Int): ByteArray {
        val out = ByteArray(length)
        var done = 0
        while (done < length) {
            val at = offset + done
            val i = starts.indexOfLast { it <= at }
            if (i !in channels.indices) throw IOException("read past the end")
            val n = channels[i].read(ByteBuffer.wrap(out, done, minOf((length - done).toLong(), starts[i + 1] - at).toInt()), at - starts[i])
            if (n <= 0) throw IOException("read past the end")
            done += n
        }
        return out
    }

    override fun close() = channels.forEach { it.close() }
}

/** Reads map tiles from a PMTiles file, version 3 (docs.protomaps.com/pmtiles): one file, any tile in a few short reads. */
internal class PmTiles(private val bytes: Bytes) {
    private class Directory(val ids: LongArray, val runs: IntArray, val lengths: IntArray, val offsets: LongArray)

    val minZoom: Int
    val maxZoom: Int
    private val leaves: Long
    private val data: Long
    private val zipped: Boolean
    private val zippedTiles: Boolean
    private val root: Directory
    private val cache = object : LinkedHashMap<Long, Directory>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Directory>?) = size > 32
    }

    init {
        val h = ByteBuffer.wrap(bytes.read(0, HEADER)).order(ByteOrder.LITTLE_ENDIAN)
        if (String(h.array(), 0, 7, Charsets.US_ASCII) != "PMTiles" || h.get(7).toInt() != 3) throw IOException("not a PMTiles 3 file")
        leaves = h.getLong(40)
        data = h.getLong(56)
        zipped = isZipped(h.get(97))
        zippedTiles = isZipped(h.get(98))
        minZoom = h.get(100).toInt()
        maxZoom = h.get(101).toInt()
        root = directory(h.getLong(8), h.getLong(16).toInt())
    }

    private fun isZipped(compression: Byte): Boolean = when (compression.toInt()) {
        1 -> false
        2 -> true
        else -> throw IOException("unknown compression $compression")
    }

    /** The tile, unzipped; null when the file has none there. */
    fun tile(z: Int, x: Int, y: Int): ByteArray? {
        if (z !in minZoom..maxZoom) return null
        val id = tileId(z, x, y)
        var dir = root
        repeat(MAX_DEPTH) {
            val i = dir.ids.binarySearch(id).let { if (it >= 0) it else -it - 2 }
            if (i < 0) return null
            if (dir.runs[i] > 0) {
                if (id - dir.ids[i] >= dir.runs[i]) return null
                val raw = bytes.read(data + dir.offsets[i], dir.lengths[i])
                return if (zippedTiles) unzip(raw) else raw
            }
            val at = leaves + dir.offsets[i]
            val length = dir.lengths[i]
            dir = synchronized(cache) { cache[at] } ?: directory(at, length).also { synchronized(cache) { cache[at] = it } }
        }
        throw IOException("directories nested too deep")
    }

    private fun directory(offset: Long, length: Int): Directory {
        val raw = bytes.read(offset, length).let { if (zipped) unzip(it) else it }
        var at = 0
        fun varint(): Long {
            var v = 0L
            var shift = 0
            while (true) {
                val b = raw[at++].toLong()
                v = v or ((b and 0x7f) shl shift)
                if (b >= 0) return v
                shift += 7
            }
        }
        val n = varint().toInt()
        var id = 0L
        val ids = LongArray(n) { id += varint(); id }
        val runs = IntArray(n) { varint().toInt() }
        val lengths = IntArray(n) { varint().toInt() }
        val offsets = LongArray(n)
        // 0 = right behind the one before.
        for (i in 0 until n) offsets[i] = varint().let { if (it == 0L && i > 0) offsets[i - 1] + lengths[i - 1] else it - 1 }
        return Directory(ids, runs, lengths, offsets)
    }

    companion object {
        private const val HEADER = 127
        private const val MAX_DEPTH = 4

        private fun unzip(b: ByteArray): ByteArray = GZIPInputStream(ByteArrayInputStream(b)).use { it.readBytes() }

        /** Tiles are numbered zoom by zoom, along a Hilbert curve. */
        fun tileId(z: Int, x: Int, y: Int): Long {
            var id = ((1L shl (2 * z)) - 1) / 3
            var tx = x
            var ty = y
            var s = (1 shl z) / 2
            while (s > 0) {
                val rx = if (tx and s > 0) 1 else 0
                val ry = if (ty and s > 0) 1 else 0
                id += s.toLong() * s * ((3 * rx) xor ry)
                if (ry == 0) {
                    if (rx == 1) {
                        tx = s - 1 - (tx and (s - 1))
                        ty = s - 1 - (ty and (s - 1))
                    }
                    val t = tx
                    tx = ty
                    ty = t
                }
                tx = tx and (s - 1)
                ty = ty and (s - 1)
                s /= 2
            }
            return id
        }
    }
}
