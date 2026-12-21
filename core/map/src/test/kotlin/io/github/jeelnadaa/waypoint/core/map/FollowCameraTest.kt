package io.github.jeelnadaa.waypoint.core.map

import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import org.junit.Test

/** Recenter lands at street zoom with the mode's own orientation, whatever the camera did before. */
class FollowCameraTest {
    private val here = GeoPoint(28.6139, 77.2090)

    @Test fun followIsNorthUpFlatAndZoomedIn() {
        val p = FollowCamera.position(here, headingDeg = 137.0, mode = FollowMode.FOLLOW)
        assertThat(p.zoom).isEqualTo(17.0)
        assertThat(p.bearing).isEqualTo(0.0)
        assertThat(p.tilt).isEqualTo(0.0)
        assertThat(p.target!!.latitude).isEqualTo(here.lat)
        assertThat(p.target!!.longitude).isEqualTo(here.lon)
    }

    @Test fun headingUpTurnsTheMapToYourDirection() {
        val p = FollowCamera.position(here, headingDeg = 137.0, mode = FollowMode.HEADING_UP)
        assertThat(p.zoom).isEqualTo(17.5)
        assertThat(p.bearing).isEqualTo(137.0)
        assertThat(p.tilt).isEqualTo(45.0)
    }
}
