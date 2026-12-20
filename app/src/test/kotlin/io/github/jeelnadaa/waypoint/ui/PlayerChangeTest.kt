package io.github.jeelnadaa.waypoint.ui

import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.core.location.HeadingSource
import io.github.jeelnadaa.waypoint.core.location.HeadingState
import io.github.jeelnadaa.waypoint.core.location.LocationFix
import io.github.jeelnadaa.waypoint.core.location.PlayerState
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import org.junit.Test

class PlayerChangeTest {
    private val fix = LocationFix(GeoPoint(1.0, 2.0), 5f, null, 0.0, 0.0, 1000)
    private fun s(h: Double, f: LocationFix? = fix, cal: Boolean = false) = PlayerState(f, HeadingState(h, HeadingSource.COMPASS, 30.0, cal))

    @Test fun jitterIsInsignificant() {
        assertThat(PlayerChange.insignificant(s(10.0), s(10.9))).isTrue()
    }

    @Test fun newFixOrRealTurnOrCalibrationIsShown() {
        assertThat(PlayerChange.insignificant(s(10.0), s(10.0, fix.copy(timeMs = 2000)))).isFalse()
        assertThat(PlayerChange.insignificant(s(10.0), s(14.0))).isFalse()
        assertThat(PlayerChange.insignificant(s(10.0), s(10.0, cal = true))).isFalse()
    }
}
