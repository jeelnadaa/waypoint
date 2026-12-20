package io.github.jeelnadaa.waypoint.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class GeoTest {
    @Test fun distanceBetweenKnownCities() {
        // Paris -> London is about 344 km.
        val d = Geo.distance(GeoPoint(48.8566, 2.3522), GeoPoint(51.5074, -0.1278))
        assertThat(d).isWithin(2_000.0).of(343_500.0)
    }

    @Test fun bearingCardinalDirections() {
        val o = GeoPoint(0.0, 0.0)
        assertThat(Geo.bearing(o, GeoPoint(1.0, 0.0))).isWithin(1e-6).of(0.0)
        assertThat(Geo.bearing(o, GeoPoint(0.0, 1.0))).isWithin(1e-6).of(90.0)
        assertThat(Geo.bearing(o, GeoPoint(-1.0, 0.0))).isWithin(1e-6).of(180.0)
        assertThat(Geo.bearing(o, GeoPoint(0.0, -1.0))).isWithin(1e-6).of(270.0)
    }

    @Test fun angleDeltaTakesShortestWayAcrossNorth() {
        assertThat(Geo.angleDelta(350.0, 10.0)).isWithin(1e-9).of(20.0)
        assertThat(Geo.angleDelta(10.0, 350.0)).isWithin(1e-9).of(-20.0)
        assertThat(Geo.angleDelta(0.0, 180.0)).isWithin(1e-9).of(180.0)
        assertThat(Geo.normalizeDegrees(-90.0)).isWithin(1e-9).of(270.0)
        assertThat(Geo.normalizeDegrees(720.0)).isWithin(1e-9).of(0.0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidLatitude() {
        GeoPoint(91.0, 0.0)
    }
}
