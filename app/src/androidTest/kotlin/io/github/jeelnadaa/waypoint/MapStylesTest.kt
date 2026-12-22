package io.github.jeelnadaa.waypoint

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.jeelnadaa.waypoint.core.map.CameraRequest
import io.github.jeelnadaa.waypoint.core.map.FollowMode
import io.github.jeelnadaa.waypoint.core.map.JamLine
import io.github.jeelnadaa.waypoint.core.map.MapMarker
import io.github.jeelnadaa.waypoint.core.map.MapPlace
import io.github.jeelnadaa.waypoint.core.map.MapRoute
import io.github.jeelnadaa.waypoint.core.map.MarkerKind
import io.github.jeelnadaa.waypoint.core.map.PlayerMarker
import io.github.jeelnadaa.waypoint.core.map.WaypointMap
import io.github.jeelnadaa.waypoint.core.map.overlayColors
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.IncidentKind
import io.github.jeelnadaa.waypoint.core.model.JamLevel
import io.github.jeelnadaa.waypoint.core.model.TrafficIncident
import io.github.jeelnadaa.waypoint.core.themes.ThemePack
import io.github.jeelnadaa.waypoint.core.themes.ThemeRepository
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

/** Every world, by day and by night, on the real map engine with real tiles: central Delhi, a route, a jam and shops. */
@RunWith(AndroidJUnit4::class)
class MapStylesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private data class Scene(val pack: ThemePack, val night: Boolean, val zoom: Double, val center: GeoPoint)

    private val gate = GeoPoint(28.6129, 77.2295)
    private val place = GeoPoint(28.6315, 77.2190)
    private val route = listOf(GeoPoint(28.6129, 77.2275), GeoPoint(28.61335, 77.2205), GeoPoint(28.6139, 77.2120), GeoPoint(28.6143, 77.2050))

    /** Built-in worlds from the app; the downloadable ones laid out the way the installer does it. */
    private fun worlds(): List<ThemePack> {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val home = File(instrumentation.targetContext.cacheDir, "worlds").apply { deleteRecursively() }
        val assets = instrumentation.context.assets
        fun copy(from: String, to: File) {
            val inside = assets.list(from).orEmpty()
            if (inside.isNotEmpty()) return inside.forEach { copy("$from/$it", File(to, it)) }
            to.parentFile!!.mkdirs()
            assets.open(from).use { i -> to.outputStream().use { i.copyTo(it) } }
        }
        listOf("neon", "blockworld", "retro", "fantasy", "ashlands", "inkblade", "deeporbit", "blacktide").forEach { id ->
            val dir = File(home, id)
            copy(id, dir)
            dir.listFiles().orEmpty().filter { it.name.startsWith("style") }
                .forEach { it.writeText(it.readText().replace("wp-pack://", "file://${dir.absolutePath}/")) }
        }
        return runBlocking { ThemeRepository(instrumentation.targetContext.assets, 9_999, home).all() }
    }

    private fun shops(): List<MapPlace> {
        val rows = JSONArray(InstrumentationRegistry.getInstrumentation().context.assets.open("places-delhi.json").use { it.readBytes().decodeToString() })
        return (0 until rows.length()).map { i -> rows.getJSONArray(i).run { MapPlace("$i", getString(0), getString(1), GeoPoint(getDouble(2), getDouble(3)), getInt(4)) } }
    }

    private fun arrived(styleUri: String, center: GeoPoint, zoom: Double): Boolean {
        var there = false
        Shots.mapView(compose.activity.window.decorView)?.getMapAsync { m ->
            val at = m.cameraPosition
            val target = at.target
            there = m.style?.isFullyLoaded == true && m.style?.uri == styleUri && target != null &&
                abs(target.latitude - center.lat) < 1e-4 && abs(target.longitude - center.lon) < 1e-4 && abs(at.zoom - zoom) < 0.05
        }
        return there
    }

    @Test fun everyWorldDrawsOnTheRealEngine() {
        Shots.needInternet()
        val worlds = worlds()
        check(worlds.size == 11) { "worlds: ${worlds.map { it.id }}" }
        val shops = shops()
        Shots.shell("logcat -c")
        var scene by mutableStateOf(Scene(worlds.first(), false, 16.3, place))
        var token = 0L
        compose.setContent {
            val s = scene
            val drive = s.center == gate
            WaypointMap(
                styleUri = s.pack.styleUriFor(s.night), colors = s.pack.overlayColors(s.night),
                player = PlayerMarker(if (drive) route.first() else GeoPoint(28.6311, 77.2182), 12f, if (drive) 275.0 else 30.0, 40.0),
                routes = if (drive) {
                    listOf(
                        MapRoute(route, primary = true, jams = listOf(JamLine(route.subList(1, 3), JamLevel.HEAVY))),
                        MapRoute(listOf(route[0], GeoPoint(28.6175, 77.2230), GeoPoint(28.6190, 77.2120), route[3]), primary = false, index = 1, callout = "4 min faster", calloutPoint = GeoPoint(28.6185, 77.2170), faster = true),
                    )
                } else emptyList(),
                markers = if (drive) listOf(MapMarker("d", route.last(), MarkerKind.DESTINATION)) else listOf(MapMarker("s", GeoPoint(28.6328, 77.2197), MarkerKind.SAVED)),
                follow = FollowMode.NONE, cameraRequest = CameraRequest.Center(s.center, s.zoom, ++token), initialCenter = s.center, initialZoom = s.zoom,
                contentPadding = PaddingValues(0.dp), onMapClick = {}, onMapLongClick = {}, onCameraIdle = {}, onUserGesture = {},
                places = if (drive) emptyList() else shops,
                incidents = if (drive) listOf(TrafficIncident("i", IncidentKind.ROADWORKS, route[2], "Road works")) else emptyList(),
                modifier = Modifier.fillMaxSize(),
            )
        }
        val late = mutableListOf<String>()
        val pictures = mutableMapOf<String, Int>()
        for (pack in worlds) for (night in listOf(false, true)) for ((center, zoom) in listOf(place to 16.3, gate to 14.6)) {
            compose.runOnUiThread { scene = Scene(pack, night, zoom, center) }
            val name = "map_${pack.id}_${if (night) "night" else "day"}_${if (center == gate) "drive" else "streets"}"
            // The new world, then the camera flight. A slow machine needs longer than the flight takes, so look where the camera is.
            repeat(30) { compose.mainClock.advanceTimeByFrame() }
            val started = android.os.SystemClock.uptimeMillis()
            compose.waitUntil("$name: the map got there", 30_000) {
                android.os.SystemClock.uptimeMillis() - started > 1_500 && compose.runOnUiThread { arrived(pack.styleUriFor(night), center, zoom) }
            }
            if (!Shots.awaitMap({ compose.activity.window.decorView })) late += name
            pictures[name] = Shots.take(name)
        }
        // The engine reports a broken layer, expression or picture only in its log.
        val complaints = Shots.shell("logcat -d").lines().filter { "Mbgl" in it && (" E " in it || "ParseStyle" in it) }
            // Said now and then while one style replaces another. ThemePacksTest checks every dash pattern itself.
            .filterNot { "dasharray requires at least two" in it }.distinctBy { it.substringAfter("Mbgl") }
        check(complaints.none { "ParseStyle" in it }) { complaints.take(10).joinToString("\n") }
        println("map log: ${complaints.take(20)}; still loading: $late")
        check(pictures.values.toSet().size == pictures.size) { "worlds that look the same: ${pictures.entries.groupBy { it.value }.values.filter { it.size > 1 }.map { g -> g.map { it.key } }}" }
        check(late.size < 6) { "maps that never finished: $late" }
    }
}
