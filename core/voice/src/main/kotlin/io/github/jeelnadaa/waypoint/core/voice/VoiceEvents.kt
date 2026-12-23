package io.github.jeelnadaa.waypoint.core.voice

import io.github.jeelnadaa.waypoint.core.nav.GuidanceEvent
import io.github.jeelnadaa.waypoint.core.nav.GuidanceEventType

/** Voice event keys and how guidance events map onto them. */
object VoiceEvents {
    val ALL = setOf(
        "depart", "continue", "turn_left", "turn_right", "slight_left", "slight_right", "sharp_left", "sharp_right",
        "uturn", "keep_left", "keep_right", "ramp_left", "ramp_right", "exit_left", "exit_right", "merge",
        "roundabout", "ferry", "arrive_soon", "arrive", "arrive_stop", "reroute", "back_on_route",
        "speeding", "chatter", "roundabout_exit",
    )

    /** An event a pack has no recording of -> the one that tells the driver the same. */
    val SAME_AS = mapOf("ramp_left" to "exit_left", "ramp_right" to "exit_right")

    /** Valhalla maneuver type -> event key. */
    fun forManeuverType(type: Int): String = when (type) {
        1, 2, 3 -> "depart"
        4, 5, 6 -> "arrive"
        9 -> "slight_right"
        10 -> "turn_right"
        11 -> "sharp_right"
        12, 13 -> "uturn"
        14 -> "sharp_left"
        15 -> "turn_left"
        16 -> "slight_left"
        18 -> "ramp_right"
        19 -> "ramp_left"
        20 -> "exit_right"
        21 -> "exit_left"
        23 -> "keep_right"
        24 -> "keep_left"
        25, 37, 38 -> "merge"
        26, 27 -> "roundabout"
        28, 29 -> "ferry"
        else -> "continue"
    }

    /** Guidance event -> (event key, slot). Slot is a distance bucket key or "now". */
    fun keyFor(e: GuidanceEvent): Pair<String, String> = when (e.type) {
        GuidanceEventType.DEPART -> "depart" to "now"
        GuidanceEventType.MANEUVER -> forManeuverType(e.maneuver?.type ?: 8) to (e.bucket?.key ?: "now")
        GuidanceEventType.ARRIVE_SOON -> "arrive_soon" to "now"
        GuidanceEventType.ARRIVED -> "arrive" to "now"
        GuidanceEventType.ARRIVED_STOP -> "arrive_stop" to "now"
        GuidanceEventType.REROUTING -> "reroute" to "now"
        GuidanceEventType.BACK_ON_ROUTE -> "back_on_route" to "now"
        GuidanceEventType.SPEEDING -> "speeding" to "now"
        GuidanceEventType.CHATTER -> "chatter" to "now"
    }
}
