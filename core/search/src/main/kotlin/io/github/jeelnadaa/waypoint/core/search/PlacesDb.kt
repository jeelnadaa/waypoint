package io.github.jeelnadaa.waypoint.core.search

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READONLY
import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Place
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.text.Normalizer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.sin

/** A box on the map. */
data class GeoBox(val south: Double, val west: Double, val north: Double, val east: Double)

/** A place with how prominent it is (0..100), for ranking and for deciding what a crowded map shows. */
data class RankedPlace(val place: Place, val rank: Int)

/**
 * Offline places of one region (tools/places/build_places.py, SPEC.md §7.3): every shop, street and locality.
 *
 * A row's id begins with the quadkey of its zoom-16 tile, so any map tile is one range of ids. Searches start in the
 * tiles around the user and widen only until there are enough hits: milliseconds even in a country of millions.
 * Not thread-safe: use from one thread at a time ([HybridSearch] does).
 */
class PlacesDb(file: File) : AutoCloseable {
    private val db: SQLiteConnection = BundledSQLiteDriver().open(file.absolutePath, SQLITE_OPEN_READONLY)
    private val icons: List<String>

    init {
        val meta = HashMap<String, String>()
        db.prepare("select key, value from meta").use { s -> while (s.step()) meta[s.getText(0)] = s.getText(1) }
        require(meta["schema"]?.toIntOrNull() == FORMAT) { "places format ${meta["schema"]}" }
        icons = Json.parseToJsonElement(meta.getValue("icons")).jsonArray.map { it.jsonPrimitive.content }
    }

    /** Best matches for what the user typed: any words of the name in any order, category words, or an area. */
    fun search(query: String, near: GeoPoint?, limit: Int = 12): List<RankedPlace> {
        val words = words(query)
        if (words.isEmpty() || words.joinToString("").length < 2) return emptyList()
        // "karims" also means "Karim's", which the index holds as the word "karim".
        val match = words.joinToString(" AND ") { w -> if (w.length >= 4 && w.endsWith("s")) "(\"$w\"* OR \"${w.dropLast(1)}\")" else "\"$w\"*" }
        val found = LinkedHashMap<Long, RankedPlace>()
        // Well-known places first, from the whole country: the Taj Mahal is not lost behind a tea stall next door.
        db.prepare("select $COLUMNS from (select rowid id from top where top match ? order by rowid limit 400) h join prominent t on t.id = h.id join place p on p.id = t.place $JOINS").use { s ->
            s.bindText(1, match)
            while (s.step()) found[s.getLong(0)] = read(s)
        }
        val famous = found.size
        val sql = "select $COLUMNS from (select rowid id from search where search match ? and rowid between ? and ? limit ?) h " +
            "join place p on p.id = h.id $JOINS"
        for (zoom in if (near != null) intArrayOf(13, 11, 9, 6, 0) else intArrayOf(0)) {
            db.prepare(sql).use { s ->
                for (r in rangesAround(near, zoom)) {
                    s.reset()
                    s.bindText(1, match)
                    s.bindLong(2, r.first)
                    s.bindLong(3, r.last)
                    s.bindLong(4, if (zoom >= 9) 300 else 1500)
                    while (s.step()) found[s.getLong(0)] = read(s)
                }
            }
            if (found.size - famous >= limit * 3) break
        }
        val q = words.joinToString(" ")
        return found.values.sortedByDescending { score(it, q, near) }.take(limit)
    }

    /** Nearest places with one of these [badges] ("fuel", "charging-station"): widening rings around [near]. */
    fun nearby(badges: Set<String>, near: GeoPoint, limit: Int = 30): List<RankedPlace> {
        val numbers = badges.map { icons.indexOf(it) }.filter { it >= 0 }
        if (numbers.isEmpty()) return emptyList()
        var hits = emptyList<RankedPlace>()
        for (zoom in intArrayOf(14, 12, 10, 8)) {
            hits = db.prepare("select $COLUMNS from place p $JOINS where p.id between ? and ? and p.icon in (${numbers.joinToString(",")})").use { s ->
                buildList {
                    for (r in rangesAround(near, zoom)) {
                        s.reset()
                        s.bindLong(1, r.first)
                        s.bindLong(2, r.last)
                        while (s.step()) add(read(s))
                    }
                }
            }
            if (hits.size >= limit) break
        }
        // Near beats famous, but a well-known place a street further still wins over an unknown stall.
        return hits.sortedBy { Geo.distance(near, it.place.point) - it.rank * 6 }.take(limit)
    }

