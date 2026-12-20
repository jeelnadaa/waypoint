package io.github.jeelnadaa.waypoint

import com.google.common.truth.Truth.assertWithMessage
import io.github.jeelnadaa.waypoint.core.voice.VoiceManifest
import io.github.jeelnadaa.waypoint.core.voice.VoiceValidator
import org.junit.Test
import java.io.File

/** Every bundled voice pack must load, validate and belong to a bundled world (AGENTS.md §5). */
class VoicePacksTest {
    private val packs = File("src/main/assets/voices").listFiles { f -> f.isDirectory && !f.name.startsWith(".") }.orEmpty().sortedBy { it.name }
    private val themes = File("src/main/assets/themes").listFiles { f -> f.isDirectory }.orEmpty().map { it.name }.toSet()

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
        File("src/main/assets/themes").listFiles { f -> f.isDirectory }.orEmpty().forEach { dir ->
            val voice = Regex("\"defaultVoice\"\\s*:\\s*\"([a-z0-9-]+)\"").find(File(dir, "theme.json").readText())?.groupValues?.get(1)
            if (voice != null && voice in names) assertWithMessage(dir.name).that(File("src/main/assets/voices/$voice/voice.json").isFile).isTrue()
        }
    }
}
