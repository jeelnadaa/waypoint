package io.github.jeelnadaa.waypoint.car

import androidx.car.app.model.Distance
import androidx.car.app.navigation.model.Maneuver
import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.core.model.Units
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CarFormatTest {
    private fun d(m: Double, u: Units) = CarFormat.distance(m, u).let { it.displayDistance to it.displayUnit }

    @Test fun metricDistancesRoundLikeADriverReadsThem() {
        assertThat(d(42.0, Units.METRIC)).isEqualTo(40.0 to Distance.UNIT_METERS)
        assertThat(d(237.0, Units.METRIC)).isEqualTo(240.0 to Distance.UNIT_METERS)
        assertThat(d(1460.0, Units.METRIC)).isEqualTo(1.5 to Distance.UNIT_KILOMETERS_P1)
        assertThat(d(23_400.0, Units.METRIC)).isEqualTo(23.0 to Distance.UNIT_KILOMETERS)
        assertThat(d(-3.0, Units.METRIC)).isEqualTo(0.0 to Distance.UNIT_METERS)
    }

    @Test fun imperialDistancesUseFeetThenMiles() {
        assertThat(d(100.0, Units.IMPERIAL)).isEqualTo(350.0 to Distance.UNIT_FEET)
        assertThat(d(1609.344 * 2.34, Units.IMPERIAL)).isEqualTo(2.3 to Distance.UNIT_MILES_P1)
        assertThat(d(1609.344 * 12.6, Units.IMPERIAL)).isEqualTo(13.0 to Distance.UNIT_MILES)
    }

    @Test fun roundaboutsTurnTheRightWayAndNameTheirExit() {
        assertThat(CarFormat.maneuverType(26, drivesOnLeft = true)).isEqualTo(Maneuver.TYPE_ROUNDABOUT_ENTER_CW)
        assertThat(CarFormat.maneuverType(26, drivesOnLeft = true, exit = 3)).isEqualTo(Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CW)
        assertThat(CarFormat.maneuverType(26, exit = 2)).isEqualTo(Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CCW)
        assertThat(CarFormat.maneuverType(27, drivesOnLeft = true)).isEqualTo(Maneuver.TYPE_ROUNDABOUT_EXIT_CW)
        listOf(true, false).forEach { left -> assertThat(CarFormat.maneuverIcon(CarFormat.maneuverType(26, left, 1))).isEqualTo(R.drawable.ic_mnv_roundabout) }
    }

    @Test fun everyValhallaTurnMapsToACarManeuverWithAnArrow() {
        assertThat(CarFormat.maneuverType(15)).isEqualTo(Maneuver.TYPE_TURN_NORMAL_LEFT)
        assertThat(CarFormat.maneuverType(10)).isEqualTo(Maneuver.TYPE_TURN_NORMAL_RIGHT)
        assertThat(CarFormat.maneuverType(4)).isEqualTo(Maneuver.TYPE_DESTINATION)
        assertThat(CarFormat.maneuverType(24)).isEqualTo(Maneuver.TYPE_KEEP_LEFT)
        assertThat(CarFormat.maneuverType(26)).isEqualTo(Maneuver.TYPE_ROUNDABOUT_ENTER_CCW)
        assertThat(CarFormat.maneuverType(99)).isEqualTo(Maneuver.TYPE_UNKNOWN)
        assertThat(CarFormat.maneuverIcon(Maneuver.TYPE_TURN_NORMAL_LEFT)).isEqualTo(R.drawable.ic_mnv_turn_left)
        assertThat(CarFormat.maneuverIcon(Maneuver.TYPE_U_TURN_RIGHT)).isEqualTo(R.drawable.ic_mnv_uturn)
        assertThat(CarFormat.maneuverIcon(Maneuver.TYPE_DESTINATION_LEFT)).isEqualTo(R.drawable.ic_mnv_arrive)
        // Every type a route can produce has some arrow.
        (0..40).forEach { assertThat(CarFormat.maneuverIcon(CarFormat.maneuverType(it))).isNotEqualTo(0) }
    }
}
