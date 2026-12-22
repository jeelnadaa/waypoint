package io.github.jeelnadaa.waypoint.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.jeelnadaa.waypoint.PIXEL_8
import io.github.jeelnadaa.waypoint.TestWaypointApp
import io.github.jeelnadaa.waypoint.core.designsystem.WaypointTheme
import io.github.jeelnadaa.waypoint.core.location.HeadingSource
import io.github.jeelnadaa.waypoint.core.location.HeadingState
import io.github.jeelnadaa.waypoint.core.location.LocationFix
import io.github.jeelnadaa.waypoint.core.location.PlayerState
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Maneuver
import io.github.jeelnadaa.waypoint.core.model.Place
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteLeg
import io.github.jeelnadaa.waypoint.core.model.RouteStop
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.core.themes.ThemeRepository
import io.github.jeelnadaa.waypoint.core.designsystem.toTokens
import io.github.jeelnadaa.waypoint.core.voice.Utterance
import io.github.jeelnadaa.waypoint.core.voice.VoiceDirector
import io.github.jeelnadaa.waypoint.core.voice.VoiceRepository
import io.github.jeelnadaa.waypoint.ui.home.TripOverlay
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File

/**
 * Not a check: draws the app's trip screens in all eleven worlds for the landing page and the film, on black and on white so
 * site/tools/layers.py can cut them out and lay them over a moving map. Runs only when WAYPOINT_SITE_LAYERS names a folder.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestWaypointApp::class, qualifiers = PIXEL_8, sdk = [35])
class SiteLayers {
    @get:Rule val compose = createComposeRule()

    private fun waitFor(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!condition()) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(10)
            check(System.currentTimeMillis() < end) { "timed out" }
        }
    }

    @Test fun drawTripScreens() {
        val out = System.getenv("WAYPOINT_SITE_LAYERS")
        assumeTrue(out != null)
        val app = ApplicationProvider.getApplicationContext<TestWaypointApp>()
        val vm = MainViewModel(app)
        waitFor { vm.state.value.ready && vm.state.value.tokensByTheme.size >= 3 }
        vm.selectWorld("tactical", finish = true)
        waitFor { vm.state.value.theme?.id == "tactical" }

        // Connaught Place to India Gate, New Delhi: the route the site drives.
        val points = LINE.split(";").map { it.split(",").let { (a, b) -> GeoPoint(a.toDouble(), b.toDouble()) } }
        fun turn(type: Int, at: Int, street: String) = Maneuver(type, "", listOf(street), 0.0, 0.0, at)
        val turns = listOf(turn(1, 0, "Outer Circle"), turn(15, 26, "Radial Road 1"), turn(10, 81, "Sansad Marg"), turn(15, 120, "Tolstoy Marg"), turn(10, 143, "Janpath"), turn(15, 241, "Kartavya Path"), turn(4, points.lastIndex, ""))
        val route = Route(listOf(RouteLeg(points, 5_390.0, 960.0, turns)), 5_390.0, 960.0, TravelMode.DRIVE)
        val gate = Place("gate", "India Gate", points.last())
        app.graph.navigation.start(route, listOf(RouteStop(points.first()), RouteStop(points.last(), "India Gate")), TravelMode.DRIVE, Units.METRIC, VoiceDirector(null, vm.state.value.tokens.lexicon, Units.METRIC))
        var time = 1L
        fun drive(from: Int, to: Int) = (from..to).forEach { app.graph.navigation.onFix(LocationFix(points[it], 5f, null, 13.0, 0.0, time++ * 4_000)) }
        drive(0, 229)
        waitFor { vm.state.value.nav?.guidance?.next?.maneuver?.streetNames?.firstOrNull() == "Kartavya Path" }
        val trip = MapMode.Trip(listOf(PlanStop(null), PlanStop(gate)))

        val worlds = runBlocking { ThemeRepository(app.assets, 999, File("../packs/themes")).all() }
        val voices = runBlocking { VoiceRepository(app.assets, File("../packs/voices")).all() }
        val player = PlayerState(LocationFix(points[229], 5f, 180.0, 11.7, 0.0, 1), HeadingState(180.0, HeadingSource.entries.first(), 30.0, false))
        var tokens by mutableStateOf(vm.state.value.tokens)
        var says by mutableStateOf<Utterance?>(null)
        var back by mutableStateOf(Color.Black)
        compose.setContent {
            val s by vm.state.collectAsState()
            WaypointTheme(tokens) { Box(Modifier.fillMaxSize().background(back)) { TripOverlay(s.copy(subtitle = says, tokens = tokens, nav = s.nav?.run { copy(result = result?.let { r -> r.copy(trip = r.trip.copy(seconds = 960)) }) }), player, trip, vm) } }
        }
        fun draw(name: String, line: (io.github.jeelnadaa.waypoint.core.voice.VoicePack) -> String?) = worlds.forEach { world ->
            tokens = world.toTokens(app.assets)
            val voice = voices.first { it.id == world.manifest.defaultVoice }
            says = line(voice)?.let { Utterance(it, null, voice.manifest.name) }
            for ((shade, color) in listOf("black" to Color.Black, "white" to Color.White)) {
                back = color
                compose.waitForIdle()
                compose.onRoot().captureRoboImage("$out/${world.id}-$name-$shade.png")
            }
        }
        draw("drive") { null }
        draw("voice") { v -> v.clips("reroute", "now").firstOrNull()?.text }
        drive(230, points.lastIndex)
        waitFor { vm.state.value.nav?.result != null }
        draw("arrive") { v -> v.clips("arrive", "now").firstOrNull()?.text }
        vm.endTrip()
    }

    private companion object {
        const val LINE =
        "28.63186,77.22283;28.63151,77.22262;28.63141,77.22256;28.63125,77.22243;28.63101,77.22227;28.63087,77.22213;28.63082,77.22207;28.63066,77.22189;28.63061,77.22182;28.63055,77.22175;" +
        "28.63046,77.22162;28.63044,77.22159;28.63042,77.22157;28.63029,77.22141;28.63021,77.22123;28.63013,77.22104;28.63008,77.22092;28.63006,77.22086;28.63005,77.22082;28.63000,77.22065;" +
        "28.62997,77.22053;28.62992,77.22020;28.62991,77.22008;28.62989,77.21987;28.62988,77.21980;28.62988,77.21977;28.62989,77.21949;28.63008,77.21950;28.63017,77.21950;28.63023,77.21951;" +
        "28.63062,77.21953;28.63069,77.21953;28.63110,77.21956;28.63132,77.21957;28.63141,77.21957;28.63145,77.21957;28.63159,77.21958;28.63163,77.21958;28.63168,77.21939;28.63175,77.21920;" +
        "28.63187,77.21897;28.63196,77.21885;28.63211,77.21868;28.63226,77.21857;28.63222,77.21848;28.63213,77.21825;28.63211,77.21821;28.63210,77.21820;28.63205,77.21807;28.63190,77.21774;" +
        "28.63183,77.21758;28.63168,77.21728;28.63158,77.21708;28.63153,77.21697;28.63143,77.21674;28.63133,77.21654;28.63117,77.21620;28.63113,77.21610;28.63080,77.21630;28.63074,77.21633;" +
        "28.63073,77.21635;28.63072,77.21637;28.63073,77.21641;28.63078,77.21652;28.63078,77.21654;28.63077,77.21656;28.63075,77.21658;28.63071,77.21663;28.63068,77.21663;28.63065,77.21663;" +
        "28.63063,77.21661;28.63054,77.21649;28.63050,77.21647;28.63046,77.21648;28.63042,77.21650;28.63022,77.21672;28.62993,77.21705;28.62968,77.21681;28.62956,77.21693;28.62937,77.21712;" +
        "28.63008,77.21767;28.63012,77.21770;28.63007,77.21779;28.63006,77.21778;28.63001,77.21774;28.62934,77.21727;28.62907,77.21772;28.62901,77.21805;28.62898,77.21852;28.62899,77.21912;" +
        "28.62898,77.21942;28.62959,77.21947;28.62989,77.21949;28.62991,77.21931;28.62992,77.21924;28.62997,77.21896;28.63004,77.21868;28.63013,77.21841;28.63018,77.21828;28.63022,77.21819;" +
        "28.63022,77.21812;28.63022,77.21806;28.63020,77.21799;28.63018,77.21793;28.63015,77.21787;28.63011,77.21782;28.63007,77.21779;28.63006,77.21778;28.63001,77.21774;28.62934,77.21727;" +
        "28.62927,77.21722;28.62888,77.21694;28.62840,77.21657;28.62828,77.21648;28.62746,77.21581;28.62719,77.21559;28.62709,77.21558;28.62701,77.21559;28.62695,77.21561;28.62689,77.21565;" +
        "28.62683,77.21570;28.62670,77.21585;28.62665,77.21588;28.62661,77.21589;28.62632,77.21591;28.62627,77.21592;28.62622,77.21594;28.62618,77.21595;28.62611,77.21603;28.62603,77.21621;" +
        "28.62598,77.21642;28.62595,77.21660;28.62596,77.21684;28.62600,77.21706;28.62608,77.21730;28.62620,77.21758;28.62632,77.21786;28.62637,77.21798;28.62641,77.21812;28.62644,77.21821;" +
        "28.62644,77.21827;28.62644,77.21903;28.62644,77.21926;28.62643,77.21936;28.62631,77.21934;28.62621,77.21933;28.62601,77.21932;28.62554,77.21930;28.62540,77.21929;28.62467,77.21924;" +
        "28.62461,77.21924;28.62447,77.21923;28.62434,77.21922;28.62426,77.21922;28.62410,77.21921;28.62311,77.21915;28.62246,77.21911;28.62206,77.21908;28.62155,77.21905;28.62129,77.21904;" +
        "28.62072,77.21901;28.62041,77.21898;28.62039,77.21907;28.62035,77.21916;28.62031,77.21923;28.62025,77.21930;28.62020,77.21935;28.62014,77.21939;28.62007,77.21942;28.62001,77.21945;" +
        "28.61994,77.21946;28.61988,77.21946;28.61981,77.21946;28.61974,77.21944;28.61967,77.21942;28.61961,77.21938;28.61955,77.21934;28.61950,77.21928;28.61947,77.21924;28.61944,77.21920;" +
        "28.61941,77.21916;28.61939,77.21910;28.61937,77.21904;28.61935,77.21898;28.61931,77.21895;28.61922,77.21892;28.61903,77.21891;28.61895,77.21890;28.61867,77.21887;28.61830,77.21883;" +
        "28.61758,77.21878;28.61710,77.21875;28.61703,77.21875;28.61690,77.21874;28.61681,77.21876;28.61678,77.21878;28.61675,77.21881;28.61671,77.21883;28.61667,77.21883;28.61664,77.21882;" +
        "28.61660,77.21881;28.61658,77.21878;28.61656,77.21876;28.61655,77.21873;28.61655,77.21869;28.61655,77.21866;28.61655,77.21862;28.61657,77.21859;28.61659,77.21857;28.61664,77.21843;" +
        "28.61667,77.21826;28.61671,77.21820;28.61673,77.21826;28.61675,77.21843;28.61676,77.21851;28.61677,77.21858;28.61679,77.21859;28.61680,77.21861;28.61681,77.21865;28.61681,77.21870;" +
        "28.61680,77.21874;28.61678,77.21878;28.61675,77.21881;28.61671,77.21883;28.61667,77.21883;28.61664,77.21882;28.61660,77.21881;28.61658,77.21878;28.61656,77.21876;28.61655,77.21873;" +
        "28.61648,77.21872;28.61642,77.21871;28.61634,77.21870;28.61631,77.21870;28.61586,77.21868;28.61540,77.21865;28.61517,77.21864;28.61468,77.21861;28.61429,77.21859;28.61373,77.21855;" +
        "28.61353,77.21853;28.61345,77.21853;28.61316,77.22477;28.61315,77.22485"
    }
}
