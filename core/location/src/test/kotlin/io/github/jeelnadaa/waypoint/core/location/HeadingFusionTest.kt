package io.github.jeelnadaa.waypoint.core.location

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class HeadingFusionTest {
    private fun settle(f: HeadingFusion, deg: Double, acc: Double? = 10.0, start: Long = 0): HeadingState {
        var s = f.state
        repeat(60) { s = f.onCompass(deg, acc, start + it * 50L) }
        return s
    }

    @Test fun standingStillFollowsCompass() {
        val f = HeadingFusion()
        f.onGps(bearingDeg = null, speedMps = 0.0, timeMs = 0)
        val s = settle(f, 135.0)
        assertThat(s.source).isEqualTo(HeadingSource.COMPASS)
        assertThat(s.heading).isWithin(0.5).of(135.0)
    }

    @Test fun turningThePhoneWhileStillMovesTheArrow() {
        val f = HeadingFusion()
        settle(f, 10.0)
        val s = settle(f, 280.0, start = 10_000)
        assertThat(s.heading).isWithin(0.5).of(280.0)
    }

    @Test fun smoothingGoesTheShortWayAcrossNorth() {
        val f = HeadingFusion()
        settle(f, 350.0)
        val first = f.onCompass(10.0, 10.0, 99_000)
        // One step from 350 toward 10 must land between 350 and 10 through north, never near 180.
        val d = io.github.jeelnadaa.waypoint.core.model.Geo.angleDelta(350.0, first.heading)
        assertThat(d).isAtLeast(0.0)
        assertThat(d).isAtMost(20.0)
    }

    @Test fun drivingSwitchesToGpsCourseAndIgnoresCompass() {
        val f = HeadingFusion()
        settle(f, 90.0)
        repeat(40) { f.onGps(bearingDeg = 200.0, speedMps = 15.0, timeMs = 20_000L + it * 1000) }
        val s = f.onCompass(90.0, 10.0, 70_000)
        assertThat(s.source).isEqualTo(HeadingSource.GPS_COURSE)
        assertThat(s.heading).isWithin(1.0).of(200.0)
        assertThat(s.coneWidthDeg).isEqualTo(HeadingFusion.MIN_CONE)
    }

    @Test fun hysteresisKeepsGpsBetweenSevenAndTenKmh() {
        val f = HeadingFusion()
        f.onGps(45.0, 9.0 / 3.6, 0) // below 10 km/h: not yet GPS
        assertThat(f.state.source).isNotEqualTo(HeadingSource.GPS_COURSE)
        f.onGps(45.0, 12.0 / 3.6, 1000) // above 10: GPS
        assertThat(f.state.source).isEqualTo(HeadingSource.GPS_COURSE)
        f.onGps(45.0, 8.0 / 3.6, 2000) // 8 km/h: stays GPS (exit is 7)
        assertThat(f.state.source).isEqualTo(HeadingSource.GPS_COURSE)
        f.onGps(45.0, 5.0 / 3.6, 3000) // below 7: back to compass
        f.onCompass(300.0, 10.0, 3100)
        assertThat(f.state.source).isEqualTo(HeadingSource.COMPASS)
    }

    @Test fun lostGpsBearingFallsBackToCompass() {
        val f = HeadingFusion()
        f.onGps(45.0, 20.0, 0)
        f.onGps(null, 20.0, 1000)
        f.onCompass(120.0, 10.0, 1100)
        assertThat(f.state.source).isEqualTo(HeadingSource.COMPASS)
    }

    @Test fun coneWidensWithPoorAccuracy() {
        val f = HeadingFusion()
        assertThat(f.onCompass(0.0, 10.0, 0).coneWidthDeg).isEqualTo(HeadingFusion.MIN_CONE)
        assertThat(f.onCompass(0.0, 40.0, 50).coneWidthDeg).isEqualTo(80.0)
        assertThat(f.onCompass(0.0, 90.0, 100).coneWidthDeg).isEqualTo(HeadingFusion.MAX_CONE)
    }

    @Test fun calibrationHintAfterSustainedBadAccuracy() {
        val f = HeadingFusion()
        assertThat(f.onCompass(0.0, 90.0, 0).needsCalibration).isFalse()
        assertThat(f.onCompass(0.0, 90.0, 3_000).needsCalibration).isFalse()
        assertThat(f.onCompass(0.0, 90.0, 4_500).needsCalibration).isTrue()
        assertThat(f.onCompass(0.0, 10.0, 5_000).needsCalibration).isFalse()
    }

    /** [seconds] of walking [way], the compass saying [compass] 16 times a second. */
    private fun walk(f: HeadingFusion, way: Double, compass: Double, seconds: Int, from: Long, accuracy: Double? = 10.0): HeadingState {
        repeat(seconds) { s ->
            f.onGps(way + (if (s % 2 == 0) 6 else -6), 1.2, from + s * 1000L)
            repeat(16) { f.onCompass(compass, accuracy, from + s * 1000L + it * 60L) }
        }
        return f.state
    }

    @Test fun walkingCorrectsAWrongCompass() {
        val f = HeadingFusion()
        settle(f, 0.0)
        val s = walk(f, way = 180.0, compass = 0.0, seconds = 8, from = 10_000)
        assertThat(s.source).isEqualTo(HeadingSource.GPS_COURSE)
        assertThat(s.heading).isWithin(8.0).of(180.0)
    }

    @Test fun walkingWithAGoodCompassStillTurnsWithThePhone() {
        val f = HeadingFusion()
        val s = walk(f, way = 180.0, compass = 200.0, seconds = 8, from = 10_000)
        assertThat(s.source).isEqualTo(HeadingSource.COMPASS)
        assertThat(s.heading).isWithin(1.0).of(200.0)
    }

    @Test fun standingAfterWalkingGivesTheCompassBack() {
        val f = HeadingFusion()
        walk(f, way = 180.0, compass = 0.0, seconds = 8, from = 10_000)
        f.onGps(null, 0.0, 19_000)
        assertThat(settle(f, 40.0, start = 19_100).heading).isWithin(1.0).of(40.0)
    }

    @Test fun theCompassTakesOverWhenTheGpsGoesSilent() {
        val f = HeadingFusion()
        walk(f, way = 180.0, compass = 0.0, seconds = 8, from = 10_000)
        assertThat(settle(f, 40.0, start = 24_000).heading).isWithin(1.0).of(40.0)
    }
}
