package io.github.jeelnadaa.waypoint.core.nav

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TripPaceTest {
    /** [seconds] of driving where every second covers [plan] planned ones. */
    private fun TripPace.go(seconds: Int, plan: Double, from: Pair<Long, Double> = 0L to 0.0, speed: Double = 10.0): Pair<Long, Double> {
        var (t, at) = from
        repeat(seconds) { moved(t, at, speed); t += 1000; at += plan }
        return t to at
    }

    @Test fun asPlannedNothingChanges() {
        val p = TripPace()
        p.go(600, 1.0)
        assertThat(p.adjust(1_200.0)).isWithin(1.0).of(1_200.0)
    }

    @Test fun heavyTrafficMakesTheRestLongerButNeverEndless() {
        val p = TripPace()
        p.go(600, 0.5)
        assertThat(p.factor).isGreaterThan(1.3)
        p.go(3_600, 0.1, 600_000L to 300.0)
        assertThat(p.factor).isAtMost(1.8)
        // Far ahead it may be different again.
        assertThat(p.adjust(7_200.0) / 7_200).isLessThan(p.adjust(600.0) / 600)
    }

    @Test fun oneRedLightIsNoTrafficJam() {
        val p = TripPace()
        val then = p.go(300, 1.0)
        p.go(45, 0.0, then, speed = 0.0)
        assertThat(p.factor).isLessThan(1.12)
    }

    @Test fun aBreakAndANewRouteDoNotCount() {
        val p = TripPace()
        val then = p.go(300, 1.0)
        p.go(1_800, 0.0, then, speed = 0.0)
        assertThat(p.factor).isLessThan(1.25)
        val before = p.factor
        p.moved(then.first + 1_801_000, 5_000.0, 10.0)
        assertThat(p.factor).isEqualTo(before)
    }
}
