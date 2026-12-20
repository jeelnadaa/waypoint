package io.github.jeelnadaa.waypoint.core.location

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.view.Surface
import android.view.Display
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate

/**
 * Compass heading from the rotation-vector sensor (falls back to the geomagnetic rotation vector).
 * Only registered while collected, so it costs nothing when the map is not visible.
 */
class CompassSensor(private val context: Context) {
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager

    val isAvailable: Boolean
        get() = sensor() != null

    private fun sensor(): Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)

    fun readings(): Flow<CompassReading> = callbackFlow {
        val s = sensor()
        if (s == null) {
            close()
            return@callbackFlow
        }
        val rotation = FloatArray(9)
        val remapped = FloatArray(9)
        val orientation = FloatArray(3)
        var statusAccuracy = SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(rotation, event.values)
                val (ax, ay) = axesFor(displayRotation())
                SensorManager.remapCoordinateSystem(rotation, ax, ay, remapped)
                SensorManager.getOrientation(remapped, orientation)
                val azimuth = Math.toDegrees(orientation[0].toDouble())
                // values[4] is the estimated heading accuracy in radians when the sensor provides it.
                val estimated = event.values.getOrNull(4)?.takeIf { it > 0f }?.let { Math.toDegrees(it.toDouble()) }
                val accuracy = estimated ?: statusToDegrees(statusAccuracy)
                trySend(CompassReading(azimuth, accuracy, System.currentTimeMillis()))
            }

            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {
                statusAccuracy = accuracy
            }
        }
        sensorManager.registerListener(listener, s, SensorManager.SENSOR_DELAY_UI)
        awaitClose { sensorManager.unregisterListener(listener) }
    }.conflate()

    private val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager

    /**
     * Rotation of the phone's built-in screen. Uses DisplayManager because [context] is the application
     * context, which has no display of its own (Context.getDisplay() throws on Android 11+).
     */
    private fun displayRotation(): Int =
        displayManager.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0

    companion object {
        fun axesFor(rotation: Int): Pair<Int, Int> = when (rotation) {
            Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
            Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
            Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
            else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
        }

        fun statusToDegrees(status: Int): Double? = when (status) {
            SensorManager.SENSOR_STATUS_ACCURACY_HIGH -> 10.0
            SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM -> 25.0
            SensorManager.SENSOR_STATUS_ACCURACY_LOW -> 50.0
            SensorManager.SENSOR_STATUS_UNRELIABLE -> 90.0
            else -> null
        }
    }
}
