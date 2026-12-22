package io.github.jeelnadaa.waypoint.core.themes

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** theme.json, schema 1 (SPEC.md §5). */
@Serializable
data class ThemeManifest(
    val schema: Int,
    val id: String,
    val name: String,
    val version: String,
    val description: String = "",
    val style: String = "style.json",
    /** Optional day/night map style files relative to the pack folder (SPEC.md §5). */
    val variants: ThemeVariants? = null,
    /** Colours of the variants that differ from [map]; the generator and the route line use them. */
    val mapVariants: Map<String, Map<String, JsonElement>> = emptyMap(),
    val fonts: ThemeFonts,
    val displayScale: Float = 1f,
    val ui: UiTokens,
    val map: MapTokens,
    val lexicon: Map<String, JsonElement> = emptyMap(),
    val defaultVoice: String? = null,
    val minAppVersion: Int = 1,
) {
    companion object {
        const val SUPPORTED_SCHEMA = 1
        private val json = Json { ignoreUnknownKeys = true }
        fun parse(text: String): ThemeManifest = json.decodeFromString(serializer(), text)
    }

    /** The map colours by day or by night: the variant's own colours over the base ones. */
    fun mapFor(night: Boolean): MapTokens {
        val changes = mapVariants[if (night) "night" else "day"] ?: return map
        val base = json.encodeToJsonElement(MapTokens.serializer(), map).jsonObject
        return runCatching { json.decodeFromJsonElement(MapTokens.serializer(), JsonObject(base + changes)) }.getOrDefault(map)
    }
}

@Serializable
data class ThemeVariants(val day: String? = null, val night: String? = null)

@Serializable
data class ThemeFonts(val display: String, val displayBold: String? = null, val mono: String? = null)

@Serializable
data class UiTokens(
    val dark: Boolean,
    val surface: String,
    val surface2: String,
    val onSurface: String,
    val onSurfaceDim: String,
    val accent: String,
    val onAccent: String,
    val line: String,
    val border: String,
    val borderWidth: Float = 1f,
    val radius: Float = 8f,
    /** Corner style of every panel and button: one of [CORNERS]. */
    val corners: String = "round",
) {
    companion object {
        /** round; cut (angled); pixel (stair steps); notch (scooped, like an old ticket). */
        val CORNERS = setOf("round", "cut", "pixel", "notch")
    }
}

@Serializable
data class MapTokens(
    val land: String,
    val water: String,
    val park: String,
    val building: String,
    val roadMinor: String,
    val roadMajor: String,
    val highway: String,
    val highwayCasing: String,
    val label: String,
    val labelHalo: String,
    val route: String,
    val routeCasing: String,
    val routeAlt: String,
    val player: String,
    val playerStroke: String,
    val minorDash: List<Float>? = null,
    val routeDash: List<Float>? = null,
    /** Shape of place badges and pins: one of [POI_SHAPES]. */
    val poiShape: String = "circle",
    /** Shape of the player arrow: one of [ARROWS]. */
    val arrow: String = "dart",
    /** The route line glows (neon signs, magic). */
    val routeGlow: Boolean = false,
    /** Optional theme-matched traffic flow colors (free / moderate / heavy / severe). */
    val traffic: TrafficTokens? = null,
) {
    companion object {
        val POI_SHAPES = setOf("circle", "square", "pixel", "hex", "diamond")
        val ARROWS = setOf("dart", "chevron", "needle", "pixel", "blade")
    }
}

@Serializable
data class TrafficTokens(
    val free: String,
    val moderate: String,
    val heavy: String,
    val severe: String,
)

object ThemeColor {
    /** Parses #RRGGBB or #AARRGGBB into an ARGB int. */
    fun parse(hex: String): Int {
        require(hex.startsWith("#") && (hex.length == 7 || hex.length == 9)) { "bad colour '$hex'" }
        val v = hex.substring(1).toLong(16)
        return if (hex.length == 7) (0xFF000000 or v).toInt() else v.toInt()
    }

    fun isValid(hex: String) = runCatching { parse(hex) }.isSuccess
}
