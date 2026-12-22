package io.github.jeelnadaa.waypoint.core.map

/**
 * TomTom Traffic Vector Flow Tiles v4 configuration (relative flow speed vs free-flow).
 * No API key is bundled in the repo: keys come from optional `local.properties`/env or user Settings.
 */
object TrafficConfig {
    const val SOURCE_LAYER = "Traffic flow"
    const val PROP_LEVEL = "traffic_level"
    const val MIN_ZOOM = 5f
    /** Closer in, the same tile is drawn larger: a drive at street level needs a sixteenth of the requests. */
    const val MAX_ZOOM = 15f

    /** Color stop thresholds on TomTom's relative `traffic_level` (0.0 = stopped/closed, 1.0 = free-flow). */
    const val LEVEL_SEVERE = 0.0
    const val LEVEL_HEAVY = 0.35
    const val LEVEL_MODERATE = 0.65
    const val LEVEL_FREE = 0.9

    fun isConfigured(apiKey: String?): Boolean = !apiKey.isNullOrBlank()

    fun tileUrl(apiKey: String): String {
        val clean = apiKey.trim()
        require(clean.isNotEmpty()) { "traffic API key must not be blank" }
        return "https://api.tomtom.com/traffic/map/4/tile/flow/relative/{z}/{x}/{y}.pbf?key=$clean"
    }

    /** Satellite photos, on the same key. */
    fun satelliteUrl(apiKey: String): String = "https://api.tomtom.com/map/1/tile/sat/main/{z}/{x}/{y}.jpg?key=${apiKey.trim()}"

    /** Style layers whose places can be tapped: the generator names every place layer "poi-...". */
    fun isTappable(layerId: String): Boolean = layerId.startsWith("poi-") || layerId in setOf("airport", "park-name", "peak", "housenumber")
}
