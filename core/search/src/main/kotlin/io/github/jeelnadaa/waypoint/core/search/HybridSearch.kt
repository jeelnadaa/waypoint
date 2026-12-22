package io.github.jeelnadaa.waypoint.core.search

import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Place
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** Search results. [complete] is false while the online half is still loading. */
data class SearchResults(
    val places: List<Place>,
    val complete: Boolean,
    val onlineFailed: Boolean = false,
    /** Set when the query named a kind of place ("petrol pump") instead of a place. */
    val category: PlaceCategory? = null,
)

/**
 * One search over everything: the downloaded places database answers instantly (and offline); Photon adds addresses,
 * other countries and whatever the database lacks, merged by the same ranking.
 */
class HybridSearch(
    private val online: PhotonClient,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val installed: () -> List<InstalledSearchArea>,
) {
    private val lock = Mutex()
    private val open = HashMap<String, PlacesDb>()

    val hasDatabase: Boolean get() = installed().isNotEmpty()

    fun search(query: String, near: GeoPoint?, onlineAllowed: Boolean, limit: Int = 20): Flow<SearchResults> = flow {
        val category = PlaceCategory.fromQuery(query)
        if (category != null && near != null) {
            emit(nearby(category, near, onlineAllowed).copy(category = category))
            return@flow
        }
        val local = databases(near) { it.search(query, near, limit) }
        emit(SearchResults(local.map { it.place }.distinctPlaces(), complete = !onlineAllowed))
        if (!onlineAllowed) return@flow
        val remote = attempt { online.search(query, near, 10) }
        val q = PlacesDb.words(query).joinToString(" ")
        val merged = (local + remote.orEmpty().map { RankedPlace(it, onlineRank(it)) })
            .sortedByDescending { PlacesDb.score(it, q, near) }.map { it.place }.distinctPlaces().take(limit)
        emit(SearchResults(merged, complete = true, onlineFailed = remote == null))
    }

    /** Places of a kind around [near]: the database, or Photon where no database is downloaded. */
    suspend fun nearby(category: PlaceCategory, near: GeoPoint, onlineAllowed: Boolean, limit: Int = 30): SearchResults {
        val local = databases(near) { it.nearby(category.badges, near, limit) }.map { it.place }.distinctPlaces()
        if (local.isNotEmpty() || !onlineAllowed) return SearchResults(local, complete = true)
        val remote = attempt { online.nearby(near, category.osmTags, limit) }
        val badge = category.badges.first()
        return SearchResults(
            remote.orEmpty().sortedBy { Geo.distance(near, it.point) }.distinctPlaces().map { if (it.icon.isBlank()) it.copy(icon = badge) else it },
            complete = true, onlineFailed = remote == null,
        )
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

    private suspend fun <T> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    companion object {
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
