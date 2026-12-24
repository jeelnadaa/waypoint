package io.github.jeelnadaa.waypoint.core.search

import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Place
import io.github.jeelnadaa.waypoint.core.model.RoadLine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/** Search results. [complete] is false while the online half is still loading. */
data class SearchResults(
    val places: List<Place>,
    val complete: Boolean,
    val onlineFailed: Boolean = false,
    /** Set when the query named a kind of place ("petrol pump") instead of a place. */
    val category: PlaceCategory? = null,
    /** The area named with it: "atm in adajan". */
    val area: Place? = null,
)

/** A place on the way: [ahead] metres along the route from the player, [off] metres away from it. */
data class PlaceAhead(val place: Place, val ahead: Double, val off: Double)

/**
 * One search over everything: the downloaded places database answers instantly (and offline); Photon adds addresses,
 * other countries and whatever the database lacks, merged by the same ranking.
 */
class HybridSearch(
    private val online: PhotonClient,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    /** How long an unanswered request may take before it is sent a second time. */
    private val patienceMs: Long = 5_000,
    private val installed: () -> List<InstalledSearchArea>,
) {
    private val lock = Mutex()
    private val open = HashMap<String, PlacesDb>()

    val hasDatabase: Boolean get() = installed().isNotEmpty()

    fun search(query: String, near: GeoPoint?, onlineAllowed: Boolean, limit: Int = 20): Flow<SearchResults> = flow {
        // "India Gate Park" is a park's name, not parks at India Gate.
        val asked = PlaceCategory.parse(query)?.takeIf { a ->
            val key = Spelling.key(PlacesDb.normalize(query))
            a.certain || databases(near) { it.search(query, near, 3) }.none { Spelling.key(PlacesDb.normalize(it.place.name)) == key }
        }
        if (asked != null) {
            val area = asked.area?.let { areaNamed(it, near, onlineAllowed && asked.certain) }
            val center = if (asked.area == null) near else area?.point
            if (center != null) {
                emit(nearby(asked.category, center, onlineAllowed).copy(category = asked.category, area = area))
                return@flow
            }
        }
        val local = databases(near) { it.search(query, near, limit) }
        emit(SearchResults(local.map { it.place }.distinctPlaces(), complete = !onlineAllowed))
        if (!onlineAllowed) return@flow
        val remote = insist { online.search(query, near, 10) }
        val q = PlacesDb.words(query).joinToString(" ")
        val merged = (local + remote.orEmpty().map { RankedPlace(it, onlineRank(it)) })
            .sortedByDescending { PlacesDb.score(it, q, near) }.map { it.place }.distinctPlaces().take(limit)
        emit(SearchResults(merged, complete = true, onlineFailed = remote == null))
    }

    /** Places of a kind around [near]: the database, or Photon where no database is downloaded. */
    suspend fun nearby(category: PlaceCategory, near: GeoPoint, onlineAllowed: Boolean, limit: Int = 30): SearchResults {
        val local = databases(near) { it.nearby(category.badges, near, limit) }.map { it.place }.distinctPlaces()
        if (local.isNotEmpty() || !onlineAllowed) return SearchResults(local, complete = true)
        val remote = insist { online.nearby(near, category.osmTags, limit) }
        val badge = category.badges.first()
        return SearchResults(
            remote.orEmpty().sortedBy { Geo.distance(near, it.point) }.distinctPlaces().map { if (it.icon.isBlank()) it.copy(icon = badge) else it },
            complete = true, onlineFailed = remote == null,
        )
    }

    private suspend fun areaNamed(name: String, near: GeoPoint?, onlineAllowed: Boolean): Place? {
        databases(near) { listOfNotNull(it.area(name, near)) }.firstOrNull()?.let { return it.place }
        if (!onlineAllowed) return null
        return attempt { online.search(name, near, 5) }.orEmpty().let { found -> found.firstOrNull { it.icon in PlacesDb.AREAS && it.icon != "road" } ?: found.firstOrNull() }
    }

    /** Where [name] is ("9QHG+PR Indore" needs Indore). */
    suspend fun locate(name: String, near: GeoPoint?, onlineAllowed: Boolean): GeoPoint? = areaNamed(name, near, onlineAllowed)?.point

    /**
     * Places of a kind that lie on the way, in driving order. [from] is how far along [road] the player is. A long way is
     * looked at in pieces with the best few of each, so the list reaches the far end instead of ending in the first town.
     */
    suspend fun along(category: PlaceCategory, road: RoadLine, from: Double, onlineAllowed: Boolean, maxOff: Double = 1_000.0): List<PlaceAhead> {
        val end = minOf(road.length, from + 300_000)
        val path = generateSequence(from.coerceAtLeast(0.0)) { it + 400 }.takeWhile { it < end }.map(road::pointAt).toList() + road.pointAt(end)
        val found = databases(road.pointAt(from), coveringOnly = true) { it.along(category.badges, path) }.ifEmpty {
            if (!onlineAllowed) return emptyList()
            val spots = 6
            (0 until spots).flatMap { i -> attempt { online.nearby(road.pointAt(from + (end - from) * (i + 0.5) / spots), category.osmTags, 15, 5) }.orEmpty() }
                .distinctBy { it.id }.map { RankedPlace(if (it.icon.isBlank()) it.copy(icon = category.badges.first()) else it, onlineRank(it)) }
        }
        return withContext(io) {
            val ahead = RoadLine(road.slice(from, end).takeIf { it.size >= 2 } ?: return@withContext emptyList())
            val near = found.mapNotNull { r ->
                val m = ahead.match(r.place.point).progress
                if (m.offRouteDistance > maxOff || m.distanceAlong < 1) null else r.rank to PlaceAhead(r.place, m.distanceAlong, m.offRouteDistance)
            }
            val pieces = 10
            val size = (ahead.length / pieces).coerceAtLeast(1.0)
            near.groupBy { (it.second.ahead / size).toInt() }.values
                .flatMap { g -> g.sortedBy { (rank, p) -> p.off - rank * 5 }.take(if (near.size <= 40) 40 else 4) }
                .map { it.second }.sortedBy { it.ahead }
        }
    }

    /** Extra places the map draws in [box]. */
    suspend fun onMap(box: GeoBox, zoom: Double): List<RankedPlace> {
        if (zoom < PlacesDb.MAP_ZOOM) return emptyList()
        val center = GeoPoint((box.south + box.north) / 2, (box.west + box.east) / 2)
        return databases(center, coveringOnly = true) { it.inView(box, zoom) }
    }

    /** Fills in what the database knows about a place that came from the map tiles or from online search. */
    suspend fun enrich(place: Place): Place {
        val known = databases(place.point, coveringOnly = true) { listOfNotNull(it.matching(place.name, place.point, place.osm)) }
            .firstOrNull()?.place ?: return place
        return place.copy(
            subtitle = known.subtitle.ifBlank { place.subtitle },
            category = place.category.ifBlank { known.category },
            icon = place.icon.ifBlank { known.icon },
            phone = place.phone.ifBlank { known.phone },
            website = place.website.ifBlank { known.website },
            osm = if (place.osm != 0L) place.osm else known.osm,
        )
    }

    private suspend fun <T> databases(near: GeoPoint?, coveringOnly: Boolean = false, read: (PlacesDb) -> List<T>): List<T> = withContext(io) {
        lock.withLock {
            val now = installed()
            (open.keys - now.map { it.key }.toSet()).forEach { open.remove(it)?.close() }
            now.sortedByDescending { near != null && it.area.contains(near) }
                .filter { !coveringOnly || (near != null && it.area.contains(near)) }
                // A damaged file must not take search down with it: online results still work.
                .flatMap { a -> runCatching { read(open.getOrPut(a.key) { PlacesDb(File(a.path)) }) }.getOrDefault(emptyList()) }
        }
    }

    /**
     * One lost request must not mean "not found": the phone's signal comes and goes. A failed one is repeated, and one
     * that hangs gets company after [patienceMs]: whichever answers first counts.
     */
    private suspend fun <T : Any> insist(block: suspend () -> T): T? = withContext(io) {
        val first = async { attempt(block) }
        withTimeoutOrNull(patienceMs) { first.await() }?.let { return@withContext it }
        if (first.isCompleted) {
            delay(RETRY_MS)
            return@withContext attempt(block)
        }
        val second = async { attempt(block) }
        val (sooner, later) = select { first.onAwait { it to second }; second.onAwait { it to first } }
        (sooner ?: later.await()).also { coroutineContext.cancelChildren() }
    }

    private suspend fun <T> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    companion object {
        private const val RETRY_MS = 800L
        private val InstalledSearchArea.key get() = "$path:${area.version}"

        /** Photon has no prominence, so derive one from what kind of thing it is. */
        internal fun onlineRank(p: Place): Int = when (p.category.lowercase()) {
            "city" -> 96
            "town" -> 84
            "suburb", "neighbourhood", "quarter", "village", "state" -> 66
            "aerodrome", "station" -> 64
            "" -> 30
            else -> 44
        }

        /** The same place from two sources (same name within 250 m) appears once; the first, better ranked one stays. */
        internal fun List<Place>.distinctPlaces(): List<Place> {
            val kept = ArrayList<Place>(size)
            for (p in this) {
                val n = PlacesDb.normalize(p.name)
                val twin = kept.any { (it.osm != 0L && it.osm == p.osm) || (PlacesDb.normalize(it.name) == n && Geo.distance(it.point, p.point) < 250) }
                if (!twin) kept += p
            }
            return kept
        }
    }
}
