package io.github.jeelnadaa.waypoint.core.map

import android.content.Context
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan

data class OfflineArea(
    val id: Long,
    val name: String,
    val completed: Long,
    val required: Long,
    val bytes: Long,
    val complete: Boolean,
    /** When it was downloaded. */
    val createdAt: Long = 0,
)

@Serializable
private data class RegionMeta(val name: String, val createdAt: Long)

/** Offline maps (SPEC.md §4.2): ambient cache plus downloadable regions, on top of MapLibre's offline database. */
class OfflineMaps(
    context: Context,
    /** Lists the shared tiles and fonts (tools/themegen/offline-style.json). The downloader reads styles over HTTPS only. */
    private val recipeUrl: String,
) {
    private val prefs = context.applicationContext.getSharedPreferences("offline-maps", Context.MODE_PRIVATE)
    private val manager = OfflineManager.getInstance(context.applicationContext)

    fun configure() {
        manager.setMaximumAmbientCacheSize(AMBIENT_CACHE_BYTES, QUIET)
        // Tiles keep one address for ever, so ask for newer ones once a month. Without internet the old ones still show.
        val now = System.currentTimeMillis()
        if (now - prefs.getLong(REFRESHED, 0) > REFRESH_EVERY_MS) {
            manager.invalidateAmbientCache(QUIET)
            prefs.edit().putLong(REFRESHED, now).apply()
        }
        manager.setOfflineMapboxTileCountLimit(MAX_TILES)
    }

    suspend fun list(): List<OfflineArea> = regions().map { it.toArea(status(it)) }

    /** Starts downloading an area. Tiles are shared by all themes, so one download covers every world. */
    suspend fun download(name: String, south: Double, west: Double, north: Double, east: Double, pixelRatio: Float): Long {
        val bounds = LatLngBounds.from(north, east, south, west)
        val def = OfflineTilePyramidRegionDefinition(recipeUrl, bounds, MIN_ZOOM.toDouble(), MAX_ZOOM.toDouble(), pixelRatio)
        val meta = json.encodeToString(RegionMeta.serializer(), RegionMeta(name, System.currentTimeMillis())).encodeToByteArray()
        val region = suspendCancellableCoroutine<OfflineRegion> { cont ->
            manager.createOfflineRegion(def, meta, object : OfflineManager.CreateOfflineRegionCallback {
                override fun onCreate(offlineRegion: OfflineRegion) = cont.resume(offlineRegion)
                override fun onError(error: String) = cont.resumeWithException(IllegalStateException(error))
            })
        }
        region.setDownloadState(OfflineRegion.STATE_ACTIVE)
        return region.id
    }

    /** Progress of one region while it downloads. */
    fun progress(id: Long): Flow<OfflineArea> = callbackFlow {
        val region = regions().firstOrNull { it.id == id }
        if (region == null) {
            close()
            return@callbackFlow
        }
        region.setObserver(object : OfflineRegion.OfflineRegionObserver {
            override fun onStatusChanged(status: OfflineRegionStatus) {
                trySend(region.toArea(status))
                if (status.isComplete) region.setDownloadState(OfflineRegion.STATE_INACTIVE)
            }
            override fun onError(error: OfflineRegionError) = Unit
            override fun mapboxTileCountLimitExceeded(limit: Long) {
                region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                close(IllegalStateException("Area too large: over $limit tiles"))
            }
        })
        region.setDownloadState(OfflineRegion.STATE_ACTIVE)
        awaitClose { region.setObserver(null) }
    }

    /**
     * Downloads an area anew; one that never finished just goes on. The engine does not ask again for tiles it has
     * (offline_download.cpp, ensureResource), so the old ones go first.
     */
    suspend fun again(id: Long): Long {
        val region = regions().firstOrNull { it.id == id } ?: return id
        val old = region.toArea(status(region))
        if (!old.complete) return id
        val def = region.definition as OfflineTilePyramidRegionDefinition
        val b = def.bounds ?: return id
        delete(id)
        suspendCancellableCoroutine { cont ->
            manager.clearAmbientCache(object : OfflineManager.FileSourceCallback {
                override fun onSuccess() = cont.resume(Unit)
                override fun onError(message: String) = cont.resume(Unit)
            })
        }
        return download(old.name, b.latitudeSouth, b.longitudeWest, b.latitudeNorth, b.longitudeEast, def.pixelRatio)
    }

    suspend fun pause(id: Long) = regions().firstOrNull { it.id == id }?.setDownloadState(OfflineRegion.STATE_INACTIVE)

    suspend fun delete(id: Long) {
        val region = regions().firstOrNull { it.id == id } ?: return
        suspendCancellableCoroutine { cont ->
            region.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
                override fun onDelete() = cont.resume(Unit)
                override fun onError(error: String) = cont.resumeWithException(IllegalStateException(error))
            })
        }
    }

    private suspend fun regions(): List<OfflineRegion> = suspendCancellableCoroutine { cont ->
        manager.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
            override fun onList(offlineRegions: Array<OfflineRegion>?) = cont.resume(offlineRegions?.toList().orEmpty())
            override fun onError(error: String) = cont.resumeWithException(IllegalStateException(error))
        })
    }

    private suspend fun status(region: OfflineRegion): OfflineRegionStatus? = suspendCancellableCoroutine { cont ->
        region.getStatus(object : OfflineRegion.OfflineRegionStatusCallback {
            override fun onStatus(status: OfflineRegionStatus?) = cont.resume(status)
            override fun onError(error: String?) = cont.resume(null)
        })
    }

    private fun OfflineRegion.toArea(s: OfflineRegionStatus?): OfflineArea {
        val meta = runCatching { json.decodeFromString(RegionMeta.serializer(), metadata.decodeToString()) }.getOrNull()
        return OfflineArea(
            id = id,
            name = meta?.name ?: "Area $id",
            completed = s?.completedResourceCount ?: 0,
            required = s?.requiredResourceCount ?: 0,
            bytes = s?.completedResourceSize ?: 0,
            complete = s?.isComplete ?: false,
            createdAt = meta?.createdAt ?: 0,
        )
    }

    companion object {
        const val MIN_ZOOM = 0
        const val MAX_ZOOM = 14
        const val AMBIENT_CACHE_BYTES = 250L * 1024 * 1024
        const val MAX_TILES = 150_000L
        private const val REFRESHED = "refreshed"
        private const val REFRESH_EVERY_MS = 30L * 24 * 3600 * 1000
        private val QUIET = object : OfflineManager.FileSourceCallback {
            override fun onSuccess() = Unit
            override fun onError(message: String) = Unit
        }
        private val json = Json { ignoreUnknownKeys = true }
    }
}

/** Tile maths for size estimates before downloading. */
object TileMath {
    fun tileX(lon: Double, z: Int): Int = floor((lon + 180.0) / 360.0 * (1 shl z)).toInt().coerceIn(0, (1 shl z) - 1)

    fun tileY(lat: Double, z: Int): Int {
        val r = Math.toRadians(lat.coerceIn(-85.0511, 85.0511))
        val y = (1 - ln(tan(r) + 1 / kotlin.math.cos(r)) / PI) / 2 * (1 shl z)
        return floor(y).toInt().coerceIn(0, (1 shl z) - 1)
    }

    /** Number of vector tiles covering the box from [minZoom] to [maxZoom] inclusive. */
    fun count(south: Double, west: Double, north: Double, east: Double, minZoom: Int, maxZoom: Int): Long =
        (minZoom..maxZoom).sumOf { z ->
            val x = (tileX(east, z) - tileX(west, z) + 1).toLong()
            val y = (tileY(south, z) - tileY(north, z) + 1).toLong()
            x * y
        }

    /** Rough download size: ~30 KB per vector tile on average in cities. */
    fun estimateBytes(tiles: Long): Long = tiles * 30_000
}
