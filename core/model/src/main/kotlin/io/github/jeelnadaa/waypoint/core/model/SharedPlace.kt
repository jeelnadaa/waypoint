package io.github.jeelnadaa.waypoint.core.model

import java.net.URLDecoder

/** What a pasted or shared text points at. */
sealed interface SharedPlace {
    data class At(val point: GeoPoint, val label: String = "") : SharedPlace

    /** A short link: only the site behind it knows the place. */
    data class Link(val url: String, val label: String = "") : SharedPlace

    /** "9QHG+PR Indore": needs the position of [area] (or of the user, when blank). */
    data class ShortCode(val code: String, val area: String) : SharedPlace

    data class Named(val query: String) : SharedPlace

    companion object {
        private const val N = "(-?\\d{1,3}\\.\\d{2,})"
        private val PAIR = Regex("^\\s*$N\\s*[, ]\\s*$N\\s*$")
        private val DEGREES = Regex("(\\d{1,3})°\\s*(\\d{1,2})['′]\\s*(\\d{1,2}(?:\\.\\d+)?)[\"″]\\s*([NS])[\\s,]+(\\d{1,3})°\\s*(\\d{1,2})['′]\\s*(\\d{1,2}(?:\\.\\d+)?)[\"″]\\s*([EW])", RegexOption.IGNORE_CASE)
        private val URL = Regex("https?://[^\\s<>\"]+|(?:geo|google\\.navigation):[^\\s<>\"]+", RegexOption.IGNORE_CASE)
        private val SHORT_HOSTS = setOf("maps.app.goo.gl", "goo.gl", "g.co")

        // The pin itself first ("!3d..!4d.."), then what the link asks for, then only where its map was centred.
        private val PIN = Regex("!3d$N!4d$N")
        private val PARAM = Regex("[?&](?:q|query|ll|sll|daddr|destination|center|loc)=(?:loc:)?$N\\s*,\\s*$N")
        private val MLAT = Regex("[?&]mlat=$N&(?:amp;)?mlon=$N")
        private val AT = Regex("/@$N,$N")
        private val HASH = Regex("#map=\\d+(?:\\.\\d+)?/$N/$N")
        private val IN_PATH = Regex("/(?:search|place|dir)/(?:[^/]*/)?$N,(?:\\+|%20|\\s)*$N")
        private val PLACE_NAME = Regex("/place/([^/@?]+)")
        private val NAME_PARAM = Regex("[?&](?:q|query|daddr|destination)=([^&#]+)")

        /** Null when [text] is ordinary words: a normal search. */
        fun parse(text: String?): SharedPlace? {
            val raw = text?.trim().orEmpty()
            if (raw.isEmpty()) return null
            PAIR.matchEntire(raw)?.let { m -> point(m.groupValues[1], m.groupValues[2])?.let { return At(it) } }
            DEGREES.find(raw)?.let { m ->
                val g = m.groupValues
                fun value(i: Int) = g[i].toDouble() + g[i + 1].toDouble() / 60 + g[i + 2].toDouble() / 3600
                val lat = value(1) * if (g[4].equals("S", true)) -1 else 1
                val lon = value(5) * if (g[8].equals("W", true)) -1 else 1
                if (lat in -90.0..90.0 && lon in -180.0..180.0) return At(GeoPoint(lat, lon))
            }
            val url = URL.find(raw)?.value?.let { if (it.startsWith("http", ignoreCase = true)) it.trimEnd('.', ',', ')') else it }
            if (url != null) {
                // Apps share "Name\nhttps://…": the first line is what the sender saw.
                val label = raw.substringBefore(url).lines().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty().trimEnd(':').take(80)
                return fromUrl(url, label)
            }
            PlusCode.find(raw)?.let { (code, rest) ->
                if (!PlusCode.isShort(code)) return PlusCode.decode(code)?.let { At(it) }
                return ShortCode(code, rest)
            }
            return null
        }

        fun fromUrl(url: String, label: String = ""): SharedPlace? {
            if (!url.startsWith("http", ignoreCase = true)) return when (val g = GeoUriParser.parse(url)) {
                is GeoTarget.Point -> At(g.point, g.label ?: label)
                is GeoTarget.Query -> Named(g.query)
                null -> null
            }
            val plain = decode(url)
            // A consent page carries the real address inside.
            Regex("[?&]continue=(https?://.+)").find(plain)?.let { if ("consent." in plain.substringBefore('?')) return fromUrl(it.groupValues[1], label) }
            val name = PLACE_NAME.find(url)?.let { decode(it.groupValues[1]) }?.takeUnless { it.firstOrNull()?.isDigit() == true && it.contains(',') && it.any { c -> c == '.' } }
            for (r in listOf(PIN, MLAT, PARAM, IN_PATH, AT, HASH)) {
                val m = r.find(plain) ?: continue
                point(m.groupValues[1], m.groupValues[2])?.let { return At(it, name ?: label) }
            }
            val host = url.substringAfter("://").substringBefore('/').lowercase()
            if (host in SHORT_HOSTS) return Link(url, label)
            if ("google." !in host && "apple." !in host) return null
            val asked = name ?: NAME_PARAM.find(url)?.let { decode(it.groupValues[1]) }
            return asked?.takeIf { it.isNotBlank() }?.let { q ->
                PlusCode.find(q)?.let { (code, rest) -> if (PlusCode.isShort(code)) ShortCode(code, rest) else PlusCode.decode(code)?.let { At(it, label) } } ?: Named(q)
            }
        }

        private fun decode(s: String) = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)

        private fun point(lat: String, lon: String): GeoPoint? {
            val p = GeoPoint(lat.toDoubleOrNull() ?: return null, lon.toDoubleOrNull() ?: return null)
            return p.takeIf { it.lat in -90.0..90.0 && it.lon in -180.0..180.0 }
        }
    }
}
