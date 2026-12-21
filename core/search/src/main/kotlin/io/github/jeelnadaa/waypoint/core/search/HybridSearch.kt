package io.github.jeelnadaa.waypoint.core.search

import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Place
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Searches Photon online when reachable, falling back seamlessly to any downloaded offline place
 * index (`WPSI1`) when offline or when the online server fails.
 */
class HybridSearch(
    private val online: PhotonClient,
    private val installedIndexes: () -> List<InstalledSearchArea>,
) {
    private val cache = HashMap<String, OfflinePlaceIndex>()

    data class Result(val places: List<Place>, val usedOffline: Boolean)

    suspend fun search(query: String, near: GeoPoint?, onlineAllowed: Boolean, limit: Int = 8): Result {
        if (onlineAllowed) {
            val remote = runCatching { online.search(query, near, limit) }.getOrNull()
            if (remote != null) return Result(remote, usedOffline = false)
        }
        return Result(searchOffline(query, near, limit), usedOffline = true)
    }

    suspend fun searchOffline(query: String, near: GeoPoint?, limit: Int = 8): List<Place> = withContext(Dispatchers.IO) {
        val areas = installedIndexes()
        if (areas.isEmpty()) return@withContext emptyList()
        // Prefer regions containing [near] first, then the rest.
        val ordered = if (near != null) areas.sortedByDescending { it.area.contains(near) } else areas
        val out = ArrayList<Place>()
        for (a in ordered) {
            val key = "${a.indexPath}:${a.area.version}"
            val idx = synchronized(cache) { cache.getOrPut(key) { OfflinePlaceIndex(File(a.indexPath), a.area.id) } }
            out += idx.search(query, near, limit)
            if (out.size >= limit) break
        }
        out.distinctBy { it.name.lowercase() + ":" + "%.3f,%.3f".format(it.point.lat, it.point.lon) }.take(limit)
    }
}
