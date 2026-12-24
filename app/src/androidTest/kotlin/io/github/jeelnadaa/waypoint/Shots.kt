package io.github.jeelnadaa.waypoint

import android.graphics.Bitmap
import android.util.Log
import android.view.View
import android.view.ViewGroup
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume
import org.maplibre.android.MapLibre
import org.maplibre.android.maps.MapView
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Screenshots and map helpers for the emulator tests. CI uploads the pictures ("emulator-screenshots"). */
internal object Shots {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val dir by lazy {
        val out = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")
        (out?.let(::File) ?: File(instrumentation.targetContext.cacheDir, "shots")).apply { mkdirs() }
    }

    /** Saves the screen and returns a number that is the same only for the same picture (the status bar aside). */
    fun take(name: String): Int {
        closeSystemDialog()
        val shot = checkNotNull(instrumentation.uiAutomation.takeScreenshot()) { "no screenshot" }
        File(dir, "$name.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val soft = shot.copy(Bitmap.Config.ARGB_8888, false)
        val pixels = IntArray(soft.width * (soft.height - 200))
        soft.getPixels(pixels, 0, soft.width, 0, 200, soft.width, soft.height - 200)
        return pixels.contentHashCode()
    }

    /** How many different colours the middle of the screen has; an empty map has one or two. */
    fun coloursOnTheMap(): Int {
        val shot = checkNotNull(instrumentation.uiAutomation.takeScreenshot()) { "no screenshot" }.copy(Bitmap.Config.ARGB_8888, false)
        val w = shot.width / 3
        val h = shot.height / 5
        return IntArray(w * h).also { shot.getPixels(it, 0, w, w, h * 2, w, h) }.toSet().size
    }

    /** The strongest steps between neighbouring points of the map (99.9th percentile of 0..255): 120 and more when sharp, about 60 when enlarged. */
    fun sharpnessOfTheMap(): Int {
        val shot = checkNotNull(instrumentation.uiAutomation.takeScreenshot()) { "no screenshot" }.copy(Bitmap.Config.ARGB_8888, false)
        val left = shot.width / 18
        val w = shot.width * 3 / 4
        val top = shot.height / 4
        val h = shot.height * 3 / 8
        val pixels = IntArray(w * h).also { shot.getPixels(it, 0, w, left, top, w, h) }
        val grey = IntArray(w * h) { val c = pixels[it]; ((c shr 16 and 255) * 299 + (c shr 8 and 255) * 587 + (c and 255) * 114) / 1000 }
        val steps = IntArray(w * (h - 1)) { kotlin.math.abs(grey[it + w] - grey[it]) }.also { it.sort() }
        return steps[(steps.size * 0.999).toInt()]
    }

    /** Saves what was drawn into [reader] (the car's screen) and returns how many percent of its upper half are more than bare ground; 0 when nothing new was drawn. */
    fun save(name: String, reader: android.media.ImageReader): Int? {
        val image = reader.acquireLatestImage() ?: return null
        val plane = image.planes[0]
        val wide = Bitmap.createBitmap(plane.rowStride / plane.pixelStride, image.height, Bitmap.Config.ARGB_8888)
        wide.copyPixelsFromBuffer(plane.buffer)
        val shot = Bitmap.createBitmap(wide, 0, 0, image.width, image.height)
        image.close()
        File(dir, "$name.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val pixels = IntArray(shot.width * (shot.height / 2)).also { shot.getPixels(it, 0, shot.width, 0, 0, shot.width, shot.height / 2) }
        val ground = pixels.asList().groupingBy { it }.eachCount().maxBy { it.value }.key
        fun far(a: Int, b: Int) = listOf(16, 8, 0).sumOf { kotlin.math.abs((a shr it and 255) - (b shr it and 255)) } > 12
        return pixels.count { far(it, ground) } * 100 / pixels.size
    }

    fun write(name: String, picture: Bitmap) = File(dir, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }

    /** A copy of a picture that the next one would overwrite. */
    fun keep(name: String, copy: String) { File(dir, "$name.png").copyTo(File(dir, "$copy.png"), overwrite = true) }

    /** The slow emulator's launcher often "isn't responding"; its dialog would cover every picture. */
    private fun closeSystemDialog() {
        val root = instrumentation.uiAutomation.rootInActiveWindow ?: return
        if (root.findAccessibilityNodeInfosByText("responding").isEmpty()) return
        var button = root.findAccessibilityNodeInfosByText("Close app").firstOrNull()
        while (button != null && !button.isClickable) button = button.parent
        button?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
        Thread.sleep(800)
    }

    fun shell(command: String): String =
        android.os.ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { it.readBytes().decodeToString() }

    fun mapView(root: View): MapView? = when (root) {
        is MapView -> root
        is ViewGroup -> (0 until root.childCount).firstNotNullOfOrNull { mapView(root.getChildAt(it)) }
        else -> null
    }

    /** Waits until the map has drawn everything it wants to, tiles and names included (or [seconds] are over). */
    fun awaitMap(root: () -> View, seconds: Long = 25): Boolean {
        val done = CountDownLatch(1)
        val listener = MapView.OnDidBecomeIdleListener { done.countDown() }
        var view: MapView? = null
        instrumentation.runOnMainSync {
            view = mapView(root())
            view?.addOnDidBecomeIdleListener(listener)
            view?.getMapAsync { it.triggerRepaint() }
        }
        val ok = done.await(seconds, TimeUnit.SECONDS)
        instrumentation.runOnMainSync { view?.removeOnDidBecomeIdleListener(listener) }
        return ok
    }

    /** Skips the test without internet. In CI, where the emulator has a proxy, that is a failure instead. */
    fun needInternet() {
        // The emulator reaches the internet over adb, which the map engine cannot see.
        instrumentation.runOnMainSync { MapLibre.setConnected(true) }
        val online = runCatching {
            (URL("https://tiles.openfreemap.org/planet").openConnection() as HttpURLConnection).run {
                connectTimeout = 15_000
                readTimeout = 15_000
                responseCode == 200
            }
        }.onFailure { Log.w("Shots", "no internet", it) }.getOrDefault(false)
        check(online || InstrumentationRegistry.getArguments().getString("requireInternet") != "true") { "the emulator has no internet" }
        Assume.assumeTrue("no internet", online)
    }
}
