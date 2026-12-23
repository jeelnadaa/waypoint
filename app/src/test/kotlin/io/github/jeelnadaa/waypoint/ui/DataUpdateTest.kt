package io.github.jeelnadaa.waypoint.ui

import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.PIXEL_8
import io.github.jeelnadaa.waypoint.TestWaypointApp
import io.github.jeelnadaa.waypoint.core.search.PlacesDb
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
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream

/** The way it went wrong on a phone (0.1.70): places on it, newer ones on the release, and nothing said so. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestWaypointApp::class, qualifiers = PIXEL_8, sdk = [35])
class DataUpdateTest {
    @After fun reset() { files.clear() }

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

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    private fun area(version: Int): String {
        val db = ByteArray(20_000) { (it * version % 251).toByte() }
        val gz = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(db) } }.toByteArray()
        val name = "places-india-$version.db.gz.00"
        files.keys.removeAll { it.startsWith("places-india-") }
        files[name] = gz
        return """{"id":"india","name":"India","bbox":[68,6,98,36],"version":$version,"format":${PlacesDb.FORMAT},"size":${db.size},"sha256":"${sha(db)}",
            "parts":[{"file":"$name","size":${gz.size},"sha256":"${sha(gz)}"}]}"""
    }

    companion object {
        private val files = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()
        private val server = MockWebServer()

        @BeforeClass @JvmStatic fun start() {
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest) =
                    files[request.url.pathSegments.last()]?.let { MockResponse.Builder().body(Buffer().write(it)).build() } ?: MockResponse(404)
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
