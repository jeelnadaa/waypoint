package io.github.jeelnadaa.waypoint.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class RouteProgressTest {
    // An L-shaped route: 1 km north, then 1 km east (approximately).
    private val a = GeoPoint(0.0, 0.0)
    private val b = GeoPoint(0.008993, 0.0)
    private val c = GeoPoint(0.008993, 0.008993)
    private val route = listOf(a, b, c)

    @Test fun positionOnRouteHasNoOffset() {
        val p = RouteProgress.compute(route, GeoPoint(0.0045, 0.0))
        assertThat(p.offRouteDistance).isLessThan(1.0)
        assertThat(p.distanceAlong).isWithin(5.0).of(500.0)
        assertThat(p.distanceRemaining).isWithin(5.0).of(1500.0)
        assertThat(p.segmentIndex).isEqualTo(0)
    }

    @Test fun positionBesideRouteSnapsAndReportsOffset() {
        // 50 m east of the first segment.
        val p = RouteProgress.compute(route, GeoPoint(0.0045, 0.00045))
        assertThat(p.offRouteDistance).isWithin(2.0).of(50.0)
        assertThat(p.snapped.lon).isWithin(1e-7).of(0.0)
    }

    @Test fun positionOnSecondSegment() {
        val p = RouteProgress.compute(route, GeoPoint(0.008993, 0.0045))
        assertThat(p.segmentIndex).isEqualTo(1)
        assertThat(p.distanceRemaining).isWithin(5.0).of(500.0)
    }

    @Test fun beyondTheEndClampsToZeroRemaining() {
        val p = RouteProgress.compute(route, GeoPoint(0.008993, 0.02))
        assertThat(p.distanceRemaining).isWithin(0.5).of(0.0)
    }
}
