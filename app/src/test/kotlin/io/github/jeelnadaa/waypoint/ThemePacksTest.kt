package io.github.jeelnadaa.waypoint

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.jeelnadaa.waypoint.core.themes.Contrast
import io.github.jeelnadaa.waypoint.core.themes.LexiconKeys
import io.github.jeelnadaa.waypoint.core.themes.ThemeColor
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
        assertThat(downloadable.map { it.name }).containsAtLeast("neon", "blockworld", "retro", "fantasy", "ashlands", "inkblade", "deeporbit", "blacktide")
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
            // "places" and "results" are filled by the app itself.
            assertThat(style["sources"]!!.jsonObject.keys).containsExactly("omt", "buildings", "terrain", "places", "results")
            assertThat(style["sources"]!!.jsonObject["buildings"]!!.jsonObject["tiles"]!!.jsonArray.single().jsonPrimitive.content)
                .isEqualTo(io.github.jeelnadaa.waypoint.core.map.TileServer.BUILDINGS)
            // Surrounding labels across zoom levels must be present.
            val ids = layers.map { it.jsonObject["id"]!!.jsonPrimitive.content }.toSet()
            assertWithMessage("${dir.name} zoom-tiered labels").that(ids).containsAtLeast(
                "place-continent", "place-country", "place-state", "place-city", "place-town",
                "place-suburb", "place-village", "place-small", "road-name-major",
                "road-name", "road-name-small", "shield-national", "shield-state", "oneway", "housenumber",
                "airport", "park-name", "peak", "water-name", "water-name-line", "building-3d", "hills",
                "metro", "tunnel", "bridge-highway", "building-more", "building-more-3d", "water-seasonal", "road-unpaved", "aeroway-ref", "poi-places", "poi-all", "poi-results",
            )
            assertWithMessage("${dir.name} places can be tapped")
                .that(ids.count(io.github.jeelnadaa.waypoint.core.map.TrafficConfig::isTappable)).isAtLeast(8)
            // Every badge on the map needs its picture, at both densities.
            listOf("sprite.json", "sprite.png", "sprite@2x.json", "sprite@2x.png").forEach { assertWithMessage("${dir.name}/$it").that(File(dir, it).isFile).isTrue() }
            assertWithMessage("${dir.name} traffic palette").that(manifest.map.traffic).isNotNull()
            // Validate declared day/night style variants.
            listOfNotNull(manifest.variants?.day, manifest.variants?.night).forEach { variantFile ->
                val vStyle = Json.parseToJsonElement(File(dir, variantFile).readText()).jsonObject
                assertThat(vStyle["metadata"]!!.jsonObject["theme"]!!.jsonPrimitive.content).isEqualTo(manifest.id)
                assertThat(vStyle["sources"]!!.jsonObject.keys).containsExactly("omt", "buildings", "terrain", "places", "results")
            }
        }
    }

    /** The map engine draws a pattern with fewer than two lengths as a plain line and only says so in its log. */
    @Test fun dashedLinesHaveADashAndAGap() {
        packs.forEach { dir ->
            dir.listFiles { f -> f.name.startsWith("style") && f.extension == "json" }.orEmpty().forEach { f ->
                val dashes = Json.parseToJsonElement(f.readText()).jsonObject["layers"]!!.jsonArray
                    .mapNotNull { it.jsonObject["paint"]?.jsonObject?.get("line-dasharray")?.jsonArray }
                assertWithMessage("${dir.name}/${f.name}").that(dashes).isNotEmpty()
                dashes.forEach { d -> assertWithMessage("${dir.name}/${f.name} $d").that(d.count { it.jsonPrimitive.content.toDouble() > 0 }).isAtLeast(2) }
            }
            val map = Json.parseToJsonElement(File(dir, "theme.json").readText()).jsonObject["map"]!!.jsonObject
            map["routeDash"]?.jsonArray?.let { assertWithMessage(dir.name).that(it.size).isAtLeast(2) }
        }
    }

    @Test fun displayFontsAreBundledWithTheirLicence() {
        packs.forEach { dir ->
            val fonts = File(dir, "fonts")
            assertWithMessage(dir.name).that(fonts.listFiles { f -> f.name.startsWith("OFL") }.orEmpty().toList()).isNotEmpty()
        }
    }

    /** Names on the map against their outline, by day and by night: the outline is what makes them readable over roads. */
    @Test fun everyNameOnTheMapCanBeRead() {
        packs.forEach { dir ->
            dir.listFiles { f -> f.name.startsWith("style") && f.extension == "json" }.orEmpty().forEach { f ->
                var checked = 0
                Json.parseToJsonElement(f.readText()).jsonObject["layers"]!!.jsonArray.forEach { layer ->
                    val paint = layer.jsonObject["paint"]?.jsonObject ?: return@forEach
                    val ink = (paint["text-color"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: return@forEach
                    val halo = (paint["text-halo-color"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: return@forEach
                    if (!ThemeColor.isValid(ink) || !ThemeColor.isValid(halo)) return@forEach
                    checked++
                    assertWithMessage("${dir.name}/${f.name} ${layer.jsonObject["id"]}").that(Contrast.ratio(ThemeColor.parse(ink), ThemeColor.parse(halo))).isAtLeast(5.9)
                }
                assertWithMessage("${dir.name}/${f.name}").that(checked).isAtLeast(8)
            }
        }
    }

    @Test fun panelsCanBeReadOnBothOfTheirGrounds() {
        packs.forEach { dir ->
            val ui = ThemeManifest.parse(File(dir, "theme.json").readText()).ui
            for (ground in listOf(ui.surface, ui.surface2)) for (ink in listOf(ui.onSurface, ui.onSurfaceDim, ui.accent)) {
                assertWithMessage("${dir.name}: $ink on $ground").that(Contrast.ratio(ThemeColor.parse(ink), ThemeColor.parse(ground))).isAtLeast(if (ink == ui.accent) 3.0 else 4.5)
            }
        }
    }
}
