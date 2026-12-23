package io.github.jeelnadaa.waypoint.core.voice

import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.core.model.Maneuver
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.core.nav.DistanceBuckets
import io.github.jeelnadaa.waypoint.core.nav.GuidanceEvent
import io.github.jeelnadaa.waypoint.core.nav.GuidanceEventType
import io.github.jeelnadaa.waypoint.core.themes.Lexicon
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Test
import kotlin.random.Random

class VoiceDirectorTest {
    private val left = Maneuver(15, "Turn left onto Harbor Ave.", listOf("Harbor Ave"), 0.0, 0.0, 1)
    private val tactical = Lexicon(mapOf(
        "arrived" to JsonPrimitive("Objective complete"), "rerouting" to JsonPrimitive("Re-tasking"),
        "stop" to JsonPrimitive("Checkpoint"), "destination" to JsonPrimitive("Objective"), "start_navigation" to JsonPrimitive("Move out"),
    ))

    private val packJson = """
        {"schema":1,"id":"sergeant","name":"Sergeant","theme":"tactical","lines":{
          "depart":{"now":[{"file":"clips/depart_a.ogg","text":"Move out!"}]},
          "turn_left":{"200m":[{"file":"clips/tl_200m_a.ogg","text":"Two hundred. Left on Harbor."},
                               {"file":"clips/tl_200m_b.ogg","text":"Left turn in two hundred."}],
                       "now":[{"file":"clips/tl_now_a.ogg","text":"Left. Now!"}]},
          "turn_right":{"now":[{"file":"clips/tr_now_a.ogg","text":"Right. Now!"}]},
          "arrive_soon":{"now":[{"file":"clips/as_a.ogg","text":"Objective ahead."}]},
          "arrive":{"now":[{"file":"clips/ar_a.ogg","text":"Objective complete."}]},
          "arrive_stop":{"now":[{"file":"clips/st_a.ogg","text":"Checkpoint reached."}]},
          "reroute":{"now":[{"file":"clips/rr_a.ogg","text":"Re-tasking."}]}
        }}
    """.trimIndent()

    private val pack = VoicePack(VoiceManifest.parse(packJson), io.github.jeelnadaa.waypoint.core.model.PackLocation.Asset("voices/sergeant"))

    @Test fun recordedClipIsUsedWithItsSubtitle() {
        val d = VoiceDirector(pack, tactical, Units.METRIC)
        val u = d.utteranceFor(GuidanceEvent(GuidanceEventType.MANEUVER, left, bucket = null))!!
        assertThat(u.clip).isEqualTo("voices/sergeant/clips/tl_now_a.ogg")
        assertThat(u.text).isEqualTo("Left. Now!")
        assertThat(u.speaker).isEqualTo("Sergeant")
    }

    @Test fun variantsNeverRepeatBackToBack() {
        val d = VoiceDirector(pack, tactical, Units.METRIC, Random(7))
        val e = GuidanceEvent(GuidanceEventType.MANEUVER, left, bucket = DistanceBuckets.snap(200.0, Units.METRIC))
        val picks = List(20) { d.utteranceFor(e)!!.clip }
        picks.zipWithNext().forEach { (a, b) -> assertThat(a).isNotEqualTo(b) }
    }

    @Test fun missingLineFallsBackToThemedTts() {
        val d = VoiceDirector(pack, tactical, Units.METRIC)
        val u = d.utteranceFor(GuidanceEvent(GuidanceEventType.MANEUVER, left, bucket = DistanceBuckets.snap(500.0, Units.METRIC)))!!
        assertThat(u.clip).isNull()
        assertThat(u.text).isEqualTo("In 500 metres, turn left onto Harbor Ave.")
    }

    @Test fun noPackStillSpeaksThemedWords() {
        val d = VoiceDirector(null, tactical, Units.IMPERIAL)
        assertThat(d.utteranceFor(GuidanceEvent(GuidanceEventType.ARRIVED))!!.text).isEqualTo("Objective complete.")
        assertThat(d.utteranceFor(GuidanceEvent(GuidanceEventType.REROUTING))!!.text).isEqualTo("Re-tasking.")
        assertThat(d.utteranceFor(GuidanceEvent(GuidanceEventType.ARRIVED_STOP, stopNumber = 2))!!.text).isEqualTo("Checkpoint 2 reached.")
        val turn = d.utteranceFor(GuidanceEvent(GuidanceEventType.MANEUVER, left, bucket = DistanceBuckets.snap(400.0, Units.IMPERIAL)))!!
        assertThat(turn.text).isEqualTo("In a quarter mile, turn left onto Harbor Ave.")
    }

