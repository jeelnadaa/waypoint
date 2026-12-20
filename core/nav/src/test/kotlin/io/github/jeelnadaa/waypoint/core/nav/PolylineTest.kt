package io.github.jeelnadaa.waypoint.core.nav

import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import org.junit.Test

class PolylineTest {
    @Test fun decodesGooglesReferenceExampleAtPrecision5() {
        // Example from Google's encoded polyline documentation.
        val pts = Polyline.decode("_p~iF~ps|U_ulLnnqC_mqNvxq`@", precision = 5)
        assertThat(pts).hasSize(3)
        assertThat(pts[0].lat).isWithin(1e-5).of(38.5)
        assertThat(pts[0].lon).isWithin(1e-5).of(-120.2)
        assertThat(pts[2].lat).isWithin(1e-5).of(43.252)
        assertThat(pts[2].lon).isWithin(1e-5).of(-126.453)
    }

    @Test fun roundTripAtPrecision6() {
        val original = listOf(GeoPoint(37.779312, -122.419212), GeoPoint(37.780001, -122.4), GeoPoint(-33.8688, 151.2093))
        val decoded = Polyline.decode(Polyline.encode(original))
        decoded.zip(original).forEach { (d, o) ->
            assertThat(d.lat).isWithin(1e-6).of(o.lat)
            assertThat(d.lon).isWithin(1e-6).of(o.lon)
        }
    }

    @Test fun emptyStringIsEmptyList() {
        assertThat(Polyline.decode("")).isEmpty()
    }
}
