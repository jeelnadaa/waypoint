package io.github.jeelnadaa.waypoint.core.data

import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.RouteStop
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** A trip that was cut short: where it still had to go. */
@Serializable
data class OpenTrip(val stops: List<Stop>, val mode: TravelMode, val at: Long) {
    @Serializable
    data class Stop(val point: GeoPoint, val name: String, val passThrough: Boolean = false)

    val routeStops: List<RouteStop> get() = stops.map { RouteStop(it.point, it.name, it.passThrough) }
}

/** Remembers the running trip in a small file, so it can go on after the phone restarted or Android closed the app. */
class TripMemory(private val file: File, private val clock: () -> Long = System::currentTimeMillis) {
    private val json = Json { ignoreUnknownKeys = true }

    @Synchronized fun save(remaining: List<RouteStop>, mode: TravelMode) {
        val trip = OpenTrip(remaining.map { OpenTrip.Stop(it.point, it.name, it.passThrough) }, mode, clock())
        file.parentFile?.mkdirs()
        file.writeText(json.encodeToString(OpenTrip.serializer(), trip))
    }

    /** Null when the last trip ended properly, or is too long ago to go on with. */
    @Synchronized fun load(): OpenTrip? = runCatching { json.decodeFromString(OpenTrip.serializer(), file.readText()) }.getOrNull()
        ?.takeIf { it.stops.isNotEmpty() && clock() - it.at in 0..MAX_AGE_MS }

    @Synchronized fun clear() {
        file.delete()
    }

    private companion object {
        const val MAX_AGE_MS = 6 * 3600 * 1000L
    }
}
