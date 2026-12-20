package io.github.jeelnadaa.waypoint

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.jeelnadaa.waypoint.core.location.CompassSensor
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assume
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Regression: the compass is created with the application context, which has no display.
 * Reading the screen rotation must not crash (it did on Android 11+ before the DisplayManager fix).
 */
@RunWith(AndroidJUnit4::class)
class CompassSensorTest {
    @Test fun deliversReadingsFromApplicationContext() = runBlocking {
        val compass = CompassSensor(ApplicationProvider.getApplicationContext())
        Assume.assumeTrue("no rotation-vector sensor on this device", compass.isAvailable)
        val reading = withTimeout(10_000) { compass.readings().first() }
        check(reading.azimuthMagneticDeg in -180.0..360.0) { "bad azimuth ${reading.azimuthMagneticDeg}" }
    }
}