    @Test fun backOnRouteIsSilentWithoutARecording() {
        assertThat(VoiceDirector(pack, tactical, Units.METRIC).utteranceFor(GuidanceEvent(GuidanceEventType.BACK_ON_ROUTE))).isNull()
    }

    @Test fun maneuverTypesMapToEvents() {
        assertThat(VoiceEvents.forManeuverType(15)).isEqualTo("turn_left")
        assertThat(VoiceEvents.forManeuverType(10)).isEqualTo("turn_right")
        assertThat(VoiceEvents.forManeuverType(24)).isEqualTo("keep_left")
        assertThat(VoiceEvents.forManeuverType(26)).isEqualTo("roundabout")
        assertThat(VoiceEvents.forManeuverType(99)).isEqualTo("continue")
    }

    @Test fun validatorRequiresCoreEventsAndFiles() {
        assertThat(VoiceValidator.validate(pack.manifest, "sergeant") { true }).isEmpty()
        val broken = VoiceManifest.parse(packJson.replace("\"reroute\"", "\"rerout\""))
        val errors = VoiceValidator.validate(broken, "other") { !it.contains("tl_now") }
        assertThat(errors.joinToString("\n")).apply {
            contains("missing required event 'reroute'")
            contains("unknown event 'rerout'")
            contains("does not match folder")
            contains("missing file 'clips/tl_now_a.ogg'")
        }
    }

    private fun full(id: String) = VoicePack(
        VoiceManifest(1, id, id, lines = mapOf("turn_left" to mapOf("500m" to listOf(VoiceClip("clips/l500.ogg", "Left."))), "exit_right" to mapOf("now" to listOf(VoiceClip("clips/xr.ogg", "Take the exit on the right."))))),
        io.github.jeelnadaa.waypoint.core.model.PackLocation.Asset("voices/$id"),
    )

    @Test fun everyLineHasTheBuiltInVoiceBehindIt() {
        val d = VoiceDirector(pack, tactical, Units.METRIC, backup = full("builtin"))
        val e = GuidanceEvent(GuidanceEventType.MANEUVER, left, bucket = DistanceBuckets.snap(500.0, Units.METRIC))
        assertThat(d.utteranceFor(e)!!.backup).isEqualTo("voices/builtin/clips/l500.ogg")
        assertThat(VoiceDirector(null, tactical, Units.METRIC, backup = full("builtin")).utteranceFor(e)!!.backup).isNotNull()
        // The built-in voice needs no other copy of itself.
        assertThat(VoiceDirector(full("builtin"), tactical, Units.METRIC, backup = full("builtin")).utteranceFor(e)!!.backup).isNull()
    }

    @Test fun aRampIsAnnouncedByTheVoiceAsAnExit() {
        val ramp = Maneuver(18, "Take the ramp on the right.", emptyList(), 0.0, 0.0, 1)
        val u = VoiceDirector(full("x"), tactical, Units.METRIC).utteranceFor(GuidanceEvent(GuidanceEventType.MANEUVER, ramp, bucket = null))!!
        assertThat(u.clip).isEqualTo("voices/x/clips/xr.ogg")
    }

    @Test fun downloadedPacksPlayFromAbsolutePaths() {
        val downloaded = VoicePack(VoiceManifest.parse(packJson), io.github.jeelnadaa.waypoint.core.model.PackLocation.Files("/data/user/0/app/files/packs/voices/sergeant"))
        val d = VoiceDirector(downloaded, Lexicon.DEFAULT, Units.METRIC)
        val u = d.utteranceFor(GuidanceEvent(GuidanceEventType.DEPART))!!
        assertThat(u.clip).startsWith("/data/user/0/app/files/packs/voices/sergeant/clips/")
    }
}
