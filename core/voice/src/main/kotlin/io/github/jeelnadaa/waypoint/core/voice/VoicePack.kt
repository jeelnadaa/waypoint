package io.github.jeelnadaa.waypoint.core.voice

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One recorded line: the audio file and the words in it (shown as the subtitle). */
@Serializable
data class VoiceClip(val file: String, val text: String)

/** voice.json, schema 1 (SPEC.md §6.2). lines[event][bucket or "now"] = variants. */
@Serializable
data class VoiceManifest(
    val schema: Int,
    val id: String,
    val name: String,
    val theme: String? = null,
    val description: String = "",
    val units: List<String> = listOf("metric", "imperial"),
    val lines: Map<String, Map<String, List<VoiceClip>>> = emptyMap(),
) {
    companion object {
        const val SUPPORTED_SCHEMA = 1
        private val json = Json { ignoreUnknownKeys = true }
        fun parse(text: String): VoiceManifest = json.decodeFromString(serializer(), text)
    }
}

data class VoicePack(val manifest: VoiceManifest, val location: io.github.jeelnadaa.waypoint.core.model.PackLocation) {
    val id get() = manifest.id
    fun clips(event: String, slot: String): List<VoiceClip> = manifest.lines[event]?.get(slot).orEmpty()
}

object VoiceValidator {
    val REQUIRED = listOf("depart", "turn_left", "turn_right", "arrive_soon", "arrive", "arrive_stop", "reroute")

    fun validate(m: VoiceManifest, folder: String, fileExists: (String) -> Boolean): List<String> {
        val errors = mutableListOf<String>()
        if (m.schema != VoiceManifest.SUPPORTED_SCHEMA) errors += "schema ${m.schema} is not supported"
        if (m.id != folder) errors += "id '${m.id}' does not match folder '$folder'"
        REQUIRED.filter { m.lines[it].isNullOrEmpty() }.forEach { errors += "missing required event '$it'" }
        m.lines.forEach { (event, slots) ->
            if (event !in VoiceEvents.ALL) errors += "unknown event '$event'"
            slots.forEach { (slot, clips) ->
                if (clips.isEmpty()) errors += "$event/$slot has no clips"
                clips.forEach { c ->
                    if (!fileExists(c.file)) errors += "missing file '${c.file}'"
                    if (c.text.isBlank()) errors += "$event/$slot: clip '${c.file}' has no text"
                }
            }
        }
        return errors
    }
}
