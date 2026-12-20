package io.github.jeelnadaa.waypoint.core.map

import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import org.junit.Test

class PlayerDeadbandTest {
    private val base = PlayerMarker(GeoPoint(52.5, 13.4), 5f, 90.0, 30.0)

    @Test fun compassJitterIsIgnored() {
        assertThat(PlayerDeadband.same(base, base.copy(headingDeg = 90.8))).isTrue()
        assertThat(PlayerDeadband.same(base.copy(headingDeg = 359.6), base.copy(headingDeg = 0.4))).isTrue() // across north
    }

    @Test fun realChangesAnimate() {
        assertThat(PlayerDeadband.same(base, base.copy(headingDeg = 93.0))).isFalse()
        assertThat(PlayerDeadband.same(base, base.copy(point = GeoPoint(52.50001, 13.4)))).isFalse() // ~1.1 m
        assertThat(PlayerDeadband.same(base, base.copy(coneWidthDeg = 60.0))).isFalse()
    }
}
