package io.github.jeelnadaa.waypoint

import com.google.common.truth.Truth.assertWithMessage
import io.github.jeelnadaa.waypoint.core.voice.VoiceManifest
import io.github.jeelnadaa.waypoint.core.voice.VoiceValidator
import org.junit.Test
import java.io.File

/**
 * Every voice pack, built in (assets/voices) or downloadable (packs/voices), must load, validate and belong to a
 * world (AGENTS.md §5).
 */
class VoicePacksTest {
    private fun dirs(path: String) = File(path).listFiles { f -> f.isDirectory && !f.name.startsWith(".") }.orEmpty().toList()
    private val builtIn = dirs("src/main/assets/voices")
    private val packs = (builtIn + dirs("../packs/voices")).sortedBy { it.name }
    private val themes = (dirs("src/main/assets/themes") + dirs("../packs/themes")).map { it.name }.toSet()

    @Test fun everyPackValidates() {
        packs.forEach { dir ->
            val m = VoiceManifest.parse(File(dir, "voice.json").readText())
            assertWithMessage(dir.name).that(VoiceValidator.validate(m, dir.name) { File(dir, it).isFile }).isEmpty()
            m.theme?.let { assertWithMessage("${dir.name} theme").that(themes).contains(it) }
        }
    }

    @Test fun everyPackDocumentsWhereItsVoiceComesFrom() {
        packs.forEach { dir ->
            val source = File(dir, "SOURCE.md")
            assertWithMessage("${dir.name}/SOURCE.md").that(source.isFile).isTrue()
            assertWithMessage("${dir.name}/SOURCE.md").that(source.readText()).contains("not cloned")
        }
    }

    @Test fun everyThemeDefaultVoiceExistsOnceGenerated() {
        // A world may name a voice that is not generated yet: the phone voice covers it (SPEC.md §4 Phase 2).
        val names = packs.map { it.name }.toSet()
        (dirs("src/main/assets/themes") + dirs("../packs/themes")).forEach { dir ->
            val voice = Regex("\"defaultVoice\"\\s*:\\s*\"([a-z0-9-]+)\"").find(File(dir, "theme.json").readText())?.groupValues?.get(1)
            if (voice != null && voice in names) {
                val found = File("src/main/assets/voices/$voice/voice.json").isFile || File("../packs/voices/$voice/voice.json").isFile
                assertWithMessage(dir.name).that(found).isTrue()
            }
        }
    }

    @Test fun theDefaultWorldsVoiceIsBuiltIn() {
        // First run works offline: the default world (Tactical Ops) must not need a download to talk.
        assertWithMessage("built-in voices").that(builtIn.map { it.name }).contains("sergeant")
        assertWithMessage("no pack is both built in and downloadable").that(builtIn.map { it.name }.toSet() intersect dirs("../packs/voices").map { it.name }.toSet()).isEmpty()
    }

    @Test fun packsContainOnlyCleanOggClips() {
        packs.forEach { dir ->
            val clips = File(dir, "clips").listFiles().orEmpty()
            assertWithMessage("${dir.name} clips non-empty").that(clips).isNotEmpty()
            val stray = clips.filter { !it.isFile || it.extension.lowercase() != "ogg" }.map { it.name }
            assertWithMessage("${dir.name} stray files in clips/").that(stray).isEmpty()
            assertWithMessage("${dir.name} partial leftovers").that(dir.name.startsWith(".")).isFalse()
        }
    }
}
