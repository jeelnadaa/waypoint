package io.github.jeelnadaa.waypoint.core.themes

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/** Every UI term a theme may rename (SPEC.md §5.1). Values are the plain default wording. */
object LexiconKeys {
    val DEFAULTS: Map<String, Pair<String, String>> = linkedMapOf(
        "saved_places" to ("Saved place" to "Saved places"),
        "home" to ("Home" to "Home"),
        "work" to ("Work" to "Work"),
        "destination" to ("Destination" to "Destinations"),
        "stop" to ("Stop" to "Stops"),
        "start_navigation" to ("Start" to "Start"),
        "arrived" to ("You have arrived" to "You have arrived"),
        "search_hint" to ("Search places" to "Search places"),
        "rerouting" to ("Rerouting" to "Rerouting"),
        "xp" to ("XP" to "XP"),
    )
    val ALL: Set<String> get() = DEFAULTS.keys
}

/** A theme's wording, falling back to the defaults for anything it does not rename. */
class Lexicon(private val entries: Map<String, JsonElement>) {

    /** Singular/one form, or the plain value. */
    fun one(key: String): String = form(key, plural = false)

    /** Plural/other form, or the plain value. */
    fun other(key: String): String = form(key, plural = true)

    fun get(key: String, count: Int = 1): String = form(key, plural = count != 1)

    private fun form(key: String, plural: Boolean): String {
        val default = LexiconKeys.DEFAULTS[key] ?: error("Unknown lexicon key '$key'")
        val fallback = if (plural) default.second else default.first
        return when (val e = entries[key]) {
            null -> fallback
            is JsonPrimitive -> e.contentOrNull ?: fallback
            is JsonObject -> e[if (plural) "other" else "one"]?.jsonPrimitive?.contentOrNull
                ?: e["other"]?.jsonPrimitive?.contentOrNull ?: fallback
            else -> fallback
        }
    }

    companion object {
        val DEFAULT = Lexicon(emptyMap())
    }
}
