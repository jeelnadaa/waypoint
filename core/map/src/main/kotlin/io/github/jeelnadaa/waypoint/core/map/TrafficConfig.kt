package io.github.jeelnadaa.waypoint.core.map

/**
 * TomTom Traffic Vector Flow Tiles v4 configuration (relative flow speed vs free-flow).
 * No API key is bundled in the repo: keys come from optional `local.properties`/env or user Settings.
 */
object TrafficConfig {
    const val SOURCE_LAYER = "Traffic flow"
    const val PROP_LEVEL = "traffic_level"
    const val MIN_ZOOM = 5f
    const val MAX_ZOOM = 22f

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

    /** Rendered style layer IDs that can be tapped to select a shop, POI, landmark, or housenumber. */
    val TAPPABLE_LAYERS: List<String> = listOf(
        "poi-shop", "poi-major", "poi-mid", "poi-minor",
        "poi-dot-major", "poi-dot-mid", "poi-shop-dot",
        "aerodrome-label", "park-name", "mountain-peak", "housenumber",
    )
}
