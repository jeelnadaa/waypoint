package io.github.jeelnadaa.waypoint.feature.game

import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import kotlin.math.floor

/** ~20 m grid cells for "explored ground" (SPEC.md Phase 2b). */
object Cells {
    const val SIZE_DEG = 0.0002 // ~22 m of latitude

    fun id(p: GeoPoint): Long {
        val lat = floor((p.lat + 90.0) / SIZE_DEG).toLong()
        val lon = floor((p.lon + 180.0) / SIZE_DEG).toLong()
        return (lat shl 32) or lon
    }

    fun center(id: Long): GeoPoint {
        val lat = (id ushr 32) * SIZE_DEG - 90.0 + SIZE_DEG / 2
        val lon = (id and 0xFFFFFFFFL) * SIZE_DEG - 180.0 + SIZE_DEG / 2
        return GeoPoint(lat.coerceIn(-90.0, 90.0), lon.coerceIn(-180.0, 180.0))
    }
}

/**
 * Explored cells, kept in memory and appended to a small binary file (8 bytes per cell).
 * 10,000 km of driving is roughly 450,000 cells = 3.6 MB.
 */
class ExploredCells(private val file: File?) {
    private val cells = HashSet<Long>()
    private val pending = ArrayList<Long>()

    init {
        if (file != null && file.isFile) {
            DataInputStream(file.inputStream().buffered()).use { input ->
                repeat((file.length() / 8).toInt()) { cells += input.readLong() }
            }
        }
    }

    val size: Int get() = cells.size

    /** Marks the cell under [p] explored; true if it was new. */
    fun visit(p: GeoPoint): Boolean {
        val id = Cells.id(p)
        if (!cells.add(id)) return false
        pending += id
        return true
    }

    operator fun contains(p: GeoPoint) = Cells.id(p) in cells

    /** Cell centres inside a box, for drawing the explored trail. */
    fun within(south: Double, west: Double, north: Double, east: Double, limit: Int = 20_000): List<GeoPoint> {
        val out = ArrayList<GeoPoint>()
        for (id in cells) {
            val c = Cells.center(id)
            if (c.lat in south..north && c.lon in west..east) {
                out += c
                if (out.size >= limit) break
            }
        }
        return out
    }

    /** Appends newly visited cells to the file. */
    fun flush() {
        if (file == null || pending.isEmpty()) return
        file.parentFile?.mkdirs()
        DataOutputStream(java.io.FileOutputStream(file, true).buffered()).use { out -> pending.forEach(out::writeLong) }
        pending.clear()
    }
}
