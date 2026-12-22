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
import io.github.jeelnadaa.waypoint.core.map.BaseMap
import io.github.jeelnadaa.waypoint.core.map.CameraRequest
import io.github.jeelnadaa.waypoint.core.map.FollowMode
import io.github.jeelnadaa.waypoint.core.map.MapPart
import io.github.jeelnadaa.waypoint.core.map.OfflineTilesState
import io.github.jeelnadaa.waypoint.core.map.TileServer
import io.github.jeelnadaa.waypoint.core.map.WaypointMap
import io.github.jeelnadaa.waypoint.core.map.overlayColors
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.themes.ThemeRepository
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.offline.OfflineManager
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * A downloaded country draws on the real map engine without internet: streets from its base map, houses from its
 * building squares. The files are small pieces of the real India downloads (Indore). Only letters may come from outside.
 */
@RunWith(AndroidJUnit4::class)
class OfflineCountryTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext.applicationContext as WaypointApp
    private val home get() = File(app.cacheDir, "offline-country")
    private val center = GeoPoint(22.7240, 75.8870)

    @After fun giveTheMapItsConnectionBack() {
        HttpRequestUtil.setOkHttpClient(app.graph.mapHttp)
        home.deleteRecursively()
    }

    private fun fixture(asset: String, name: String): File = File(home, name).apply {
        parentFile!!.mkdirs()
        instrumentation.context.assets.open("offline/$asset").use { i -> outputStream().use { i.copyTo(it) } }
    }

    private fun forgetTiles() {
        val done = CountDownLatch(1)
        instrumentation.runOnMainSync {
            OfflineManager.getInstance(app).clearAmbientCache(object : OfflineManager.FileSourceCallback {
                override fun onSuccess() = done.countDown()
                override fun onError(message: String) = done.countDown()
            })
        }
        done.await(20, TimeUnit.SECONDS)
    }

    @Test fun aDownloadedCountryDrawsWithoutInternet() {
        Shots.needInternet() // for the letters
        val map = fixture("basemap-indore.pmtiles", "basemap-india-20261222.pmtiles.00")
        val houses = fixture("buildings-indore.pmtiles", "buildings-india-20261222-181-111.pmtiles")
        val india = BaseMap("india", "India", listOf(68.0, 6.0, 98.0, 36.0), 20261222, listOf(MapPart(map.name, map.length(), "")), own = listOf(listOf(181, 111)))
        val streetsOnly = OfflineTilesState(installedMaps = listOf(india), files = mapOf(map.name to map))
        var state = streetsOnly
        val streets = AtomicInteger()
        val blocks = AtomicInteger()
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                chain.proceed(chain.request()).also { r ->
                    if (r.code == 200) when (chain.request().url.host) {
                        TileServer.BUILDINGS_HOST -> blocks.incrementAndGet()
                        "tiles.openfreemap.org" -> if ("/planet/" in chain.request().url.encodedPath) streets.incrementAndGet()
                    }
                }
            }
            .addInterceptor(TileServer(OkHttpClient(), File(home, "letters")) { state })
            .addInterceptor { chain -> if ("/fonts/" in chain.request().url.encodedPath) chain.proceed(chain.request()) else throw IOException("no internet in this test") }
            .build()
        HttpRequestUtil.setOkHttpClient(http)
        forgetTiles()

        val world = runBlocking { ThemeRepository(app.assets, 9_999, File(home, "none")).byId("street") }
        var shown by mutableStateOf(true)
        var token = 0L
        compose.setContent {
            if (shown) WaypointMap(
                styleUri = world.styleUriFor(false), colors = world.overlayColors(false), player = null, routes = emptyList(), markers = emptyList(),
                follow = FollowMode.NONE, cameraRequest = CameraRequest.Center(center, 16.4, ++token), initialCenter = center, initialZoom = 16.4,
                contentPadding = PaddingValues(0.dp), onMapClick = {}, onMapLongClick = {}, onCameraIdle = {}, onUserGesture = {},
                modifier = Modifier.fillMaxSize(),
            )
        }
        compose.waitForIdle()
        Shots.awaitMap({ compose.activity.window.decorView })
        val plain = Shots.take("offline_streets")
        check(streets.get() > 0) { "no street tile came from the downloaded country" }
        check(blocks.get() == 0) { "houses without a download and without internet?" }

        // The houses are downloaded too: the same place again, on a fresh map.
        compose.runOnUiThread { shown = false }
        compose.waitForIdle()
        forgetTiles()
        state = streetsOnly.copy(files = streetsOnly.files + (houses.name to houses))
        compose.runOnUiThread { shown = true }
        compose.waitForIdle()
        Shots.awaitMap({ compose.activity.window.decorView })
        val full = Shots.take("offline_streets_and_houses")
        check(blocks.get() > 0) { "no house came from the downloaded square" }
        check(plain != full) { "the houses are not on the picture" }
    }
}
