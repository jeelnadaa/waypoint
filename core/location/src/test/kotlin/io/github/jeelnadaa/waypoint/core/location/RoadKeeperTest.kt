package io.github.jeelnadaa.waypoint.core.location

import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.RoadLine
import io.github.jeelnadaa.waypoint.core.model.RoadMatch
import io.github.jeelnadaa.waypoint.core.model.RoadSpot
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.random.asJavaRandom

/** A divided road going north: the route on its left half, the oncoming half 15 m to the right, a service lane 14 m to the left. */
class RoadKeeperTest {
    private val m = 1 / 111_195.0
    private fun p(north: Double, east: Double) = GeoPoint(north * m, east * m)
    private fun road(east: Double, north: Boolean) = listOf(p(-500.0, east), p(5_000.0, east)).let { if (north) it else it.reversed() }

    private val route = road(0.0, north = true)
    private val roads = listOf(route, road(OPPOSITE, north = false), road(SERVICE, north = true))
    private var asked = 0

    /** What the routing engine does, for straight roads: the road that fits all positions best. */
    private fun match(trace: List<GeoPoint>, free: Boolean): RoadMatch? {
        asked++
        val way = Geo.bearing(trace.first(), trace.last())
        val best = roads.mapNotNull { r ->
            val along = abs(Geo.angleDelta(Geo.bearing(r[0], r[1]), way)) < 90
            if (!along && !free) return@mapNotNull null
            val line = RoadLine(if (along) r else r.reversed())
            Triple(line, trace.sumOf { line.match(it).nearestDistance }, !along)
        }.minByOrNull { it.second } ?: return null
        return RoadMatch(
            best.first.points,
            trace.map { q -> best.first.match(q).let { RoadMatch.Spot(it.progress.snapped, it.nearestDistance, it.roadBearing, best.third) } },
        )
    }

    private fun keeper(trip: RoadKeeper.Trip? = RoadKeeper.Trip(route, vehicle = true)) = RoadKeeper(::match) { trip }

    /** Drives north at 10 m/s, [east] metres beside the route after each second, seen by a GPS that drifts by [error] metres. */
    private suspend fun drive(k: RoadKeeper, seconds: IntRange, seed: Int = 1, error: Double = 0.0, speed: Double = 10.0, east: (Int) -> Double): List<LocationFix> {
        val random = Random(seed).asJavaRandom()
        val keep = exp(-1 / 60.0)
        var de = random.nextGaussian() * error
        var dn = random.nextGaussian() * error
        return seconds.map { s ->
            de = de * keep + random.nextGaussian() * error * sqrt(1 - keep * keep)
            dn = dn * keep + random.nextGaussian() * error * sqrt(1 - keep * keep)
            k.place(LocationFix(p(s * speed + dn, east(s) + de), 5f, 0.0, speed, 0.0, s * 1000L))
        }
    }

    @Test fun aDriftingGpsOnTheRouteIsNeverAnotherRoad() = runTest {
        repeat(10) { seed ->
            val out = drive(keeper(), 0..450, seed, error = 4.0) { 0.0 }
            assertThat(out.count { it.road?.kind == RoadSpot.Kind.OTHER }).isEqualTo(0)
        }
    }

    @Test fun theWrongSideOfTheRoadIsNoticedWithinSeconds() = runTest {
        val out = drive(keeper(), 0..80) { if (it < 40) 0.0 else OPPOSITE }
        val first = out.indexOfFirst { it.road?.kind == RoadSpot.Kind.OTHER }
        assertThat(first).isIn(41..46)
        assertThat(out[first].road!!.against).isTrue()
        // And shown there, not on the route beside it.
        assertThat(out.last().road!!.point!!.lon / m).isWithin(0.5).of(OPPOSITE)
        assertThat(out.last().road!!.line!!.last().lat).isGreaterThan(out.last().point.lat)
    }

    @Test fun aServiceLaneIsAnotherRoadButNotTheWrongSide() = runTest {
        val road = drive(keeper(), 0..80) { if (it < 40) 0.0 else SERVICE }.last().road!!
        assertThat(road.kind).isEqualTo(RoadSpot.Kind.OTHER)
        assertThat(road.against).isFalse()
        assertThat(road.point!!.lon / m).isWithin(0.5).of(SERVICE)
    }

    @Test fun backOnTheRouteIsKnownAtOnce() = runTest {
        val out = drive(keeper(), 0..100) { if (it in 40..70) OPPOSITE else 0.0 }
        assertThat(out[70].road!!.kind).isEqualTo(RoadSpot.Kind.OTHER)
        assertThat(out[74].road!!.kind).isEqualTo(RoadSpot.Kind.ROUTE)
    }

    @Test fun theDriftOfTheGpsIsTakenOut() = runTest {
        // 4 m off all the time: after a minute on a known road the position is on it.
        val out = drive(keeper(), 0..90) { 4.0 }
        assertThat(abs(out.last().point.lon / m)).isLessThan(2.0)
    }

    @Test fun withoutATripADrivenCarIsKeptOnItsRoad() = runTest {
        val out = drive(keeper(trip = null), 0..300, seed = 3, error = 4.0) { SERVICE }
        val placed = out.drop(10).mapNotNull { it.road }
        assertThat(placed.size).isAtLeast(270)
        assertThat(placed.all { it.kind == RoadSpot.Kind.ROAD }).isTrue()
        assertThat(placed.count { abs(it.point!!.lon / m - SERVICE) > 1 }).isLessThan(15)
    }

    @Test fun onFootNobodyIsPutOnTheRoad() = runTest {
        val strolling = drive(keeper(trip = null), 0..60, speed = 1.4) { 6.0 }
        val trip = drive(keeper(RoadKeeper.Trip(route, vehicle = false)), 0..60, speed = 1.4) { 6.0 }
        assertThat((strolling + trip).mapNotNull { it.road }).isEmpty()
        assertThat(asked).isEqualTo(0)
        assertThat(trip.last().point.lon / m).isWithin(0.01).of(6.0)
    }

    @Test fun atALightThePositionStandsStill() = runTest {
        val k = keeper()
        val stopped = drive(k, 0..30) { 0.0 }.last()
        repeat(20) { i ->
            val fix = k.place(LocationFix(p(300.0 + i % 3, 5.0 + i % 4), 5f, null, 0.0, 0.0, 31_000L + i * 1000))
            assertThat(fix.point).isEqualTo(stopped.point)
        }
    }

    @Test fun theSamePositionIsWorkedOutOnceForPhoneCarAndGuidance() = runTest {
        val k = keeper(trip = null)
        drive(k, 0..10) { 0.0 }
        val before = asked
        val fix = LocationFix(p(110.0, 0.0), 5f, 0.0, 10.0, 0.0, 11_000)
        val first = k.place(fix)
        val calls = asked
        assertThat(k.place(fix)).isSameInstanceAs(first)
        assertThat(calls).isGreaterThan(before)
        assertThat(asked).isEqualTo(calls)
    }

    @Test fun withoutDownloadedRoadsThePositionStaysAsItIs() = runTest {
        val k = RoadKeeper({ _, _ -> null }) { null }
        val out = drive(k, 0..20) { 6.0 }
        assertThat(out.mapNotNull { it.road }).isEmpty()
        assertThat(out.last().point.lon / m).isWithin(0.01).of(6.0)
    }

    private companion object {
        const val OPPOSITE = 15.0
        const val SERVICE = -14.0
    }
}
