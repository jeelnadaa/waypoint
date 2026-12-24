package io.github.jeelnadaa.waypoint.core.map

import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.JamLevel
import io.github.jeelnadaa.waypoint.core.model.Maneuver
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteLeg
import io.github.jeelnadaa.waypoint.core.model.RouteTraffic
import io.github.jeelnadaa.waypoint.core.model.TrafficJam
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.core.nav.GuidanceEngine
import org.junit.Test

class RouteLinesTest {
    private val step = 0.001 // ~111 m

    /** 1.1 km north, then 1.1 km east; the turn is point 10. */
    private val pts = (0..10).map { GeoPoint(it * step, 0.0) } + (1..10).map { GeoPoint(10 * step, it * step) }
    private val turn = Maneuver(10, "", listOf("Harbor Ave"), 1112.0, 100.0, 10)
    private val route = Route(
        listOf(RouteLeg(pts, 2224.0, 200.0, listOf(Maneuver(1, "", listOf("Grand Blvd"), 1112.0, 100.0, 0), turn, Maneuver(4, "", emptyList(), 0.0, 0.0, 20)))),
        2224.0, 200.0, TravelMode.DRIVE,
        traffic = RouteTraffic(200.0, 60.0, listOf(TrafficJam(2, 5, JamLevel.SLOW, 20.0), TrafficJam(7, 12, JamLevel.STOPPED, 40.0))),
    )

    private fun guidanceAt(p: GeoPoint) = GuidanceEngine(route, Units.METRIC, clock = { 0L }).update(p, 12.0, 5.0).state

    @Test fun theDrivenPartOfTheRouteDisappears() {
        val here = GeoPoint(4.5 * step, 0.0)
        val line = RouteLines.trip(route, guidanceAt(here), emptyList(), emptyList()).single()
        assertThat(Geo.distance(line.points.first(), here)).isLessThan(2.0)
        assertThat(line.points.last()).isEqualTo(pts.last())
        // The jam behind is cut to what is left of it, the one ahead is whole.
        assertThat(line.jams.map { it.level }).containsExactly(JamLevel.SLOW, JamLevel.STOPPED).inOrder()
        assertThat(line.jams[0].points).hasSize(2)
        assertThat(line.jams[1].points).hasSize(6)
    }

    @Test fun alternativesAreNotDrawnBehindThePlayer() {
        val here = GeoPoint(4.5 * step, 0.0)
        val other = Route(listOf(RouteLeg(pts.take(8) + GeoPoint(7 * step, 10 * step) + pts.last(), 2400.0, 230.0, emptyList())), 2400.0, 230.0, TravelMode.DRIVE)
        val alt = RouteLines.trip(route, guidanceAt(here), listOf(other), listOf(30.0)).single { !it.primary }
        assertThat(Geo.distance(alt.points.first(), here)).isLessThan(2.0)
        assertThat(alt.points.last()).isEqualTo(pts.last())
    }

    @Test fun whileDrivingTheFirstStretchIsLeftToTheMovingArrow() {
        val here = GeoPoint(4.5 * step, 0.0)
        val line = RouteLines.trip(route, guidanceAt(here), emptyList(), emptyList(), speedMps = 15.0).single()
        val head = line.head!!
        assertThat(head.to - head.from).isWithin(0.1).of(24.0)
        assertThat(head.jam).isEqualTo(JamLevel.SLOW)
        val road = io.github.jeelnadaa.waypoint.core.model.RoadLine(pts)
        val stretch = road.slice(head.from + 10, head.to)
        assertThat(Geo.distance(stretch.last(), line.points.first())).isLessThan(0.1) // no gap
        assertThat(Geo.distance(stretch.first(), here)).isWithin(0.5).of(10.0)
        assertThat(line.jams[0].points.first()).isEqualTo(line.points.first()) // no jam colour behind the arrow
        assertThat(RouteLines.trip(route, guidanceAt(GeoPoint(10 * step, 9.95 * step)), emptyList(), emptyList(), speedMps = 15.0).single().head).isNull()
    }

    @Test fun alternativesSayWhatTheyCostFromHere() {
        val alt = route.copy(durationSeconds = 999.0)
        val lines = RouteLines.trip(route, null, listOf(alt, alt), listOf(-240.0, 180.0))
        assertThat(lines.drop(1).map { it.callout }).containsExactly("4 min faster\n2.2 km", "+3 min\n2.2 km").inOrder()
        assertThat(lines.drop(1).map { it.faster }).containsExactly(true, false).inOrder()
        assertThat(lines.drop(1).map { it.index }).containsExactly(1, 2).inOrder()
    }

