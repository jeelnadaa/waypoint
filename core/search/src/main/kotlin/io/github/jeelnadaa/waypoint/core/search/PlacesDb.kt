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
        val words = Spelling.important(words(query))
        if (words.isEmpty() || words.joinToString("").length < 2) return emptyList()
        val match = Spelling.match(words)
        val found = LinkedHashMap<Long, RankedPlace>()
        // Well-known places first, from the whole country: the Taj Mahal is not lost behind a tea stall next door.
        db.prepare("select $COLUMNS from (select rowid id from top where top match ? order by rowid limit 400) h join prominent t on t.id = h.id join place p on p.id = t.place $JOINS").use { s ->
            s.bindText(1, match)
            while (s.step()) found[s.getLong(0)] = read(s)
        }
        // Then what is called that, before what merely stands in it: "yogi chowk" is the chowk, not its 800 shops.
        val enough = limit * 3
        val whole = Spelling.whole(words)
        val byName = collect("name : ($whole)", near, enough, found)
        // Whole words first: beginnings of words cost far more to look up, and are needed only while someone is still typing.
        if (byName < enough) collect("name : ($match)", near, enough - byName, found, WIDE)
        if (collect(whole, near, enough, found) < enough && found.size < enough) collect(match, near, enough, found, WIDE)
        // Little or nothing: a typo, or one word too many ("palanpur main chowk"). A perfect match alone is enough.
        // An unknown village of that name a thousand kilometres away is not: the area next door was meant.
        val here = found.values.filter { near == null || it.rank >= 60 || Geo.distance(near, it.place.point) < 60_000 }
        if (here.size < 3 && here.none { Spelling.likeness(words, normalize(it.place.name)) > 0.99 }) {
            val some = LinkedHashMap<Long, RankedPlace>()
            Spelling.loose(words)?.let { similar(it, words, near, some) }
            // Still nothing: leave out one word, then all but one.
            if (found.isEmpty() && some.isEmpty() && words.size > 1) {
                collect(words.indices.joinToString(" OR ") { i -> "(${Spelling.match(words.filterIndexed { j, _ -> j != i })})" }, near, enough, some)
                if (some.isEmpty()) collect("name : (${words.filter { it.length >= 4 }.ifEmpty { words }.joinToString(" OR ") { "(${Spelling.match(listOf(it))})" }})", near, enough, some)
            }
            some.forEach { (id, p) -> found.putIfAbsent(id, p) }
        }
        val q = words.joinToString(" ")
        return found.values.sortedByDescending { score(it, q, near) }.take(limit)
    }

    /** Adds names near [near] that are spelled almost like [words] to [found]. Only names are read until one fits. */
    private fun similar(loose: String, words: List<String>, near: GeoPoint?, found: MutableMap<Long, RankedPlace>) {
        val ids = ArrayList<Long>()
        for (zoom in if (near != null) intArrayOf(13, 11) else intArrayOf(0)) {
            db.prepare("select p.id, p.name, p.addr, a.text from (select rowid id from search where search match ? and rowid between ? and ? limit 20000) h join place p on p.id = h.id left join area a on a.id = p.area").use { s ->
                for (r in rangesAround(near, zoom)) {
                    s.reset()
                    s.bindText(1, "name : ($loose)")
                    s.bindLong(2, r.first)
                    s.bindLong(3, r.last)
                    while (s.step()) {
                        val text = listOf(1, 2, 3).joinToString(" ") { if (s.isNull(it)) "" else s.getText(it) }
                        if (Spelling.likeness(words, normalize(text)) >= 0.7) ids += s.getLong(0)
                    }
                }
            }
            if (ids.isNotEmpty()) break
        }
        db.prepare("select $COLUMNS from place p $JOINS where p.id = ?").use { s ->
            for (id in ids.take(200)) {
                s.reset()
                s.bindLong(1, id)
                if (s.step()) found[id] = read(s)
            }
        }
    }

    /** Adds what [match] finds to [found], in rings around [near] that widen until there are [enough] new ones. Returns how many are new. */
    private fun collect(match: String, near: GeoPoint?, enough: Int, found: MutableMap<Long, RankedPlace>, zooms: IntArray = RINGS): Int {
        val before = found.size
        // Rare enough to look at all of them: one question instead of one per ring and tile.
        if (near != null) {
            val ids = db.prepare("select rowid from search where search match ? limit ${FEW + 1}").use { s ->
                s.bindText(1, match)
                buildList { while (s.step()) add(s.getLong(0)) }
            }
            if (ids.size <= FEW) {
                db.prepare("select $COLUMNS from place p $JOINS where p.id = ?").use { s ->
                    for (id in ids) if (id !in found) {
                        s.reset()
                        s.bindLong(1, id)
                        if (s.step()) found[id] = read(s)
                    }
                }
                return found.size - before
            }
        }
        val sql = "select $COLUMNS from (select rowid id from search where search match ? and rowid between ? and ? limit ?) h join place p on p.id = h.id $JOINS"
        for (zoom in if (near != null) zooms else intArrayOf(0)) {
            db.prepare(sql).use { s ->
                for (r in rangesAround(near, zoom)) {
                    s.reset()
                    s.bindText(1, match)
                    s.bindLong(2, r.first)
                    s.bindLong(3, r.last)
                    s.bindLong(4, if (zoom >= 9) 300 else 1500)
                    while (s.step()) found.getOrPut(s.getLong(0)) { read(s) }
                }
            }
            if (found.size - before >= enough) break
        }
        return found.size - before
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

    /** Places with one of these [badges] within about a kilometre of [path] (points a few hundred metres apart at most). */
    fun along(badges: Set<String>, path: List<GeoPoint>): List<RankedPlace> {
        val numbers = badges.map { icons.indexOf(it) }.filter { it >= 0 }
        if (numbers.isEmpty() || path.isEmpty()) return emptyList()
        val zoom = 15 // tiles of about 1 km
        val shift = 2 * (ID_ZOOM - zoom) + SEQ_BITS
        val keys = path.flatMapTo(HashSet()) { p ->
            val x = column(p.lon, zoom)
            val y = row(p.lat, zoom)
            (-1..1).flatMap { dy -> (-1..1).map { dx -> interleave(x + dx, y + dy, zoom) } }
        }
        return db.prepare("select $COLUMNS from place p $JOINS where p.id between ? and ? and p.icon in (${numbers.joinToString(",")})").use { s ->
            buildList {
                for (k in keys.sorted()) {
                    s.reset()
                    s.bindLong(1, k shl shift)
                    s.bindLong(2, ((k + 1) shl shift) - 1)
                    while (s.step()) add(read(s))
                }
            }
        }
    }

    /** The area, town or village called [name], the likeliest first. */
    fun area(name: String, near: GeoPoint?): RankedPlace? {
        val asked = words(name)
        if (asked.isEmpty()) return null
        return search(name, near, 12).firstOrNull { p ->
            p.place.icon in AREAS && p.place.icon != "road" && run {
                val n = normalize(p.place.name)
                Spelling.key(n) == Spelling.key(asked.joinToString(" ")) || normalize(name).startsWith("$n ") ||
                    (Spelling.likeness(asked, n) > 0.8 && Spelling.likeness(words(n), asked.joinToString(" ")) > 0.8)
            }
        }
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
        val hidden = DRAWN_BY_BASE_MAP.map { icons.indexOf(it) }.joinToString(",")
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
        private const val FEW = 400
        private val RINGS = intArrayOf(13, 11, 9, 6, 0)
        private val WIDE = intArrayOf(12, 9, 0)
        private const val COLUMNS = "p.id, p.name, p.icon, l.text, p.lat, p.lon, p.addr, a.text, p.phone, p.web, p.osm, p.rank"
        private const val JOINS = "left join label l on l.id = p.label left join area a on a.id = p.area"

        /** Badges that stand for areas and streets, which the base map already labels. */
        val AREAS = setOf("city", "town", "village", "locality", "road", "junction")

        /** Never drawn from the database. Localities and chowks are, as plain text, when only the database has them. */
        private val DRAWN_BY_BASE_MAP = setOf("city", "town", "village", "road")

        private val NON_WORD = Regex("[^\\p{L}\\p{N}\\p{Mc}]+")
        private val MARKS = Regex("\\p{Mn}+")
        private val APOSTROPHES = Regex("(?<=\\p{L})['’`](?=s\\b)")

        fun normalize(s: String): String =
            NON_WORD.replace(MARKS.replace(APOSTROPHES.replace(Normalizer.normalize(s.lowercase(), Normalizer.Form.NFKD), ""), ""), " ").trim()

        fun words(s: String): List<String> = normalize(s).split(' ').filter { it.isNotEmpty() }.take(8)

        /** How good [p] is for the typed [query] (normalised): the right name first, then prominent, then near. */
        fun score(p: RankedPlace, query: String, near: GeoPoint?): Double {
            val n = normalize(p.place.name)
            val typed = query.split(' ')
            val key = Spelling.key(n)
            val typedKey = Spelling.key(query)
            val text = when {
                n == query || key == typedKey -> 60.0
                // "khajrana indore", "vijay nagar indore": the name, then where it is.
                query.startsWith("$n ") && Spelling.likeness(typed, "$n ${normalize(p.place.subtitle)}") > 0.99 -> 54.0
                n.startsWith("$query ") -> 42.0
                n.startsWith(query) -> 32.0
                " $n".contains(" $query") -> 20.0
                else -> 14 * Spelling.likeness(typed, n)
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
