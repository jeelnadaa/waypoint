package io.github.jeelnadaa.waypoint

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.jeelnadaa.waypoint.core.themes.LexiconKeys
import io.github.jeelnadaa.waypoint.core.themes.ThemeManifest
import io.github.jeelnadaa.waypoint.core.themes.ThemeValidator
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test
import java.io.File

/** Every built-in theme pack must load and validate (AGENTS.md §5). */
class ThemePacksTest {
    private val root = File("src/main/assets/themes")
    private val packs = root.listFiles { f -> f.isDirectory }.orEmpty().sortedBy { it.name }

    @Test fun phaseOneWorldsShip() {
        assertThat(packs.map { it.name }).containsAtLeast("tactical", "street", "frontier")
    }

    @Test fun everyPackValidates() {
        packs.forEach { dir ->
            val manifest = ThemeManifest.parse(File(dir, "theme.json").readText())
            val errors = ThemeValidator.validate(manifest, dir.name, { File(dir, it).isFile })
            assertWithMessage(dir.name).that(errors).isEmpty()
        }
    }

    @Test fun everyPackRenamesAllCoreTerms() {
        packs.forEach { dir ->
            val manifest = ThemeManifest.parse(File(dir, "theme.json").readText())
            assertWithMessage(dir.name).that(manifest.lexicon.keys).containsExactlyElementsIn(LexiconKeys.ALL)
        }
    }

    @Test fun stylesAreGeneratedFromTheirTheme() {
        packs.forEach { dir ->
            val manifest = ThemeManifest.parse(File(dir, "theme.json").readText())
            val style = Json.parseToJsonElement(File(dir, manifest.style).readText()).jsonObject
            assertThat(style["metadata"]!!.jsonObject["theme"]!!.jsonPrimitive.content).isEqualTo(manifest.id)
            val background = style["layers"]!!.jsonArray.first().jsonObject["paint"]!!.jsonObject["background-color"]!!.jsonPrimitive.content
            assertWithMessage("${dir.name}: run tools/themegen/generate.py").that(background).isEqualTo(manifest.map.land)
            // Offline maps and themes must not depend on anything but the shared tile source.
            assertThat(style["sources"]!!.jsonObject.keys).containsExactly("openmaptiles")
        }
    }

    @Test fun displayFontsAreBundledWithTheirLicence() {
        packs.forEach { dir ->
            val fonts = File(dir, "fonts")
            assertWithMessage(dir.name).that(fonts.listFiles { f -> f.name.startsWith("OFL") }.orEmpty().toList()).isNotEmpty()
        }
    }
}
