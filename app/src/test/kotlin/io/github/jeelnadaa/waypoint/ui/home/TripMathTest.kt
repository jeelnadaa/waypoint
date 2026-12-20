package io.github.jeelnadaa.waypoint.ui.home

import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Maneuver
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteLeg
import io.github.jeelnadaa.waypoint.core.model.RouteProgress
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import org.junit.Test

class TripMathTest {
    private fun m(type: Int, idx: Int, street: String) = Maneuver(type, "", listOf(street), 0.0, 0.0, idx)

    // Two legs (one stop): north 1 km, then east 1 km, then north again.
    private val a = GeoPoint(0.0, 0.0)
    private val b = GeoPoint(0.008993, 0.0)
    private val c = GeoPoint(0.008993, 0.008993)
    private val d = GeoPoint(0.017986, 0.008993)
    private val route = Route(
        legs = listOf(
            RouteLeg(listOf(a, b, c), 2000.0, 200.0, listOf(m(1, 0, "Grand Blvd"), m(10, 1, "Harbor Ave"), m(4, 2, "Stop"))),
            RouteLeg(listOf(c, d), 1000.0, 100.0, listOf(m(1, 0, "Mission St"), m(4, 1, "End"))),
        ),
        distanceMeters = 3000.0, durationSeconds = 300.0, mode = TravelMode.DRIVE,
    )

    @Test fun joinedGeometryHasNoDuplicateAtLegBoundary() {
        assertThat(route.points).containsExactly(a, b, c, d).inOrder()
    }

    @Test fun maneuverIndicesAreOffsetPerLeg() {
        val idx = TripMath.globalIndices(route).map { it.second }
        assertThat(idx).containsExactly(0, 1, 2, 2, 3).inOrder()
    }

    @Test fun nextManeuverAndDistance() {
        val p = RouteProgress.compute(route.points, GeoPoint(0.0045, 0.0)) // halfway up the first segment
        val next = TripMath.next(route, p)!!
        assertThat(next.maneuver.streetNames).containsExactly("Harbor Ave")
        assertThat(next.distanceMeters).isWithin(5.0).of(500.0)
    }

    @Test fun nextManeuverOnSecondLeg() {
        val p = RouteProgress.compute(route.points, GeoPoint(0.012, 0.008993))
        val next = TripMath.next(route, p)!!
        assertThat(next.maneuver.type).isEqualTo(4)
        assertThat(next.distanceMeters).isWithin(10.0).of(665.0)
    }

    @Test fun remainingTimeScalesWithDistance() {
        val p = RouteProgress.compute(route.points, b)
        assertThat(TripMath.remainingSeconds(route, p)).isWithin(1.0).of(200.0)
    }

    @Test fun turnDirections() {
        assertThat(TripMath.direction(15)).isEqualTo(-1)
        assertThat(TripMath.direction(10)).isEqualTo(1)
        assertThat(TripMath.direction(8)).isEqualTo(0)
    }
}
