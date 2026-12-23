package io.github.jeelnadaa.waypoint

import androidx.datastore.preferences.core.emptyPreferences
import io.github.jeelnadaa.waypoint.core.data.MemoryDataStore
import io.github.jeelnadaa.waypoint.core.data.PlacesState
import io.github.jeelnadaa.waypoint.core.data.Stores

/** JVM test application: in-memory storage, no native map engine. */
class TestWaypointApp : WaypointApp() {
    override fun onCreate() {
        Stores.overrideForTests(MemoryDataStore(emptyPreferences()), MemoryDataStore(PlacesState()))
        super.onCreate()
    }

    override fun initNative() = Unit

    /** Nothing listens there: the catalog fails fast, as if offline. */
    override fun packsUrl() = "$lists/packs.json"
    override fun routingUrl() = "$lists/routing.json"
    override fun searchUrl() = "$lists/places.json"
    override fun basemapUrl() = "$lists/basemap.json"
    override fun buildingsUrl() = "$lists/buildings.json"
    override fun detailsUrl() = "http://127.0.0.1:9"
    override fun valhallaUrl() = routingServer ?: "http://127.0.0.1:9"
    private val lists get() = listServer ?: "http://127.0.0.1:9"
    var nowMs: Long? = null
    override fun clock(): () -> Long = { nowMs ?: System.currentTimeMillis() }

    companion object {
        /** A routing server the test runs itself; set before the app starts (@BeforeClass). */
        @Volatile var routingServer: String? = null

        /** Where the lists of maps, places and packs come from; same rule. */
        @Volatile var listServer: String? = null
    }
}

/** Pixel 8: 1080 x 2400 px, ~412 x 915 dp. All UI tests and screenshots use this size. */
const val PIXEL_8 = "w412dp-h915dp-normal-long-notround-port-420dpi-keyshidden-nonav"
