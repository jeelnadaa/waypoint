package io.github.jeelnadaa.waypoint.feature.game

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Instant
import java.time.ZoneId

@Serializable
data class Progress(
    val xp: Long = 0,
    val objectives: Int = 0,
    val stops: Int = 0,
    val meters: Double = 0.0,
    val newGroundMeters: Double = 0.0,
    val nightArrivals: Int = 0,
    val multiStopTrips: Int = 0,
    val achievements: Map<String, Long> = emptyMap(),
)

/** What one trip earned. */
data class TripSummary(
    val meters: Double,
    val newGroundMeters: Double,
    val seconds: Long,
    val stopsReached: Int,
    val arrived: Boolean,
    val arrivedAtMs: Long,
    /** True when posted speed limit data was observed during this trip (required for Clean record). */
    val speedLimitSeen: Boolean = false,
    /** Number of sustained speeding events recorded during this trip. */
    val speedingViolations: Int = 0,
)

/** What a trip earned: [trip] is this trip only, [progress] the new lifetime totals. */
data class TripResult(val xp: Long, val levelBefore: Int, val levelAfter: Int, val unlocked: List<Achievement>, val progress: Progress, val trip: TripSummary)

enum class Achievement(val title: String, val description: String) {
    FIRST_OBJECTIVE("First contact", "Complete your first trip"),
    TEN_OBJECTIVES("Regular", "Complete 10 trips"),
    HUNDRED_OBJECTIVES("Veteran", "Complete 100 trips"),
    KM_100("Road runner", "Travel 100 km"),
    KM_1000("Long haul", "Travel 1,000 km"),
    NEW_GROUND_50("Pathfinder", "Explore 50 km of new ground"),
    NIGHT_SHIFT("Night shift", "Arrive 10 times between 20:00 and 05:00"),
    EXPLORER("Explorer", "Explore 1,000 places"),
    MULTI_STOP("Errand master", "Finish a trip with 3 or more stops"),
    CLEAN_RECORD("Clean record", "Finish a trip within posted speed limits"),
}

object Rules {
    const val XP_PER_NEW_KM = 10
    const val XP_PER_KNOWN_KM = 2
    const val XP_PER_ARRIVAL = 50
    const val XP_PER_STOP = 25

    fun xpFor(t: TripSummary): Long {
        val newKm = t.newGroundMeters / 1000
        val knownKm = (t.meters - t.newGroundMeters).coerceAtLeast(0.0) / 1000
        return Math.round(newKm * XP_PER_NEW_KM + knownKm * XP_PER_KNOWN_KM) +
            (if (t.arrived) XP_PER_ARRIVAL else 0) + t.stopsReached * XP_PER_STOP
    }

    /** Total XP needed to reach [level] (level 1 = 0, level 2 = 500, level 3 = 1,500...). */
    fun xpForLevel(level: Int): Long = 500L * (level - 1) * level / 2

    fun level(xp: Long): Int {
        var l = 1
        while (xpForLevel(l + 1) <= xp) l++
        return l
    }

    fun isNight(ms: Long, zone: ZoneId = ZoneId.systemDefault()): Boolean {
        val h = Instant.ofEpochMilli(ms).atZone(zone).hour
        return h >= 20 || h < 5
    }

    fun apply(p: Progress, t: TripSummary, exploredCells: Int, zone: ZoneId = ZoneId.systemDefault()): TripResult {
        val xp = xpFor(t)
        val night = t.arrived && isNight(t.arrivedAtMs, zone)
        val next = p.copy(
            xp = p.xp + xp,
            objectives = p.objectives + if (t.arrived) 1 else 0,
            stops = p.stops + t.stopsReached,
            meters = p.meters + t.meters,
            newGroundMeters = p.newGroundMeters + t.newGroundMeters,
            nightArrivals = p.nightArrivals + if (night) 1 else 0,
            multiStopTrips = p.multiStopTrips + if (t.arrived && t.stopsReached >= 3) 1 else 0,
        )
        val earned = Achievement.entries.filter { it.name !in p.achievements && unlocked(it, next, t, exploredCells) }
        val withBadges = next.copy(achievements = p.achievements + earned.associate { it.name to t.arrivedAtMs })
        return TripResult(xp, level(p.xp), level(withBadges.xp), earned, withBadges, t)
    }

    private fun unlocked(a: Achievement, p: Progress, t: TripSummary, cells: Int): Boolean = when (a) {
        Achievement.FIRST_OBJECTIVE -> p.objectives >= 1
        Achievement.TEN_OBJECTIVES -> p.objectives >= 10
        Achievement.HUNDRED_OBJECTIVES -> p.objectives >= 100
        Achievement.KM_100 -> p.meters >= 100_000
        Achievement.KM_1000 -> p.meters >= 1_000_000
        Achievement.NEW_GROUND_50 -> p.newGroundMeters >= 50_000
        Achievement.NIGHT_SHIFT -> p.nightArrivals >= 10
        Achievement.EXPLORER -> cells >= 1_000
        Achievement.MULTI_STOP -> p.multiStopTrips >= 1
        Achievement.CLEAN_RECORD -> t.arrived && t.speedLimitSeen && t.speedingViolations == 0 && t.meters >= 500.0
    }
}

/** Progress totals as a small JSON file next to the explored cells. */
class ProgressStore(private val file: File?) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun load(): Progress = file?.takeIf { it.isFile }?.let {
        runCatching { json.decodeFromString(Progress.serializer(), it.readText()) }.getOrNull()
    } ?: Progress()

    fun save(p: Progress) {
        file ?: return
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(json.encodeToString(Progress.serializer(), p))
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }
}
