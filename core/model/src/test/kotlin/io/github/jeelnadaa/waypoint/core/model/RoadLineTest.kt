package io.github.jeelnadaa.waypoint.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class RoadLineTest {
    private val m = 1 / 111_195.0
    private fun p(north: Double, east: Double) = GeoPoint(north * m, east * m)

    /** 1 km north, a U-turn, and back south on the other side of the divider, 14 m away. */
    private val thereAndBack = RoadLine(listOf(p(0.0, 0.0), p(1000.0, 0.0), p(1000.0, 14.0), p(0.0, 14.0)))

    @Test fun drivingDirectionPicksTheRightSideOfADividedRoad() {
        // GPS says the middle, nearer to the way back, but the car drives north.
        assertThat(thereAndBack.match(p(400.0, 9.0), courseDeg = 0.0).progress.distanceAlong).isWithin(2.0).of(400.0)
        assertThat(thereAndBack.match(p(400.0, 5.0), courseDeg = 180.0).progress.distanceAlong).isWithin(2.0).of(1614.0)
    }

    @Test fun theLastPlaceDecidesWithoutADirection() {
        assertThat(thereAndBack.match(p(400.0, 8.0), near = 390.0).progress.distanceAlong).isWithin(2.0).of(400.0)
        assertThat(thereAndBack.match(p(400.0, 6.0), near = 1600.0).progress.distanceAlong).isWithin(2.0).of(1614.0)
    }

    @Test fun aShortcutIsRecognised() {
        val detour = RoadLine(listOf(p(0.0, 0.0), p(0.0, 3000.0), p(500.0, 3000.0), p(500.0, 0.0)))
        assertThat(detour.match(p(500.0, 100.0), courseDeg = 270.0, near = 100.0).progress.distanceAlong).isWithin(3.0).of(6400.0)
    }

    @Test fun positionsAndDirectionsAlongTheRoad() {
        val corner = RoadLine(listOf(p(0.0, 0.0), p(100.0, 0.0), p(100.0, 100.0)))
        assertThat(Geo.distance(corner.pointAt(150.0), p(100.0, 50.0))).isLessThan(0.2)
        assertThat(corner.bearingAt(50.0)).isWithin(0.5).of(0.0)
        assertThat(corner.bearingAt(100.0)).isWithin(2.0).of(45.0)
        assertThat(corner.bearingAt(150.0)).isWithin(0.5).of(90.0)
        assertThat(corner.pointAt(9_999.0)).isEqualTo(corner.points.last())
    }
}