    /** What the map draws in [box] on top of the base map's own places, most important first. */
    fun inView(box: GeoBox, zoom: Double): List<RankedPlace> {
        if (zoom < MAP_ZOOM) return emptyList()
        val perTile = when {
            zoom < 15.5 -> 10
            zoom < 16.5 -> 30
            zoom < 17.5 -> 110
            else -> 500
        }
        val minRank = when {
            zoom < 16 -> 34
            zoom < 17 -> 24
            zoom < 18 -> 12
            else -> 0
        }
        val hidden = AREAS.map { icons.indexOf(it) }.joinToString(",")
        // Rows of a tile are stored most important first, so LIMIT alone picks the right ones.
        val sql = "select $COLUMNS from place p $JOINS where p.id between ? and ? and p.rank >= $minRank and p.osm is null " +
            "and p.icon not in ($hidden) order by p.id limit $perTile"
        return db.prepare(sql).use { s ->
            buildList {
                for (key in tiles(box, zoom = ID_ZOOM, max = 80)) {
                    s.reset()
                    s.bindLong(1, key shl SEQ_BITS)
                    s.bindLong(2, ((key + 1) shl SEQ_BITS) - 1)
                    while (s.step()) read(s).let { if (inBox(it.place.point, box)) add(it) }
                }
            }
        }.sortedByDescending { it.rank }.take(MAX_ON_MAP)
    }

    /** The database's own entry for a place tapped on the map or found online: adds phone, website and address. */
    fun matching(name: String, point: GeoPoint, osm: Long = 0): RankedPlace? {
        val n = normalize(name)
        val box = GeoBox(point.lat - 0.002, point.lon - 0.002, point.lat + 0.002, point.lon + 0.002)
        return db.prepare("select $COLUMNS from place p $JOINS where p.id between ? and ?").use { s ->
            var best: RankedPlace? = null
            var bestDistance = 250.0
            for (key in tiles(box, ID_ZOOM, 9)) {
                s.reset()
                s.bindLong(1, key shl SEQ_BITS)
                s.bindLong(2, ((key + 1) shl SEQ_BITS) - 1)
                while (s.step()) {
                    if (osm != 0L && !s.isNull(10) && s.getLong(10) == osm) return read(s)
                    val m = normalize(s.getText(1))
                    if (m == n || (n.length >= 5 && m.length >= 5 && (m.startsWith("$n ") || n.startsWith("$m ")))) {
                        val p = read(s)
                        val d = Geo.distance(point, p.place.point)
                        if (d < bestDistance) {
                            best = p
                            bestDistance = d
                        }
                    }
                }
            }
            best
        }
    }

    override fun close() = db.close()

    private fun read(s: SQLiteStatement): RankedPlace {
        fun text(i: Int) = if (s.isNull(i)) "" else s.getText(i)
        val addr = text(6)
        val area = text(7).takeUnless { a -> addr.contains(a.substringBefore(','), ignoreCase = true) }.orEmpty()
        return RankedPlace(
            Place(
                id = "wp:${s.getLong(0)}",
                name = s.getText(1),
                point = GeoPoint(s.getLong(4) / 1e6, s.getLong(5) / 1e6),
                subtitle = listOf(addr, area).filter { it.isNotBlank() }.joinToString(", "),
                category = text(3),
                icon = icons.getOrElse(s.getLong(2).toInt()) { "" },
                phone = text(8),
                website = text(9),
                osm = if (s.isNull(10)) 0 else s.getLong(10),
            ),
            rank = s.getLong(11).toInt(),
        )
    }

