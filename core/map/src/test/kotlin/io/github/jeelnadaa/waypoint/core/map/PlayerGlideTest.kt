package io.github.jeelnadaa.waypoint.core.map

import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.RoadLine
import org.junit.Test
import java.util.Random

/** Replays drives at 60 frames and 1 GPS fix a second. */
class PlayerGlideTest {
    private val m = 1 / 111_195.0
    private fun p(north: Double, east: Double = 0.0) = GeoPoint(north * m, east * m)
    private fun marker(at: GeoPoint, second: Double, speed: Double, course: Double?) =
        PlayerMarker(at, 5f, course ?: 0.0, 30.0, speedMps = speed, courseDeg = course, timeMs = (second * 1000).toLong() + 1)

    /** Metres moved in each frame. */
    private fun drive(seconds: Int, road: List<GeoPoint>?, frames: MutableList<PlayerMarker> = mutableListOf(), fixAt: (Int) -> PlayerMarker): List<Double> {
        val glide = PlayerGlide()
        for (s in 0 until seconds) {
            glide.retarget(fixAt(s), road)
            repeat(60) { frames += glide.frame(1 / 60.0)!! }
        }
        return frames.zipWithNext { a, b -> Geo.distance(a.point, b.point) }
    }

    @Test fun motorwayDriveIsSteadyWithoutARoad() {
        val steps = drive(20, null) { marker(p(it * 30.0), it.toDouble(), 30.0, 0.0) }.drop(60)
        assertThat(steps.min()).isGreaterThan(0.49) // 0.5 m a frame at 108 km/h
        assertThat(steps.max()).isLessThan(0.51)
    }

    @Test fun noisyFixesOnTheRouteNeverStopOrJumpTheArrow() {
        val random = Random(7)
        val road = listOf(p(0.0), p(2_000.0))
        val shown = mutableListOf<PlayerMarker>()
        val steps = drive(40, road, shown) { marker(p(it * 30.0 + random.nextGaussian() * 4, random.nextGaussian() * 6), it.toDouble(), 30.0 + random.nextGaussian(), random.nextGaussian() * 4) }.drop(120)
        assertThat(steps.min()).isGreaterThan(0.15)
        assertThat(steps.max()).isLessThan(0.95)
        // Sideways errors are gone: the arrow is on the road, pointing along it.
        shown.drop(120).forEach {
            assertThat(kotlin.math.abs(it.point.lon / m)).isLessThan(0.3)
            assertThat(kotlin.math.abs(Geo.angleDelta(it.headingDeg, 0.0))).isLessThan(1.0)
        }
    }

    /** A position is half a second old when it arrives: at 108 km/h the car is 15 m farther by then. */
    @Test fun theArrowIsWhereTheCarIsNowNotWhereItWas() {
        val road = listOf(p(0.0), p(2_000.0))
        for (line in listOf(road, null)) {
            val glide = PlayerGlide()
            val shown = mutableListOf<Double>()
            for (s in 0 until 20) {
                glide.retarget(marker(p(s * 30.0), s.toDouble(), 30.0, 0.0), line, lateS = 0.5)
                repeat(60) { f -> shown += glide.frame(1 / 60.0)!!.point.lat / m - (s + 0.5 + (f + 1) / 60.0) * 30.0 }
            }
            shown.drop(60).forEach { assertThat(kotlin.math.abs(it)).isLessThan(0.5) }
        }
    }

    /** Without a trip the road is recognised anew with every fix, a little further each time. */
    @Test fun aRoadThatIsKnownPieceByPieceIsAsSteadyAsAWholeOne() {
        val random = Random(3)
        val glide = PlayerGlide()
        val shown = mutableListOf<PlayerMarker>()
        for (s in 0 until 40) {
            val at = 100 + s * 12.0
            val road = listOf(p(at - 80), p(at - 30), p(at + 60))
            glide.retarget(marker(p(at + random.nextGaussian() * 3, random.nextGaussian() * 5), s.toDouble(), 12.0, random.nextGaussian() * 4).copy(road = road), road)
            repeat(60) { shown += glide.frame(1 / 60.0)!! }
        }
        val steps = shown.drop(120).zipWithNext { a, b -> (b.point.lat - a.point.lat) / m }
        assertThat(steps.min()).isAtLeast(0.0) // never back
        assertThat(steps.max()).isLessThan(0.45) // 0.2 m a frame at this speed
        shown.drop(120).forEach { assertThat(kotlin.math.abs(it.point.lon / m)).isLessThan(0.3) }
    }

    @Test fun aLockedArrowPointsAlongTheRoadWhileStandingHoweverThePhoneLies() {
        val road = listOf(p(0.0), p(500.0))
        fun shownFor(locked: Boolean): PlayerMarker {
            val glide = PlayerGlide()
            glide.retarget(marker(p(100.0), 0.0, 0.0, null).copy(headingDeg = 180.0, locked = locked), road)
            repeat(60) { glide.frame(1 / 60.0) }
            return glide.frame(1 / 60.0)!!
        }
        assertThat(Geo.angleDelta(shownFor(true).headingDeg, 0.0)).isWithin(1.0).of(0.0)
        assertThat(shownFor(false).headingDeg).isWithin(1.0).of(180.0) // on foot the phone turns it
    }

