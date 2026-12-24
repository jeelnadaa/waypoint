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

    /** Driven north for a while with the phone upside down. */
    private fun drive(f: HeadingFusion, seconds: Int = 10): Long {
        repeat(seconds) { f.onGps(0.0, 12.0, it * 1000L); f.onCompass(180.0, 10.0, it * 1000L + 100) }
        return seconds * 1000L
    }

    @Test fun walkingPaceIsNotDriving() {
        val f = HeadingFusion()
        f.onGps(45.0, 9.0 / 3.6, 0)
        assertThat(f.state.source).isNotEqualTo(HeadingSource.GPS_COURSE)
    }

    @Test fun atALightTheArrowStaysTheWayTheCarDroveHoweverThePhoneLies() {
        val f = HeadingFusion()
        val t = drive(f)
        repeat(90) { f.onGps(null, 0.0, t + it * 1000L); f.onCompass(180.0 + it % 3, 10.0, t + it * 1000L + 100) }
        assertThat(f.state.heading).isWithin(1.0).of(0.0)
        assertThat(f.state.locked).isTrue()
    }

    @Test fun turningThePhoneByHandWhileStandingShowsWhatLiesWhichWay() {
        val f = HeadingFusion()
        val t = drive(f)
        f.onGps(null, 0.0, t)
        f.onCompass(180.0, 10.0, t + 100)
        assertThat(settle(f, 270.0, start = t + 200).heading).isWithin(1.0).of(270.0)
    }

    @Test fun onATripThePhoneCannotTurnTheArrow() {
        val f = HeadingFusion().apply { vehicle = true }
        val t = drive(f)
        f.onGps(null, 0.0, t)
        f.onCompass(180.0, 10.0, t + 100)
        assertThat(settle(f, 270.0, start = t + 200).heading).isWithin(1.0).of(0.0)
    }

    @Test fun aSlowTurnInAQueueIsFollowed() {
        val f = HeadingFusion()
        val t = drive(f)
        repeat(10) { f.onGps(90.0, 2.0, t + it * 1000L) }
        assertThat(f.state.heading).isWithin(2.0).of(90.0)
    }

    @Test fun reversingOutOfAParkingSpaceDoesNotTurnTheArrow() {
        val f = HeadingFusion()
        val t = drive(f)
        repeat(3) { f.onGps(180.0, 1.8, t + it * 1000L) }
        assertThat(f.state.heading).isWithin(1.0).of(0.0)
    }

    @Test fun walkingAwayFromTheCarGivesTheCompassBack() {
        val f = HeadingFusion()
        val t = drive(f)
        repeat(30) { f.onGps(null, 1.2, t + it * 1000L) }
        assertThat(settle(f, 120.0, start = t + 31_000).heading).isWithin(1.0).of(120.0)
    }

    @Test fun aTremblingCompassDoesNotMoveTheArrow() {
        val f = HeadingFusion()
        settle(f, 90.0)
        val before = f.state.heading
        repeat(50) { f.onCompass(90.0 + (if (it % 2 == 0) 5 else -5), 10.0, 5_000L + it * 60) }
        assertThat(f.state.heading).isWithin(0.6).of(before)
    }

    @Test fun lostGpsBearingKeepsTheWayDriven() {
        val f = HeadingFusion()
        f.onGps(45.0, 20.0, 0)
        f.onGps(null, 20.0, 1000)
        f.onCompass(120.0, 10.0, 1100)
        assertThat(f.state.heading).isWithin(1.0).of(45.0)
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
