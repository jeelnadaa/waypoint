package io.github.jeelnadaa.waypoint.core.themes

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Test

class LexiconAndValidatorTest {
    private val manifestJson = """
        {"schema":1,"id":"demo","name":"Demo","version":"1.0.0","fonts":{"display":"fonts/display.ttf"},
         "ui":{"dark":true,"surface":"#0B120E","surface2":"#16241C","onSurface":"#E3F5E9","onSurfaceDim":"#93B5A0",
               "accent":"#FFB020","onAccent":"#1A1000","line":"#24392C","border":"#2A4434"},
         "map":{"land":"#000000","water":"#000000","park":"#000000","building":"#000000","roadMinor":"#000000",
                "roadMajor":"#000000","highway":"#000000","highwayCasing":"#000000","label":"#ffffff","labelHalo":"#000000",
                "route":"#ff0000","routeCasing":"#000000","routeAlt":"#888888","player":"#ff0000","playerStroke":"#ffffff"},
         "lexicon":{"saved_places":{"one":"Waypoint","other":"Waypoints"},"home":"HQ"}}
    """.trimIndent()

    @Test fun lexiconRenamesAndFallsBack() {
        val lex = Lexicon(ThemeManifest.parse(manifestJson).lexicon)
        assertThat(lex.other("saved_places")).isEqualTo("Waypoints")
        assertThat(lex.one("saved_places")).isEqualTo("Waypoint")
        assertThat(lex.get("saved_places", 3)).isEqualTo("Waypoints")
        assertThat(lex.one("home")).isEqualTo("HQ")
        assertThat(lex.one("work")).isEqualTo("Work") // not renamed: default
        assertThat(Lexicon.DEFAULT.other("saved_places")).isEqualTo("Saved places")
    }

    @Test(expected = IllegalStateException::class)
    fun unknownKeyIsAProgrammingError() {
        Lexicon.DEFAULT.one("nope")
    }

    @Test fun validManifestPasses() {
        val m = ThemeManifest.parse(manifestJson)
        assertThat(ThemeValidator.validate(m, "demo", { true })).isEmpty()
    }

    @Test fun validatorCatchesMistakes() {
        val bad = manifestJson
            .replace("\"accent\":\"#FFB020\"", "\"accent\":\"orange\"")
            .replace("\"home\":\"HQ\"", "\"hom\":\"HQ\"")
        val m = ThemeManifest.parse(bad)
        val errors = ThemeValidator.validate(m, "other-folder", { it != "fonts/display.ttf" })
        assertThat(errors.joinToString("\n")).apply {
            contains("does not match folder")
            contains("ui.accent: invalid colour")
            contains("unknown key 'hom'")
            contains("missing file 'fonts/display.ttf'")
        }
    }

    @Test fun lowContrastIsRejected() {
        val m = ThemeManifest.parse(manifestJson.replace("\"onSurfaceDim\":\"#93B5A0\"", "\"onSurfaceDim\":\"#1C2E24\""))
        assertThat(ThemeValidator.validate(m, "demo", { true }).joinToString()).contains("onSurfaceDim on ui.surface contrast")
    }

    @Test fun colourParsing() {
        assertThat(ThemeColor.parse("#FFB020")).isEqualTo(0xFFFFB020.toInt())
        assertThat(ThemeColor.parse("#80000000")).isEqualTo(0x80000000.toInt())
        assertThat(ThemeColor.isValid("FFB020")).isFalse()
        assertThat(Json.parseToJsonElement(manifestJson).jsonObject.containsKey("lexicon")).isTrue()
    }

    @Test fun invalidTrafficColourIsRejected() {
        val badTraffic = manifestJson.replace(
            "\"playerStroke\":\"#ffffff\"",
            "\"playerStroke\":\"#ffffff\",\"traffic\":{\"free\":\"#00ff00\",\"moderate\":\"bad\",\"heavy\":\"#ff8800\",\"severe\":\"#ff0000\"}",
        )
        val errors = ThemeValidator.validate(ThemeManifest.parse(badTraffic), "demo", { true })
        assertThat(errors.joinToString("\n")).contains("map.traffic.moderate: invalid colour")
    }
}
