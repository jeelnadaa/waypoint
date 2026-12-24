package io.github.jeelnadaa.waypoint

import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Rect
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import androidx.car.app.SurfaceContainer
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.jeelnadaa.waypoint.car.CarHost
import io.github.jeelnadaa.waypoint.car.CarMapController
import io.github.jeelnadaa.waypoint.car.CarMapSurface
import io.github.jeelnadaa.waypoint.car.CarTrip
import io.github.jeelnadaa.waypoint.core.map.PlayerMarker
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.maps.MapView
import org.maplibre.android.tile.TileOperation
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

/**
 * The car's map as it opens, every frame of it: the streets come once and stay. Runs on the real clock. The tour cannot tell:
 * under a Compose test rule the app's own layers wait until the test does, so there a frame may show the map without them.
 */
@RunWith(AndroidJUnit4::class)
class CarMapOpensTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun theStreetsComeOnceAndStay() {
        Shots.needInternet()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var activity: MainActivity
            scenario.onActivity { activity = it }
            val app = (activity.application as WaypointApp).carHost
            waitFor("the world", 60) { app.world.value.styleUri.isNotEmpty() }
            val host = object : CarHost by app {
                override val player: StateFlow<PlayerMarker?> = MutableStateFlow(PlayerMarker(GeoPoint(28.6315, 77.2167), 4f, 200.0, 30.0, speedMps = 0.0))
                override val trip: StateFlow<CarTrip?> = MutableStateFlow(null)
            }
            open(activity, host, "first", 800, 480)
            open(activity, host, "again", 800, 480) // now with the streets on the phone
            open(activity, host, "wide", 1920, 720)
        }
    }

    private fun waitFor(what: String, seconds: Int, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + seconds * 1000
        while (!condition()) {
            check(SystemClock.uptimeMillis() < end) { "timed out: $what" }
            Thread.sleep(100)
        }
    }

    private fun open(activity: MainActivity, host: CarHost, name: String, w: Int, h: Int) {
        val began = SystemClock.uptimeMillis()
        val frames = Collections.synchronizedList(mutableListOf<Pair<Long, Int>>())
        val styles = AtomicInteger()
        val tiles = AtomicInteger()
        val thread = HandlerThread("frames").apply { start() }
        val reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3)
        reader.setOnImageAvailableListener({ r ->
            val image = r.acquireNextImage() ?: return@setOnImageAvailableListener
            val at = SystemClock.uptimeMillis() - began
            val plane = image.planes[0]
            val whole = Bitmap.createBitmap(plane.rowStride / plane.pixelStride, image.height, Bitmap.Config.ARGB_8888)
            whole.copyPixelsFromBuffer(plane.buffer)
            image.close()
            val small = Bitmap.createScaledBitmap(whole, w / 4, h / 4, true)
            val pixels = IntArray(small.width * small.height).also { small.getPixels(it, 0, small.width, 0, 0, small.width, small.height) }
            val ground = pixels.asList().groupingBy { it }.eachCount().maxBy { it.value }.value
            frames += at to 100 - ground * 100 / pixels.size
            if (frames.size <= 40) Shots.write("opens_${name}_%02d".format(frames.size), small)
        }, Handler(thread.looper))
        val screen = CarMapSurface(activity, host, CarMapController().apply { recenter(headingUp = true) })
        instrumentation.runOnMainSync {
            screen.onSurfaceAvailable(SurfaceContainer(reader.surface, w, h, 160))
            screen.onVisibleAreaChanged(Rect(w / 3, 0, w - 90, h))
        }
        var view: MapView? = null
        waitFor("the map", 20) {
            instrumentation.runOnMainSync {
                val shown = CarMapSurface::class.java.getDeclaredField("presentation").apply { isAccessible = true }.get(screen) as android.app.Presentation
                view = shown.window?.decorView?.let(Shots::mapView)
                view?.addOnDidFinishLoadingStyleListener { styles.incrementAndGet() }
                view?.addOnTileActionListener { what, _, _, _, _, _, _ -> if (what == TileOperation.StartParse) tiles.incrementAndGet() }
            }
            view != null
        }
        try {
            waitFor("streets on the $name map", 90) { frames.toList().any { it.second >= FULL } }
            Thread.sleep(8_000)
        } finally {
            val all = frames.toList()
            Log.i("MapOpens", "$name: streets after ${all.firstOrNull { it.second >= FULL }?.first} ms, styles ${styles.get()}, tiles ${tiles.get()}, frames $all")
            instrumentation.runOnMainSync { screen.release() }
            reader.close()
            thread.quitSafely()
        }
        val shown = frames.toList().map { it.second }.dropWhile { it < FULL }
        check(shown.all { it >= FULL / 2 }) { "the $name map lost its streets: ${frames.toList()}" }
        check(styles.get() <= 1) { "the $name map was loaded ${styles.get()} times" }
    }

    private companion object {
        /** Percent of the picture that is more than bare ground: houses alone are about 10, with streets it is 60 and more. */
        const val FULL = 40
    }
}
