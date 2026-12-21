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

/** Every built-in AND downloadable theme pack must load and validate (AGENTS.md §5). */
class ThemePacksTest {
    private val builtIn = File("src/main/assets/themes").listFiles { f -> f.isDirectory }.orEmpty().sortedBy { it.name }
    private val downloadable = File("../packs/themes").listFiles { f -> f.isDirectory }.orEmpty().sortedBy { it.name }
    private val packs = (builtIn + downloadable).sortedBy { it.name }

    @Test fun phaseOneWorldsShip() {
        assertThat(builtIn.map { it.name }).containsAtLeast("tactical", "street", "frontier")
        assertThat(downloadable.map { it.name }).containsAtLeast("neon", "blockworld", "retro", "fantasy")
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
            val layers = style["layers"]!!.jsonArray
            val background = layers.first().jsonObject["paint"]!!.jsonObject["background-color"]!!.jsonPrimitive.content
            assertWithMessage("${dir.name}: run tools/themegen/generate.py").that(background).isEqualTo(manifest.map.land)
            // Offline maps and themes must not depend on anything but the shared tile source.
            assertThat(style["sources"]!!.jsonObject.keys).containsExactly("openmaptiles")
            // Surrounding labels across zoom levels must be present.
            val ids = layers.map { it.jsonObject["id"]!!.jsonPrimitive.content }.toSet()
            assertWithMessage("${dir.name} zoom-tiered labels").that(ids).containsAtLeast(
                "place-continent", "place-country", "place-state", "place-city", "place-town",
                "place-suburb", "place-village", "place-neighbourhood", "road-name-major",
                "road-name-minor", "road-ref-shield", "poi-major", "poi-mid", "poi-minor",
                "poi-shop", "poi-shop-dot", "housenumber",
                "aerodrome-label", "park-name", "mountain-peak", "water-name-point", "water-name-line",
            )
            assertWithMessage("${dir.name} tappable layers exist").that(ids)
                .containsAtLeastElementsIn(io.github.jeelnadaa.waypoint.core.map.TrafficConfig.TAPPABLE_LAYERS)
            assertWithMessage("${dir.name} traffic palette").that(manifest.map.traffic).isNotNull()
            // Validate declared day/night style variants.
            listOfNotNull(manifest.variants?.day, manifest.variants?.night).forEach { variantFile ->
                val vStyle = Json.parseToJsonElement(File(dir, variantFile).readText()).jsonObject
                assertThat(vStyle["metadata"]!!.jsonObject["theme"]!!.jsonPrimitive.content).isEqualTo(manifest.id)
                assertThat(vStyle["sources"]!!.jsonObject.keys).containsExactly("openmaptiles")
            }
        }
    }

    @Test fun displayFontsAreBundledWithTheirLicence() {
        packs.forEach { dir ->
            val fonts = File(dir, "fonts")
            assertWithMessage(dir.name).that(fonts.listFiles { f -> f.name.startsWith("OFL") }.orEmpty().toList()).isNotEmpty()
        }
    }
}
