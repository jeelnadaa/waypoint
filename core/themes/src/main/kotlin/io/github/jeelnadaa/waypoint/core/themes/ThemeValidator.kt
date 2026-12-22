package io.github.jeelnadaa.waypoint.core.themes

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Checks a theme pack. Returns human-readable problems; empty means valid. */
object ThemeValidator {
    fun validate(manifest: ThemeManifest, folderName: String, fileExists: (String) -> Boolean, appVersion: Int = Int.MAX_VALUE): List<String> {
        val errors = mutableListOf<String>()
        if (manifest.schema != ThemeManifest.SUPPORTED_SCHEMA) errors += "schema ${manifest.schema} is not supported"
        if (manifest.id != folderName) errors += "id '${manifest.id}' does not match folder '$folderName'"
        if (!Regex("[a-z0-9][a-z0-9-]{0,40}").matches(manifest.id)) errors += "id '${manifest.id}' must be lower-case letters, digits and '-'"
        if (manifest.name.isBlank()) errors += "name is empty"
        if (manifest.minAppVersion > appVersion) errors += "needs app version ${manifest.minAppVersion}"
        if (manifest.displayScale !in 0.3f..2f) errors += "displayScale ${manifest.displayScale} out of range"
        if (manifest.ui.radius !in 0f..40f) errors += "ui.radius out of range"

        if (manifest.ui.corners !in UiTokens.CORNERS) errors += "ui.corners '${manifest.ui.corners}' is not one of ${UiTokens.CORNERS}"
        if (manifest.map.poiShape !in MapTokens.POI_SHAPES) errors += "map.poiShape '${manifest.map.poiShape}' is not one of ${MapTokens.POI_SHAPES}"
        if (manifest.map.arrow !in MapTokens.ARROWS) errors += "map.arrow '${manifest.map.arrow}' is not one of ${MapTokens.ARROWS}"

        val colors = with(manifest.ui) {
            mapOf("surface" to surface, "surface2" to surface2, "onSurface" to onSurface, "onSurfaceDim" to onSurfaceDim,
                "accent" to accent, "onAccent" to onAccent, "line" to line, "border" to border)
        }.mapKeys { "ui.${it.key}" } + with(manifest.map) {
            mapOf("land" to land, "water" to water, "park" to park, "building" to building, "roadMinor" to roadMinor,
                "roadMajor" to roadMajor, "highway" to highway, "highwayCasing" to highwayCasing, "label" to label,
                "labelHalo" to labelHalo, "route" to route, "routeCasing" to routeCasing, "routeAlt" to routeAlt,
                "player" to player, "playerStroke" to playerStroke)
        }.mapKeys { "map.${it.key}" } + (manifest.map.traffic?.let { tr ->
            mapOf("free" to tr.free, "moderate" to tr.moderate, "heavy" to tr.heavy, "severe" to tr.severe)
                .mapKeys { "map.traffic.${it.key}" }
        } ?: emptyMap())
        colors.filterValues { !ThemeColor.isValid(it) }.forEach { (k, v) -> errors += "$k: invalid colour '$v'" }

        listOfNotNull(
            manifest.style,
            manifest.variants?.day,
            manifest.variants?.night,
            manifest.fonts.display,
            manifest.fonts.displayBold,
            manifest.fonts.mono,
        ).filterNot(fileExists).forEach { errors += "missing file '$it'" }

        manifest.lexicon.forEach { (key, value) ->
            if (key !in LexiconKeys.ALL) errors += "lexicon: unknown key '$key'"
            val ok = when (value) {
                is JsonPrimitive -> value.isString && value.content.isNotBlank()
                is JsonObject -> value.keys.all { it == "one" || it == "other" } && "other" in value
                else -> false
            }
            if (!ok) errors += "lexicon: '$key' must be text or {\"one\", \"other\"}"
        }

        // Text must stay readable in every world (4.5:1). Only checked when the colours parsed.
        listOf(
            Triple("ui.onSurface", manifest.ui.onSurface, "ui.surface" to manifest.ui.surface),
            Triple("ui.onSurfaceDim", manifest.ui.onSurfaceDim, "ui.surface" to manifest.ui.surface),
            Triple("ui.onAccent", manifest.ui.onAccent, "ui.accent" to manifest.ui.accent),
        ).forEach { (fgName, fg, bg) ->
            if (ThemeColor.isValid(fg) && ThemeColor.isValid(bg.second)) {
                val ratio = Contrast.ratio(ThemeColor.parse(fg), ThemeColor.parse(bg.second))
                if (ratio < 4.5) errors += "$fgName on ${bg.first} contrast ${"%.2f".format(ratio)} is below 4.5"
            }
        }
        return errors
    }
}

/** WCAG 2 contrast ratio. */
object Contrast {
    fun ratio(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    /** The first of [wanted] that can be read on [under] (4.5:1), else whichever of them, black or white reads best. */
    fun readable(under: Int, vararg wanted: Int): Int =
        wanted.firstOrNull { ratio(it, under) >= 4.5 } ?: (wanted.toList() + 0xFF000000.toInt() + 0xFFFFFFFF.toInt()).maxBy { ratio(it, under) }

    private fun luminance(argb: Int): Double {
        fun ch(v: Int): Double {
            val c = v / 255.0
            return if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * ch((argb shr 16) and 0xFF) + 0.7152 * ch((argb shr 8) and 0xFF) + 0.0722 * ch(argb and 0xFF)
    }
}
