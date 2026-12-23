package io.github.jeelnadaa.waypoint.ui

import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import android.app.NotificationManager
import androidx.work.NetworkType
import io.github.jeelnadaa.waypoint.PIXEL_8
import io.github.jeelnadaa.waypoint.R
import io.github.jeelnadaa.waypoint.TestWaypointApp
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Maneuver
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteLeg
import io.github.jeelnadaa.waypoint.core.model.RouteStop
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.core.themes.Lexicon
import io.github.jeelnadaa.waypoint.core.voice.VoiceDirector
import io.github.jeelnadaa.waypoint.core.search.PlacesDb
import io.github.jeelnadaa.waypoint.update.DataUpdateWorker
import io.github.jeelnadaa.waypoint.update.DataUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.AfterClass
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream

/** The way it went wrong on a phone (0.1.70): places on it, newer ones on the release, and nothing said so. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestWaypointApp::class, qualifiers = PIXEL_8, sdk = [35])
class DataUpdateTest {
    @After fun reset() { files.clear(); slow = false }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (!condition()) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(10)
            check(System.currentTimeMillis() < end) { "timed out: $what" }
        }
    }

    @Test fun openingOfflineMapsFindsNewerPlacesAndTheButtonBringsThemInBothEditions() {
        files["places.json"] = """{"schema":1,"areas":[${area(20261222)}]}""".toByteArray()
        val vm = MainViewModel(ApplicationProvider.getApplicationContext())
        waitFor("the app") { vm.state.value.ready }
        vm.open(Screen.Offline)
        waitFor("the list") { vm.state.value.searchAreas.entries.isNotEmpty() }
        vm.installSearchArea(vm.state.value.searchAreas.entries.single())
        waitFor("places on the phone") { vm.state.value.searchAreas.entries.single().let { it.installedVersion == 20261222 && it.progress == null } }
        vm.open(Screen.Map)
        files["places.json"] = """{"schema":1,"areas":[${area(20261223)}]}""".toByteArray()
        assertThat(vm.state.value.dataUpdates.items).isEmpty()
        vm.open(Screen.Offline)
        waitFor("an update on offer") { vm.state.value.dataUpdates.items.isNotEmpty() }
        assertThat(vm.state.value.dataUpdates.items.single().kind).isEqualTo(DataUpdates.Kind.PLACES)

        vm.updateData()
        waitFor("the new places") { vm.state.value.searchAreas.entries.single().let { it.installedVersion == 20261223 && it.progress == null } }
        assertThat(vm.state.value.dataUpdates.items).isEmpty()
    }

    private fun startTrip(app: TestWaypointApp) {
        val a = GeoPoint(28.60, 77.20)
        val b = GeoPoint(28.61, 77.20)
        val leg = RouteLeg(listOf(a, b), 1112.0, 100.0, listOf(Maneuver(1, "", listOf("Janpath"), 0.0, 0.0, 0), Maneuver(4, "", listOf(""), 0.0, 0.0, 1)))
        app.graph.navigation.start(Route(listOf(leg), 1112.0, 100.0, TravelMode.DRIVE), listOf(RouteStop(a), RouteStop(b, "Fort")), TravelMode.DRIVE, Units.METRIC, VoiceDirector(null, Lexicon(emptyMap()), Units.METRIC))
    }

    /** Runs the updater as the background job does, letting the main thread go on. */
    private fun update(app: TestWaypointApp, free: Long = Long.MAX_VALUE, meanwhile: () -> Unit = {}): DataUpdater.Result {
        val result = CoroutineScope(Dispatchers.Default).async { DataUpdater(app.graph, { free }).run() }
        waitFor("the updater") {
            meanwhile()
            result.isCompleted
        }
        return runBlocking { result.await() }
    }

    @Test fun downloadsComeUpToDateByThemselvesUnlessSwitchedOffOrTheRoomIsShort() {
        val app = ApplicationProvider.getApplicationContext<TestWaypointApp>()
        val areas = app.graph.searchAreas
        fun version() = areas.state.value.entries.single().installedVersion
        files["places.json"] = """{"schema":1,"areas":[${area(20261222)}]}""".toByteArray()
        assertThat(update(app).done.items).isEmpty() // nothing on the phone: nothing is fetched
        assertThat(version()).isNull()
        areas.install(areas.state.value.entries.single().area)
        waitFor("places on the phone") { version() == 20261222 }

        files["places.json"] = """{"schema":1,"areas":[${area(20261223)}]}""".toByteArray()
        assertThat(update(app, free = DataUpdater.RESERVE).done.items).isEmpty()
        runBlocking { app.graph.settings.setAutoDownloadUpdates(false) }
        assertThat(update(app)).isEqualTo(DataUpdater.Result())
        assertThat(version()).isEqualTo(20261222)

        runBlocking { app.graph.settings.setAutoDownloadUpdates(true) }
        val result = update(app)
        assertThat(result.done.items.map { it.kind }).containsExactly(DataUpdates.Kind.PLACES)
        assertThat(version()).isEqualTo(20261223)

        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        DataUpdateWorker.notify(app, result.done)
        val shown = Shadows.shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.last()
        assertThat(shown.extras.getString("android.title")).isEqualTo(app.getString(R.string.data_updated))
        assertThat(shown.extras.getString("android.text")).isEqualTo(app.getString(R.string.offline_search))
    }

    @Test fun aTripStopsTheUpdateAndItCarriesOnLater() {
        val app = ApplicationProvider.getApplicationContext<TestWaypointApp>()
        val areas = app.graph.searchAreas
        files["places.json"] = """{"schema":1,"areas":[${area(20261222)}]}""".toByteArray()
        areas.refresh()
        waitFor("the list") { areas.state.value.entries.isNotEmpty() }
        areas.install(areas.state.value.entries.single().area)
        waitFor("places on the phone") { areas.state.value.installed.isNotEmpty() }
        files["places.json"] = """{"schema":1,"areas":[${area(20261223)}]}""".toByteArray()

        slow = true
        val stopped = update(app) { if (areas.state.value.entries.single().progress != null && app.graph.navigation.state.value == null) startTrip(app) }
        assertThat(stopped).isEqualTo(DataUpdater.Result(again = true))
        waitFor("the download to end") { areas.state.value.entries.single().progress == null }
        assertThat(areas.state.value.entries.single().let { it.installedVersion to it.error }).isEqualTo(20261222 to null)
        slow = false
        assertThat(update(app)).isEqualTo(DataUpdater.Result(again = true)) // still on the way
        app.graph.navigation.stop()
        assertThat(update(app).done.items).hasSize(1)
        assertThat(carriedOn).isTrue()
    }

    @Test fun theJobWaitsForWifiAndACharger() {
        val c = DataUpdateWorker.request().workSpec.constraints
        assertThat(c.requiredNetworkType).isEqualTo(NetworkType.UNMETERED)
        assertThat(c.requiresCharging()).isTrue()
    }

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    private fun area(version: Int): String {
        val db = kotlin.random.Random(version).nextBytes(20_000)
        val gz = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(db) } }.toByteArray()
        val name = "places-india-$version.db.gz.00"
        files.keys.removeAll { it.startsWith("places-india-") }
        files[name] = gz
        return """{"id":"india","name":"India","bbox":[68,6,98,36],"version":$version,"format":${PlacesDb.FORMAT},"size":${db.size},"sha256":"${sha(db)}",
            "parts":[{"file":"$name","size":${gz.size},"sha256":"${sha(gz)}"}]}"""
    }

    companion object {
        @Volatile private var slow = false
        @Volatile private var carriedOn = false
        private val files = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()
        private val server = MockWebServer()

        @BeforeClass @JvmStatic fun start() {
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest) =
                    files[request.url.pathSegments.last()]?.let { f ->
                        val from = request.headers["Range"]?.removePrefix("bytes=")?.removeSuffix("-")?.toInt()
                        if (from != null) carriedOn = true
                        MockResponse.Builder().code(if (from == null) 200 else 206).body(Buffer().write(f, from ?: 0, f.size - (from ?: 0)))
                            .apply { if (slow && f.size > 2_000) throttleBody(500, 200, java.util.concurrent.TimeUnit.MILLISECONDS) }.build()
                    } ?: MockResponse(404)
            }
            server.start()
            TestWaypointApp.listServer = server.url("/").toString().trimEnd('/')
        }

        @AfterClass @JvmStatic fun stop() {
            TestWaypointApp.listServer = null
            server.close()
        }
    }
}
