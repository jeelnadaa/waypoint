package io.github.jeelnadaa.waypoint.core.search

import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Place
import java.io.File
import java.io.RandomAccessFile
import java.text.Normalizer
import kotlin.math.min

/**
 * Fast, zero-RAM-bloat offline place search index (`WPSI1` format).
 *
 * File layout (UTF-8):
 *   Line 1: `WPSI1`
 *   Index lines: `<prefix2>\t<byteOffset>\t<byteLength>` (byteOffset from start of file)
 *   Sentinel line: `---`
 *   Sorted data lines: `<name>\t<subtitle>\t<category>\t<lat>\t<lon>\t<rank>`
 *
 * Searching jumps straight to the 2-char prefix bucket with [RandomAccessFile], so even a
 * 500k-place country index answers queries in milliseconds with minimal memory.
 */
class OfflinePlaceIndex(private val file: File, private val areaId: String) {
    private val offsets: Map<String, Pair<Long, Int>> by lazy { readHeader() }
    private val valid: Boolean by lazy { file.isFile && offsets.isNotEmpty() }

    private fun readHeader(): Map<String, Pair<Long, Int>> {
        if (!file.isFile) return emptyMap()
        return runCatching {
            val map = LinkedHashMap<String, Pair<Long, Int>>()
            RandomAccessFile(file, "r").use { raf ->
                val magic = raf.readLine() ?: return emptyMap()
                if (magic != MAGIC) return emptyMap()
                while (true) {
                    val line = raf.readLine() ?: break
                    if (line == SEPARATOR) break
                    val parts = line.split('\t')
                    if (parts.size == 3) {
                        val off = parts[1].toLongOrNull() ?: continue
                        val len = parts[2].toIntOrNull() ?: continue
                        if (off >= 0 && len > 0) map[parts[0]] = off to len
                    }
                }
            }
            map
        }.getOrDefault(emptyMap())
    }

    fun search(query: String, near: GeoPoint?, limit: Int = 8): List<Place> {
        if (!valid || limit <= 0) return emptyList()
        val normQuery = normalize(query)
        if (normQuery.length < 2) return emptyList()
        val tokens = normQuery.split(' ').filter { it.isNotBlank() }
        if (tokens.isEmpty()) return emptyList()

        val prefix = tokens.first().take(2)
        val range = offsets[prefix] ?: return emptyList()
        val chunk = ByteArray(range.second)
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(range.first)
            raf.readFully(chunk)
        }
        val text = String(chunk, Charsets.UTF_8)
        val scored = ArrayList<Pair<Double, Place>>(min(limit * 4, 64))
        var scanned = 0
        for (line in text.lineSequence()) {
            if (++scanned > MAX_SCAN_LINES) break
            if (line.isBlank()) continue
            val cols = line.split('\t')
            if (cols.size < 6) continue
            val name = cols[0]
            val subtitle = cols[1]
            val category = cols[2]
            val lat = cols[3].toDoubleOrNull() ?: continue
            val lon = cols[4].toDoubleOrNull() ?: continue
            val rank = cols[5].toIntOrNull() ?: 50

            val normName = normalize(name)
            val normCat = normalize(category)
            val normHaystack = "$normName $normCat ${normalize(subtitle)}"
            val matches = when {
                normName.startsWith(normQuery) -> 0.0
                tokens.size == 1 && normCat.startsWith(tokens.first()) -> 12.0
                tokens.all { normHaystack.contains(it) } -> 20.0
                else -> continue
            }
            val pt = GeoPoint(lat, lon)
            val distBonus = if (near != null) min(Geo.distance(near, pt) / 10_000.0, 40.0) else 0.0
            val score = matches + rank * 0.5 + distBonus + (normName.length - normQuery.length).coerceAtLeast(0) * 0.1
            scored += score to Place(
                id = "offline:$areaId:$lat,$lon:$name",
                name = name,
                point = pt,
                subtitle = subtitle,
                category = category,
            )
        }
        return scored.sortedBy { it.first }.take(limit).map { it.second }
    }

    companion object {
        const val MAGIC = "WPSI1"
        const val SEPARATOR = "---"
        const val MAX_SCAN_LINES = 8_000

        private val NON_ALNUM = Regex("[^a-z0-9 ]+")
        private val SPACES = Regex("\\s+")

        /** Lowercases, strips diacritics, replaces punctuation with spaces, and collapses whitespace. */
        fun normalize(s: String): String {
            val nfd = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
            val ascii = buildString(nfd.length) {
                for (ch in nfd) {
                    val t = Character.getType(ch)
                    if (t != Character.NON_SPACING_MARK.toInt()) append(ch)
                }
            }
            return SPACES.replace(NON_ALNUM.replace(ascii, " "), " ").trim()
        }

        /** Builds a valid WPSI1 file (used by tests and tooling verification). */
        fun write(dest: File, rows: List<Row>) {
            dest.parentFile?.mkdirs()
            val sorted = rows.map { it to normalize(it.name) }
                .filter { it.second.length >= 2 }
                .sortedBy { it.second }
            val groups = sorted.groupBy { it.second.take(2) }.toSortedMap()

            val bodies = LinkedHashMap<String, ByteArray>()
            groups.forEach { (prefix, items) ->
                val sb = StringBuilder()
                items.forEach { (r, _) ->
                    sb.append(clean(r.name)).append('\t')
                        .append(clean(r.subtitle)).append('\t')
                        .append(clean(r.category)).append('\t')
                        .append(r.lat).append('\t')
                        .append(r.lon).append('\t')
                        .append(r.rank).append('\n')
                }
                bodies[prefix] = sb.toString().toByteArray(Charsets.UTF_8)
            }

            // Compute header size iteratively until byte offsets stabilize.
            var headerBytes = ByteArray(0)
            repeat(4) {
                var offset = headerBytes.size.toLong()
                val sb = StringBuilder(MAGIC).append('\n')
                bodies.forEach { (prefix, bytes) ->
                    sb.append(prefix).append('\t').append(offset).append('\t').append(bytes.size).append('\n')
                    offset += bytes.size
                }
                sb.append(SEPARATOR).append('\n')
                val next = sb.toString().toByteArray(Charsets.UTF_8)
                if (next.size == headerBytes.size) {
                    headerBytes = next
                    return@repeat
                }
                headerBytes = next
            }
            dest.outputStream().buffered().use { out ->
                out.write(headerBytes)
                bodies.values.forEach { out.write(it) }
            }
        }

        private fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim()
    }

    data class Row(
        val name: String,
        val subtitle: String,
        val category: String,
        val lat: Double,
        val lon: Double,
        val rank: Int = 20,
    )
}
