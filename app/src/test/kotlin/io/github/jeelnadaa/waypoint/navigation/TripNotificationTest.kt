package io.github.jeelnadaa.waypoint.navigation

import android.app.Notification
import androidx.car.app.notification.CarAppExtender
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.TestWaypointApp
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = TestWaypointApp::class)
class TripNotificationTest {
    /** What Android Auto asks of a turn-by-turn notification before it shows it beside other apps. */
    @Test fun theNextTurnIsMadeForTheCarToo() {
        val n = NavigationService.tripNotification(ApplicationProvider.getApplicationContext(), "200 m · MG Road", "12 min")
        assertThat(CarAppExtender.isExtended(n)).isTrue()
        assertThat(CarAppExtender(n).contentTitle.toString()).isEqualTo("200 m · MG Road")
        assertThat(CarAppExtender(n).contentIntent).isNotNull()
        assertThat(n.category).isEqualTo(Notification.CATEGORY_NAVIGATION)
        assertThat(n.flags and Notification.FLAG_ONGOING_EVENT).isNotEqualTo(0)
    }
}
