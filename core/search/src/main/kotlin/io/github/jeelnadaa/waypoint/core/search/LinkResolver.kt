package io.github.jeelnadaa.waypoint.core.search

import io.github.jeelnadaa.waypoint.core.model.SharedPlace
import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import okhttp3.Request

/** Opens a short map link someone shared, only to see which place it leads to. */
class LinkResolver(private val http: OkHttpClient) {
    suspend fun resolve(link: SharedPlace.Link): SharedPlace? = try {
        http.newCall(Request.Builder().url(link.url).build()).await().use { r ->
            // The place is in one of the addresses on the way, usually the last.
            val seen = generateSequence(r) { it.priorResponse }.map { it.request.url.toString() }.toList()
            seen.map { SharedPlace.fromUrl(it, link.label) }.let { all -> all.firstOrNull { it is SharedPlace.At } ?: all.firstOrNull { it != null && it !is SharedPlace.Link } }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}