    /** The car's screen opens in the middle of a trip, long after the first bend. */
    @Test fun aNewMapPointsTheArrowAlongTheRoadFromTheFirstFrame() {
        val glide = PlayerGlide()
        glide.retarget(marker(p(205.0, 200.0), 0.0, 14.0, 90.0), listOf(p(0.0), p(205.0), p(205.0, 400.0)))
        assertThat(glide.frame(0.0)!!.headingDeg).isWithin(1.0).of(90.0)
    }

    @Test fun cornersFollowTheRoadInsteadOfCuttingIt() {
        val road = listOf(p(0.0), p(205.0), p(205.0, 400.0))
        val line = RoadLine(road)
        val shown = mutableListOf<PlayerMarker>()
        drive(30, road, shown) { marker(line.pointAt(it * 14.0), it.toDouble(), 14.0, if (it * 14.0 < 205) 0.0 else 90.0) }
        assertThat(shown.maxOf { line.match(it.point).nearestDistance }).isLessThan(0.5)
        val turns = shown.zipWithNext { a, b -> kotlin.math.abs(Geo.angleDelta(a.headingDeg, b.headingDeg)) }
        assertThat(turns.max()).isLessThan(5.0) // a turn, not a flip
        assertThat(shown.last().headingDeg).isWithin(1.0).of(90.0)
    }

    @Test fun stoppingNeverRollsBackwardsAndComesToRest() {
        val road = listOf(p(0.0), p(1_000.0))
        val glide = PlayerGlide()
        glide.retarget(marker(p(0.0), 0.0, 14.0, 0.0), road)
        var before = glide.frame(0.0)!!.point.lat
        fun run() = repeat(60) { glide.frame(1 / 60.0)!!.point.lat.let { assertThat(it).isAtLeast(before - 1e-12); before = it } }
        run()
        glide.retarget(marker(p(11.0), 1.0, 4.0, 0.0), road); run()
        glide.retarget(marker(p(12.0), 2.0, 0.0, null), road); run()
        run()
        assertThat(glide.settled).isTrue()
    }

    /** 60 m up the street and back on foot, with what a phone in the hand really reports. */
    private fun walkUpAndBack(speed: Double, course: (Double) -> Double?): MutableList<PlayerMarker> {
        val road = listOf(p(0.0), p(500.0))
        val random = Random(3)
        val shown = mutableListOf<PlayerMarker>()
        val turn = (60 / speed).toInt()
        drive(turn * 2, road, shown) { s ->
            val back = s > turn
            val at = if (back) 60 - (s - turn) * speed else s * speed
            marker(p(at + random.nextGaussian() * 1.5, random.nextGaussian() * 3), s.toDouble(), speed, course(if (back) 180.0 else 0.0)).copy(headingDeg = if (back) 180.0 else 0.0)
        }
        return shown
    }

    @Test fun walkingBackTakesTheArrowBackAndTurnsIt() {
        for (speed in listOf(0.6, 1.4, 2.0)) {
            val shown = walkUpAndBack(speed) { it }
            assertThat(shown.maxOf { it.point.lat / m }).isWithin(8.0).of(60.0)
            assertThat(shown.last().point.lat / m).isLessThan(10.0)
            assertThat(kotlin.math.abs(Geo.angleDelta(shown.last().headingDeg, 180.0))).isLessThan(5.0)
        }
    }

    @Test fun walkingBackWorksWithoutAGpsDirectionToo() {
        val shown = walkUpAndBack(1.2) { null }
        assertThat(shown.last().point.lat / m).isLessThan(12.0)
    }

    @Test fun theArrowCarriesOnThroughATunnel() {
        val road = listOf(p(0.0), p(1_000.0))
        val glide = PlayerGlide()
        glide.retarget(marker(p(100.0), 0.0, 20.0, 0.0), road)
        repeat(6 * 60) { glide.frame(1 / 60.0) }
        assertThat(glide.frame(0.0)!!.point.lat / m).isWithin(2.0).of(220.0)
    }

    @Test fun takingAnotherRoadLeavesTheRouteSmoothly() {
        val road = listOf(p(0.0), p(1_000.0))
        val shown = mutableListOf<PlayerMarker>()
        val steps = drive(20, road, shown) { if (it < 10) marker(p(it * 14.0), it.toDouble(), 14.0, 0.0) else marker(p(126.0, (it - 9) * 14.0), it.toDouble(), 14.0, 90.0) }
        assertThat(steps.drop(60).max()).isLessThan(1.3)
        assertThat(shown.last().point.lon / m).isWithin(15.0).of(154.0)
        assertThat(shown.last().headingDeg).isWithin(2.0).of(90.0)
    }

    @Test fun turningThePhoneWhileStandingTurnsTheArrow() {
        val glide = PlayerGlide()
        glide.retarget(marker(p(0.0), 0.0, 0.0, null), null)
        glide.frame(0.016)
        glide.retarget(marker(p(0.0), 0.0, 0.0, null).copy(headingDeg = 90.0), null)
        repeat(90) { glide.frame(1 / 60.0) }
        assertThat(glide.frame(0.0)!!.headingDeg).isWithin(0.5).of(90.0)
        assertThat(glide.settled).isTrue()
    }
}
