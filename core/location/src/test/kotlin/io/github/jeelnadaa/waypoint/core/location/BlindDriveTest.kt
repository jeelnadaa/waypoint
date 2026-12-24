package io.github.jeelnadaa.waypoint.core.location

import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.RoadLine
import io.github.jeelnadaa.waypoint.core.model.RoadSpot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BlindDriveTest {
    private fun north(m: Double) = GeoPoint(28.6 + m / 111_195.0, 77.2)
    /** Three kilometres north, a point every 100 m; the tunnel is between 600 and 1600 m. */
    private val route = (0..30).map { north(it * 100.0) }
    private val line = RoadLine(route)
    private var trip: RoadKeeper.Trip? = RoadKeeper.Trip(route, vehicle = true, tunnels = listOf(6..16), stops = listOf(30))
    private val blind = BlindDrive { trip }

    private fun fix(m: Double, second: Double, speed: Double = 15.0, accuracy: Float = 5f) =
        LocationFix(north(m), accuracy, 0.0, speed, 0.0, (second * 1000).toLong(), RoadSpot(RoadSpot.Kind.ROUTE))

    private fun driveTo(m: Double, speed: Double = 15.0): Long {
        val seconds = 20
        for (s in 0..seconds) blind.seen(fix(m - (seconds - s) * speed, s.toDouble(), speed), s * 1000L)
        return seconds * 1000L
    }

    private fun along(f: LocationFix) = line.match(f.point).progress.distanceAlong

    @Test fun inATunnelTheTripGoesOnAtTheSpeedDriven() {
        val t = driveTo(550.0)
        assertThat(blind.estimate(t + 1_000)).isNull()
        val after40 = blind.estimate(t + 40_000)!!
        assertThat(along(after40)).isWithin(5.0).of(1_150.0)
        assertThat(after40.estimated).isTrue()
        assertThat(after40.road!!.kind).isEqualTo(RoadSpot.Kind.ROUTE)
        assertThat(after40.timeMs).isEqualTo(t + 40_000)
    }

    @Test fun itWaitsAtTheEndOfTheTunnel() {
        val t = driveTo(550.0)
        val late = blind.estimate(t + 110_000)!!
        assertThat(along(late)).isWithin(5.0).of(1_630.0)
        assertThat(late.speedMps).isNull()
        assertThat(blind.estimate(t + 600_000)).isNull()
    }

    @Test fun withoutATunnelOnlyAShortGapIsBridged() {
        val t = driveTo(1_900.0)
        assertThat(along(blind.estimate(t + 10_000)!!)).isWithin(5.0).of(2_050.0)
        assertThat(blind.estimate(t + 20_000)).isNull()
    }

    @Test fun neverUpToAStop() {
        val t = driveTo(2_880.0, speed = 8.0)
        assertThat(along(blind.estimate(t + 4_000)!!)).isLessThan(2_921.0)
        assertThat(blind.estimate(t + 12_000)).isNull()
    }

    @Test fun notWhenStandingWalkingOrOnAnotherRoad() {
        for (s in 0..5) blind.seen(fix(550.0, s.toDouble(), speed = 0.0), s * 1000L)
        assertThat(blind.estimate(15_000)).isNull()
        val t = driveTo(550.0)
        blind.seen(fix(565.0, 21.0).copy(road = RoadSpot(RoadSpot.Kind.OTHER)), t + 1_000)
        assertThat(blind.estimate(t + 10_000)).isNull()
        trip = trip!!.copy(vehicle = false)
        driveTo(550.0)
        assertThat(blind.estimate(30_000)).isNull()
    }

    /** In a tunnel the phone goes by mobile masts, a street or two off. */
    @Test fun aVaguePositionDoesNotTakeOver() {
        val t = driveTo(700.0)
        assertThat(blind.seen(fix(300.0, 25.0, speed = 0.0, accuracy = 400f), t + 5_000)).isFalse()
        assertThat(along(blind.estimate(t + 20_000)!!)).isWithin(5.0).of(1_000.0)
        // Later than any drive through could take, it is all there is.
        assertThat(blind.seen(fix(300.0, 900.0, speed = 0.0, accuracy = 400f), t + 900_000)).isTrue()
    }

    @Test fun aNewSpeedLimitListOfTheSameRoadChangesNothing() {
        val t = driveTo(550.0)
        trip = trip!!.copy(route = route.toList())
        assertThat(along(blind.estimate(t + 20_000)!!)).isWithin(5.0).of(850.0)
        trip = trip!!.copy(route = route.map { GeoPoint(it.lat, it.lon + 0.01) })
        assertThat(blind.estimate(t + 21_000)).isNull()
    }

    @Test fun theGapIsFilledOnceASecond() = runTest {
        val got = withTimeoutOrNull(200_000) {
            flow {
                for (s in 0..30) { emit(fix(100 + s * 15.0, s.toDouble())); delay(1_000) }
                delay(60_000)
                for (s in 91..95) { emit(fix(100 + s * 15.0, s.toDouble())); delay(1_000) }
            }.carriedOn(blind) { currentTime }.let { f -> val list = mutableListOf<LocationFix>(); try { f.collect { list += it; if (it.timeMs >= 95_000) throw Done() } } catch (_: Done) {}; list }
        }!!
        val guesses = got.filter { it.estimated }
        assertThat(guesses.size).isIn(57..60)
        guesses.forEach { assertThat(Geo.distance(it.point, north(100 + it.timeMs / 1000.0 * 15))).isLessThan(3.0) }
        got.zipWithNext { a, b -> assertThat(b.timeMs).isAtLeast(a.timeMs) }
    }

    private class Done : Exception()
}