    companion object {
        const val FORMAT = 1
        const val MAP_ZOOM = 14.5
        const val MAX_ON_MAP = 700
        private const val ID_ZOOM = 16
        private const val SEQ_BITS = 20
        private const val COLUMNS = "p.id, p.name, p.icon, l.text, p.lat, p.lon, p.addr, a.text, p.phone, p.web, p.osm, p.rank"
        private const val JOINS = "left join label l on l.id = p.label left join area a on a.id = p.area"

        /** Badges that stand for areas and streets, which the base map already labels. */
        val AREAS = setOf("city", "town", "village", "locality", "road")

        private val NON_WORD = Regex("[^\\p{L}\\p{N}\\p{Mc}]+")
        private val MARKS = Regex("\\p{Mn}+")
        private val APOSTROPHES = Regex("(?<=\\p{L})['’`](?=s\\b)")

        fun normalize(s: String): String =
            NON_WORD.replace(MARKS.replace(APOSTROPHES.replace(Normalizer.normalize(s.lowercase(), Normalizer.Form.NFKD), ""), ""), " ").trim()

        fun words(s: String): List<String> = normalize(s).split(' ').filter { it.isNotEmpty() }.take(8)

        /** How good [p] is for the typed [query] (normalised): the right name first, then prominent, then near. */
        fun score(p: RankedPlace, query: String, near: GeoPoint?): Double {
            val n = normalize(p.place.name)
            val text = when {
                n == query -> 60.0
                n.startsWith("$query ") -> 42.0
                n.startsWith(query) -> 32.0
                " $n".contains(" $query") -> 20.0
                else -> 0.0
            }
            val km = near?.let { Geo.distance(it, p.place.point) / 1000 } ?: 0.0
            // The better known, the less the distance matters: a city or a famous sight is worth finding from far away.
            val far = 9 * (1 - (p.rank - 50).coerceIn(0, 50) / 100.0)
            return text + p.rank * 0.55 - far * log2(1 + km)
        }

        private fun column(lon: Double, zoom: Int): Int = (1 shl zoom).let { n -> ((lon + 180) / 360 * n).toInt().coerceIn(0, n - 1) }

        private fun row(lat: Double, zoom: Int): Int {
            val n = 1 shl zoom
            val s = sin(Math.toRadians(lat.coerceIn(-85.05, 85.05)))
            return ((0.5 - ln((1 + s) / (1 - s)) / (4 * PI)) * n).toInt().coerceIn(0, n - 1)
        }

        private fun interleave(x: Int, y: Int, zoom: Int): Long {
            var q = 0L
            for (i in 0 until zoom) {
                q = q or (((x shr i) and 1).toLong() shl (2 * i)) or (((y shr i) and 1).toLong() shl (2 * i + 1))
            }
            return q
        }

        internal fun quadkey(p: GeoPoint, zoom: Int): Long = interleave(column(p.lon, zoom), row(p.lat, zoom), zoom)

        /** Id ranges of the 3 x 3 tiles of [zoom] around [near]; zoom 0 = everywhere. */
        internal fun rangesAround(near: GeoPoint?, zoom: Int): List<LongRange> {
            if (zoom == 0 || near == null) return listOf(0L..(1L shl (2 * ID_ZOOM + SEQ_BITS)))
            val step = 360.0 / (1 shl zoom)
            val dLat = step * cos(Math.toRadians(near.lat))
            val shift = 2 * (ID_ZOOM - zoom) + SEQ_BITS
            return (-1..1).flatMap { dy -> (-1..1).map { dx -> quadkey(GeoPoint(near.lat + dy * dLat, near.lon + dx * step), zoom) } }
                .distinct().sorted().map { (it shl shift)..(((it + 1) shl shift) - 1) }
        }

        internal fun tiles(box: GeoBox, zoom: Int, max: Int): List<Long> {
            val xs = column(box.west, zoom)..column(box.east, zoom)
            val ys = row(box.north, zoom)..row(box.south, zoom)
            val cx = (xs.first + xs.last) / 2.0
            val cy = (ys.first + ys.last) / 2.0
            // A tilted map sees far: keep the tiles nearest its middle.
            if (xs.count().toLong() * ys.count() > 40_000) return emptyList()
            return xs.flatMap { a -> ys.map { b -> a to b } }
                .sortedBy { (a, b) -> (a - cx) * (a - cx) + (b - cy) * (b - cy) }
                .take(max).map { (a, b) -> interleave(a, b, zoom) }
        }

        private fun inBox(p: GeoPoint, b: GeoBox) = p.lat in b.south..b.north && p.lon in b.west..b.east
    }
}
