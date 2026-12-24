package io.github.jeelnadaa.waypoint.core.nav

import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.round

/**
 * How this driver's trips go compared to the usual times, per city and outside of cities (SPEC.md §7.5): some cities are
 * slower, some people are quicker, and after a few trips the arrival times know it. Kept on the phone only.
 */
class OwnPace(saved: String = "") {
    /** [lat] and [lon] are rounded to about ten kilometres and null for the country. [speed] above 1 = quicker than usual, learned in [seconds]. */
    @Serializable
    data class Entry(val mode: TravelMode, val lat: Double? = null, val lon: Double? = null, val speed: Double, val seconds: Double)

    private class Part(val key: Entry, var actual: Double = 0.0, var planned: Double = 0.0)

    private var entries: List<Entry> = read(saved)
    private val trip = ArrayList<Part>()

    /** Hours of driving this knows. */
    val hours: Double get() = synchronized(this) { entries.sumOf { it.seconds } / 3600 }

    fun restore(saved: String) = synchronized(this) { entries = read(saved) }

    fun save(): String = synchronized(this) { json.encodeToString(entries) }

    fun speedup(place: GeoPoint, urban: Boolean, mode: TravelMode): Double = synchronized(this) { find(place, urban, mode)?.speed ?: 1.0 }

    private fun find(place: GeoPoint, urban: Boolean, mode: TravelMode) = entries.filter { it.mode == mode && it.covers(place, urban) }.minByOrNull { it.lat?.let { _ -> distance(it, place) } ?: 0.0 }

    /** A piece of the trip took [actual] seconds; the plan, with what was known before, said [planned]. */
    fun drove(place: GeoPoint, urban: Boolean, mode: TravelMode, actual: Double, planned: Double) = synchronized(this) {
        val part = trip.firstOrNull { it.key.mode == mode && it.key.covers(place, urban) }
            ?: Part(find(place, urban, mode) ?: Entry(mode, if (urban) rounded(place.lat) else null, if (urban) rounded(place.lon) else null, 1.0, 0.0)).also { trip += it }
        part.actual += actual
        part.planned += planned
    }

    /** The trip is over: learn from it. True when something changed. */
    fun learn(): Boolean = synchronized(this) {
        val useful = trip.filter { it.planned >= ENOUGH_S && it.actual >= ENOUGH_S }
        trip.clear()
        for (p in useful) {
            // The first trips count much, later ones less, and old habits fade.
            val weight = p.planned / (p.planned + p.key.seconds + DOUBT_S)
            val surprise = ln(p.planned / p.actual).coerceIn(-MOST, MOST)
            val now = p.key.copy(speed = (p.key.speed * exp(weight * surprise)).coerceIn(SLOWEST, QUICKEST), seconds = min(p.key.seconds + p.planned, MEMORY_S))
            entries = (entries.filter { it !== p.key && !(it.mode == now.mode && it.lat == now.lat && it.lon == now.lon) } + now).takeLast(MOST_PLACES)
        }
        useful.isNotEmpty()
    }

    fun forget() = synchronized(this) { entries = emptyList(); trip.clear() }

    private fun Entry.covers(place: GeoPoint, urban: Boolean) = if (lat == null) !urban else urban && distance(this, place) < CITY_M
    private fun distance(e: Entry, p: GeoPoint) = Geo.distance(GeoPoint(e.lat!!, e.lon!!), p)
    private fun rounded(x: Double) = round(x * 10) / 10

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
        fun read(saved: String) = runCatching { json.decodeFromString<List<Entry>>(saved) }.getOrDefault(emptyList())
        const val CITY_M = 25_000.0
        const val ENOUGH_S = 180.0
        const val DOUBT_S = 1_800.0
        const val MEMORY_S = 6 * 3_600.0
        const val MOST = 0.6
        const val SLOWEST = 0.6
        const val QUICKEST = 1.6
        const val MOST_PLACES = 40
    }
}
