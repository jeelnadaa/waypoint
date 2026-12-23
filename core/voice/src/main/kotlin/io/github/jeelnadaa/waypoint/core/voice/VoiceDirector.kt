package io.github.jeelnadaa.waypoint.core.voice

import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.core.nav.GuidanceEvent
import io.github.jeelnadaa.waypoint.core.nav.GuidanceEventType
import io.github.jeelnadaa.waypoint.core.themes.Lexicon
import kotlin.random.Random

/** What to say: a recorded clip when the pack has one, otherwise text for the phone's TTS. */
data class Utterance(
    val text: String,
    /** The clip: an asset path (built-in pack) or an absolute file path (downloaded pack); null = speak [text] with TTS. */
    val clip: String?,
    val speaker: String,
    /** A recording that says the same in the built-in voice, for when neither [clip] nor the phone's voice can be heard. */
    val backup: String? = null,
)

/**
 * Turns guidance events into utterances. Picks a different variant each time (never the same twice
 * in a row) and builds a themed fallback sentence when the pack has no clip for the event.
 */
class VoiceDirector(
    private val pack: VoicePack?,
    private val lexicon: Lexicon,
    private val units: Units,
    private val random: Random = Random.Default,
    /** The voice that is always on the phone. */
    private val backup: VoicePack? = null,
) {
    private val lastVariant = HashMap<String, String>()
    private val speaker = pack?.manifest?.name ?: "Guide"

    /** Everything to say for [e], in order: at a roundabout the exit follows as its own line ("...", "Take the third exit."). */
    fun utterancesFor(e: GuidanceEvent): List<Utterance> {
        val main = utteranceFor(e) ?: return emptyList()
        val exit = e.maneuver?.roundaboutExit
        if (e.type != GuidanceEventType.MANEUVER || exit == null || VoiceEvents.forManeuverType(e.maneuver?.type ?: 0) != "roundabout") return listOf(main)
        val clip = pack?.clips("roundabout_exit", exit.toString())?.firstOrNull()
        // The phone's voice already names the exit in its own sentence.
        return if (main.clip == null) listOf(main) else listOfNotNull(main, clip?.let { Utterance(it.text, pack!!.location.path(it.file), speaker, backupClip("roundabout_exit", exit.toString())) })
    }

    fun utteranceFor(e: GuidanceEvent): Utterance? {
        if (e.type == GuidanceEventType.BACK_ON_ROUTE && pack?.clips("back_on_route", "now").isNullOrEmpty()) return null
        if (e.type == GuidanceEventType.CHATTER && pack?.clips("chatter", "now").isNullOrEmpty()) return null
        val (event, slot) = VoiceEvents.keyFor(e)
        val clips = pack?.lines(event, slot).orEmpty()
        if (clips.isNotEmpty()) {
            val key = "$event/$slot"
            val options = if (clips.size > 1) clips.filter { it.file != lastVariant[key] } else clips
            val pick = options[random.nextInt(options.size)]
            lastVariant[key] = pick.file
            return Utterance(pick.text, pack!!.location.path(pick.file), speaker, backupClip(event, slot))
        }
        return Utterance(FallbackPhrases.sentence(e, event, lexicon, units), null, speaker, backupClip(event, slot))
    }

    private fun backupClip(event: String, slot: String): String? =
        backup?.takeIf { it.id != pack?.id }?.let { b -> b.lines(event, slot).firstOrNull()?.let { b.location.path(it.file) } }

    /** The recordings for an event; a ramp without its own is announced as the exit it is. */
    private fun VoicePack.lines(event: String, slot: String) =
        clips(event, slot).ifEmpty { VoiceEvents.SAME_AS[event]?.let { clips(it, slot) }.orEmpty() }
}

/** Plain themed sentences for TTS when no recording exists. */
object FallbackPhrases {
    private val ACTION = mapOf(
        "continue" to "continue straight", "turn_left" to "turn left", "turn_right" to "turn right",
        "slight_left" to "bear left", "slight_right" to "bear right", "sharp_left" to "turn sharp left",
        "sharp_right" to "turn sharp right", "uturn" to "make a U-turn", "keep_left" to "keep left",
        "keep_right" to "keep right", "ramp_left" to "take the ramp on the left", "ramp_right" to "take the ramp on the right",
        "exit_left" to "take the exit on the left", "exit_right" to "take the exit on the right", "merge" to "merge",
        "roundabout" to "enter the roundabout", "ferry" to "board the ferry",
    )

    private fun ordinal(n: Int) = listOf("first", "second", "third", "fourth", "fifth", "sixth").getOrElse(n - 1) { "${n}th" }

    fun distancePhrase(bucketKey: String, units: Units): String {
        val spoken = when {
            bucketKey.endsWith("km") -> bucketKey.removeSuffix("km") + " kilometres"
            bucketKey.endsWith("m") && !bucketKey.endsWith("km") -> bucketKey.removeSuffix("m") + " metres"
            bucketKey.endsWith("ft") -> bucketKey.removeSuffix("ft") + " feet"
            bucketKey == "0.25mi" -> "a quarter mile"
            bucketKey == "0.5mi" -> "half a mile"
            bucketKey == "0.75mi" -> "three quarters of a mile"
            bucketKey == "1mi" -> "1 mile"
            bucketKey.endsWith("mi") -> bucketKey.removeSuffix("mi") + " miles"
            else -> bucketKey
        }
        return "In $spoken"
    }

    fun sentence(e: GuidanceEvent, event: String, lexicon: Lexicon, units: Units): String {
        val street = e.maneuver?.streetNames?.firstOrNull()?.takeIf { it.isNotBlank() }
        return when (e.type) {
            GuidanceEventType.DEPART -> lexicon.one("start_navigation") + "."
            GuidanceEventType.ARRIVE_SOON -> "${lexicon.one("destination")} ahead."
            GuidanceEventType.ARRIVED -> lexicon.one("arrived") + "."
            GuidanceEventType.ARRIVED_STOP -> "${lexicon.one("stop")} ${e.stopNumber ?: ""} reached.".replace("  ", " ")
            GuidanceEventType.REROUTING -> lexicon.one("rerouting") + "."
            GuidanceEventType.BACK_ON_ROUTE -> "Back on route."
            GuidanceEventType.SPEEDING -> e.speedLimitKmh?.let { limit ->
                val shown = if (units == Units.IMPERIAL) "${Math.round(limit * 0.621371)} mph" else "${Math.round(limit)} km/h"
                "Speed limit $shown. Slow down."
            } ?: "Over the speed limit."
            GuidanceEventType.CHATTER -> "Steady on."
            GuidanceEventType.MANEUVER -> {
                val action = ACTION[event] ?: "continue"
                val exit = e.maneuver?.roundaboutExit?.takeIf { event == "roundabout" }?.let { ", take the ${ordinal(it)} exit" }.orEmpty()
                val onto = exit + street?.let { " onto $it" }.orEmpty()
                val bucket = e.bucket
                if (bucket == null) action.replaceFirstChar { it.uppercase() } + "$onto now."
                else "${distancePhrase(bucket.key, units)}, $action$onto."
            }
        }
    }
}