    /** Leaves the route after 550 m, runs beside it and joins it at the end. */
    private val bypass = Route(
        listOf(RouteLeg(pts.take(6) + GeoPoint(5 * step, 10 * step) + pts.last(), 2300.0, 260.0, emptyList())), 2300.0, 260.0, TravelMode.DRIVE,
        traffic = RouteTraffic(260.0, 60.0, listOf(TrafficJam(5, 6, JamLevel.HEAVY, 60.0))),
    )

    @Test fun whileDrivingAnotherWayIsLabelledAtTheFork() {
        val fork = RouteLines.labelPoints(route, listOf(bypass), overview = false)
        assertThat(fork[0]).isNull()
        assertThat(Geo.distance(fork[1]!!, pts[5])).isWithin(15.0).of(50.0)
    }

    @Test fun lookingAtAllWaysTheirLabelsStandApartWithTimeAndDistance() {
        val here = GeoPoint(step, 0.0)
        val labels = RouteLines.labelPoints(route, listOf(bypass), overview = true, here = here)
        val lines = RouteLines.trip(route, guidanceAt(here), listOf(bypass), listOf(60.0), overview = true, labels = labels)
        val main = lines.single { it.primary }
        val other = lines.single { !it.primary }
        assertThat(main.callout).matches("\\d+ min\\n2.1 km")
        assertThat(other.callout).matches("\\d+ min\\n\\+1 min · 2.2 km")
        assertThat(Geo.distance(main.calloutPoint!!, other.calloutPoint!!)).isGreaterThan(400.0)
        assertThat(io.github.jeelnadaa.waypoint.core.model.RoadLine(pts).match(other.calloutPoint!!).nearestDistance).isGreaterThan(100.0)
        assertThat(other.jams.single().level).isEqualTo(JamLevel.HEAVY)
    }

    @Test fun choosingAWayMovesTheColourNotTheLabels() {
        val a = RouteLines.planning(listOf(route, bypass), 0)
        val b = RouteLines.planning(listOf(route, bypass), 1)
        assertThat(a.map { it.calloutPoint }).isEqualTo(b.map { it.calloutPoint })
        assertThat(b.map { it.primary }).containsExactly(false, true).inOrder()
        assertThat(a[0].callout).isEqualTo("3 min\n2.2 km")
        assertThat(a[1].callout).isEqualTo("4 min\n+1 min · 2.3 km")
    }

    @Test fun onlySignsOnTheWaysShownAreLeft() {
        fun sign(id: String, p: GeoPoint) = io.github.jeelnadaa.waypoint.core.model.TrafficIncident(id, io.github.jeelnadaa.waypoint.core.model.IncidentKind.ROADWORKS, p, "")
        val all = listOf(sign("on", GeoPoint(3 * step, 0.0002)), sign("beside", GeoPoint(3 * step, 0.002)), sign("other way", GeoPoint(5 * step, 5 * step)))
        assertThat(RouteLines.incidentsOn(listOf(pts, bypass.points), all).map { it.id }).containsExactly("on", "other way")
    }

    @Test fun theCameraShowsEveryPointInTheFreePart() {
        val points = listOf(GeoPoint(28.50, 77.05), GeoPoint(28.70, 77.30))
        val (at, zoom) = FitCamera.of(points, width = 420.0, height = 440.0)!!
        val world = 512 * Math.pow(2.0, zoom)
        points.forEach { p ->
            assertThat(Math.abs((p.lon - at.lon) / 360 * world)).isAtMost(420 / 2 - 60.0)
            assertThat(Math.abs((FitCamera.y(p.lat) - FitCamera.y(at.lat)) * world)).isAtMost(440 / 2 - 45.0)
        }
        assertThat(FitCamera.of(points.take(1), 400.0, 400.0)!!.second).isEqualTo(16.5)
        assertThat(FitCamera.of(points, 0.0, 400.0)).isNull()
    }

    @Test fun theTurnArrowBendsAroundTheNextTurnOnceItIsNear() {
        assertThat(RouteLines.turnArrow(route, guidanceAt(GeoPoint(2 * step, 0.0)))).isEmpty() // 890 m away
        val arrow = RouteLines.turnArrow(route, guidanceAt(GeoPoint(9 * step, 0.0)))
        assertThat(arrow).contains(pts[10])
        assertThat(Geo.distance(arrow.first(), pts[10])).isWithin(1.0).of(28.0)
        assertThat(Geo.distance(arrow.last(), pts[10])).isWithin(1.0).of(34.0)
        assertThat(arrow.last().lon).isGreaterThan(0.0) // points along the street being turned into
    }

    @Test fun theCameraWidensWithSpeedAndClosesInForTheTurn() {
        assertThat(DriveZoom.at(3.0, null)).isGreaterThan(DriveZoom.at(30.0, null))
        assertThat(DriveZoom.at(28.0, 5_000.0)).isLessThan(DriveZoom.at(28.0, 200.0))
    }
}
