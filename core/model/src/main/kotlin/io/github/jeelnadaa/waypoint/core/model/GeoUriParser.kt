package io.github.jeelnadaa.waypoint.core.model

import java.net.URLDecoder

/** Parsed target from a `geo:` or `google.navigation:` intent URI. */
sealed interface GeoTarget {
    data class Point(val point: GeoPoint, val label: String?) : GeoTarget
    data class Query(val query: String) : GeoTarget
}

/**
 * Pure-Kotlin parser for `geo:` and `google.navigation:` URIs (RFC 5870 + Android/Google conventions).
 * Shared between phone intent filters and Android Auto `ACTION_NAVIGATE`.
 */
object GeoUriParser {
    private val LAT_LON = Regex("""^\s*(-?\d+(?:\.\d+)?)\s*,\s*(-?\d+(?:\.\d+)?)(?:\((.*)\))?\s*$""")

    fun parse(uriString: String?): GeoTarget? {
        val raw = uriString?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val colon = raw.indexOf(':')
        if (colon <= 0) return null
        val scheme = raw.substring(0, colon).lowercase()
        val ssp = raw.substring(colon + 1)

        return when (scheme) {
            "geo" -> parseGeo(ssp)
            "google.navigation" -> parseNavigation(ssp)
            else -> null
        }
    }

    private fun parseGeo(ssp: String): GeoTarget? {
        val qIdx = ssp.indexOf('?')
        val coordsPart = if (qIdx >= 0) ssp.substring(0, qIdx) else ssp
        val queryPart = if (qIdx >= 0) ssp.substring(qIdx + 1) else ""
        val params = parseQueryParams(queryPart)

        val qVal = params["q"]?.let(::decode).orEmpty().trim()
        if (qVal.isNotEmpty()) {
            LAT_LON.matchEntire(qVal)?.let { m ->
                val pt = validPoint(m.groupValues[1], m.groupValues[2])
                if (pt != null) {
                    val label = m.groupValues[3].trim().takeIf { it.isNotEmpty() }
                    return GeoTarget.Point(pt, label)
                }
            }
        }

        val coords = coordsPart.split(',').map { it.trim() }
        if (coords.size >= 2) {
            val pt = validPoint(coords[0], coords[1])
            if (pt != null && !(pt.lat == 0.0 && pt.lon == 0.0)) {
                return GeoTarget.Point(pt, qVal.takeIf { it.isNotEmpty() })
            }
        }
        return qVal.takeIf { it.isNotEmpty() }?.let { GeoTarget.Query(it) }
    }

    private fun parseNavigation(ssp: String): GeoTarget? {
        val params = parseQueryParams(ssp)
        val qVal = params["q"]?.let(::decode).orEmpty().trim()
        if (qVal.isEmpty()) return null
        LAT_LON.matchEntire(qVal)?.let { m ->
            val pt = validPoint(m.groupValues[1], m.groupValues[2])
            if (pt != null) {
                val label = m.groupValues[3].trim().takeIf { it.isNotEmpty() }
                return GeoTarget.Point(pt, label)
            }
        }
        return GeoTarget.Query(qVal)
    }

    private fun parseQueryParams(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (pair in raw.split('&')) {
            val eq = pair.indexOf('=')
            if (eq > 0) {
                val k = pair.substring(0, eq).lowercase()
                val v = pair.substring(eq + 1)
                out[k] = v
            }
        }
        return out
    }

    private fun decode(s: String): String = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)

    private fun validPoint(latStr: String, lonStr: String): GeoPoint? {
        val lat = latStr.toDoubleOrNull() ?: return null
        val lon = lonStr.toDoubleOrNull() ?: return null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        return GeoPoint(lat, lon)
    }
}
