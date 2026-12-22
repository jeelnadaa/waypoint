package io.github.jeelnadaa.waypoint.core.location

import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import org.junit.Test

class FixFilterTest {
    private val m = 1 / 111_195.0
    private fun fix(north: Double, second: Double, speed: Double? = 14.0, accuracy: Float = 5f, east: Double = 0.0) =
        LocationFix(GeoPoint(north * m, east * m), accuracy, 0.0, speed, 0.0, (second * 1000).toLong())

    @Test fun drivingPassesThroughUnchanged() {
        val f = FixFilter()
        repeat(30) { i -> fix(i * 33.0, i.toDouble(), speed = 33.0).let { assertThat(f.accept(it)).isEqualTo(it) } }
    }

    @Test fun aJumpToTheSideIsIgnoredAndTheDriveGoesOn() {
        val f = FixFilter()
        repeat(5) { f.accept(fix(it * 14.0, it.toDouble())) }
        assertThat(f.accept(fix(70.0, 5.0, east = 120.0))).isNull()
        assertThat(f.accept(fix(84.0, 6.0, east = 130.0))).isNull()
        assertThat(f.accept(fix(98.0, 7.0))).isNotNull()
    }

    @Test fun aVagueFixIsIgnoredWhileGoodOnesArrive() {
        val f = FixFilter()
        f.accept(fix(0.0, 0.0))
        assertThat(f.accept(fix(20.0, 1.0, accuracy = 400f))).isNull()
        assertThat(f.accept(fix(0.0, 20.0, accuracy = 400f))).isNotNull() // better than nothing after a silence
    }

    @Test fun aRealMoveFarAwayIsAcceptedSoon() {
        val f = FixFilter()
        f.accept(fix(0.0, 0.0, speed = 0.0))
        val seen = (1..7).map { f.accept(fix(5_000.0, it.toDouble(), speed = 0.0)) }
        assertThat(seen.first()).isNull()
        assertThat(seen.last()!!.point.lat).isWithin(1e-9).of(5_000 * m)
    }

    @Test fun standingStillHoldsThePosition() {
        val f = FixFilter()
        val first = f.accept(fix(0.0, 0.0, speed = 0.0, accuracy = 10f))!!
        listOf(3.0, -4.0, 5.0, 2.0).forEachIndexed { i, n -> assertThat(f.accept(fix(n, i + 1.0, speed = 0.1, accuracy = 10f))!!.point).isEqualTo(first.point) }
        assertThat(f.accept(fix(6.0, 6.0, speed = 1.3, accuracy = 10f))!!.point).isNotEqualTo(first.point) // walking off
    }

    @Test fun lateOldFixesAreDropped() {
        val f = FixFilter()
        f.accept(fix(100.0, 10.0))
        assertThat(f.accept(fix(80.0, 8.0))).isNull()
    }
}
