package io.github.jeelnadaa.waypoint.core.location

import android.Manifest
import android.app.Application
import android.location.LocationManager
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LocationQualityTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val quality = LocationQuality(app)
    private fun switchLocation(on: Boolean) = shadowOf(app.getSystemService(LocationManager::class.java)).setLocationEnabled(on)

    @Test fun withoutPermissionThereIsAnotherQuestionFirst() {
        switchLocation(false)
        assertThat(runBlocking { quality.problem() }).isNull()
    }

    @Test fun theSwitchOfThePhoneComesFirst() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        switchLocation(false)
        assertThat(runBlocking { quality.problem() }).isEqualTo(PositionProblem.SwitchedOff)
    }

    @Test fun anApproximatePositionIsNotEnough() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        switchLocation(true)
        assertThat(runBlocking { quality.problem() }).isEqualTo(PositionProblem.Approximate)
    }
}
