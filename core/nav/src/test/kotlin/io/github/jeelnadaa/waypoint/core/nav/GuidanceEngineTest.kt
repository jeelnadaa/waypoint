package io.github.jeelnadaa.waypoint.core.nav

import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Maneuver
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteLeg
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.core.model.Units
import org.junit.Test

/** Replays simulated drives (1 fix per second) through the engine. */
class GuidanceEngineTest {
    private val deg1km = 0.0089932 // ~1 km of latitude

    private fun m(type: Int, idx: Int, street: String) = Maneuver(type, "", listOf(street), 0.0, 0.0, idx)

    /** North 3 km, turn left onto "Harbor Ave", west 1 km, arrive. */
    private fun lRoute(): Route {
        val a = GeoPoint(0.0, 0.0)
        val b = GeoPoint(3 * deg1km, 0.0)
        val c = GeoPoint(3 * deg1km, -deg1km)
        return Route(listOf(RouteLeg(listOf(a, b, c), 4000.0, 300.0, listOf(m(1, 0, "Grand Blvd"), m(15, 1, "Harbor Ave"), m(4, 2, "")))), 4000.0, 300.0, TravelMode.DRIVE)
    }

    private class Drive(val route: Route, units: Units = Units.METRIC) {
        var time = 0L
        val engine = GuidanceEngine(route, units, { time })
        val events = mutableListOf<Pair<Double, GuidanceEvent>>()
        private val pts = route.points
        private val cum = DoubleArray(pts.size).also { for (i in 1 until pts.size) it[i] = it[i - 1] + Geo.distance(pts[i - 1], pts[i]) }

        fun at(d: Double): GeoPoint {
            val i = (1 until pts.size).firstOrNull { cum[it] >= d } ?: (pts.size - 1)
            val t = ((d - cum[i - 1]) / (cum[i] - cum[i - 1])).coerceIn(0.0, 1.0)
            return GeoPoint(pts[i - 1].lat + (pts[i].lat - pts[i - 1].lat) * t, pts[i - 1].lon + (pts[i].lon - pts[i - 1].lon) * t)
        }

        fun run(speedMps: Double, from: Double = 0.0, to: Double = cum.last() + 30) {
            var d = from
            while (d <= to) {
                val u = engine.update(at(d.coerceAtMost(cum.last())), speedMps, 5.0)
                u.events.forEach { events += d to it }
                d += speedMps
                time += 1000
            }
        }
    }

    @Test fun cityDriveAnnouncesAt500And200ThenNowThenArrives() {
        val drive = Drive(lRoute())
        drive.run(speedMps = 50 / 3.6)
        val types = drive.events.map { it.second.type }
        assertThat(types.first()).isEqualTo(GuidanceEventType.DEPART)
        val turns = drive.events.filter { it.second.type == GuidanceEventType.MANEUVER }
        assertThat(turns.map { it.second.bucket?.key }).containsExactly("500m", "200m", null).inOrder()
        assertThat(turns.all { it.second.maneuver!!.streetNames == listOf("Harbor Ave") }).isTrue()
        // "now" fires within the last ~30-60 m before the turn at 3 km.
        assertThat(turns.last().first).isIn(com.google.common.collect.Range.closed(2930.0, 3000.0))
        assertThat(types).containsAtLeast(GuidanceEventType.ARRIVE_SOON, GuidanceEventType.ARRIVED).inOrder()
        assertThat(types.count { it == GuidanceEventType.ARRIVED }).isEqualTo(1)
    }

    @Test fun oneWildPositionIsNoArrival() {
        val drive = Drive(lRoute())
        drive.run(speedMps = 50 / 3.6, to = 1000.0)
        // Another country, and 900 m beyond the destination: the nearest point of the route is its end both times.
        for (wild in listOf(GeoPoint(37.4, -122.1), GeoPoint(3 * deg1km, -1.9 * deg1km))) {
            val u = drive.engine.update(wild, 50 / 3.6, 5.0)
            assertThat(u.state.arrived).isFalse()
            assertThat(u.events.map { it.type }).containsNoneOf(GuidanceEventType.ARRIVED, GuidanceEventType.ARRIVE_SOON)
            drive.time += 1000
        }
        drive.events.clear()
        drive.run(speedMps = 50 / 3.6, from = 1040.0)
        // The trip carries on where it was, turn and arrival included.
        assertThat(drive.events.filter { it.second.type == GuidanceEventType.MANEUVER }.map { it.second.bucket?.key }).containsExactly("500m", "200m", null).inOrder()
        assertThat(drive.events.single { it.second.type == GuidanceEventType.ARRIVED }.first).isGreaterThan(3950.0)
    }

    @Test fun oneWildPositionTicksOffNoStop() {
        val a = GeoPoint(0.0, 0.0)
        val b = GeoPoint(3 * deg1km, 0.0)
        val c = GeoPoint(3 * deg1km, -deg1km)
        val route = Route(
            listOf(RouteLeg(listOf(a, b), 3000.0, 200.0, listOf(m(1, 0, "Grand Blvd"), m(4, 1, ""))), RouteLeg(listOf(b, c), 1000.0, 100.0, listOf(m(1, 0, "Harbor Ave"), m(4, 1, "")))),
            4000.0, 300.0, TravelMode.DRIVE,
        )
        val drive = Drive(route)
        drive.run(speedMps = 50 / 3.6, to = 500.0)
        assertThat(drive.engine.update(GeoPoint(5 * deg1km, 0.0), 14.0, 5.0).events.map { it.type }).doesNotContain(GuidanceEventType.ARRIVED_STOP)
        drive.events.clear()
        drive.run(speedMps = 50 / 3.6, from = 520.0)
        assertThat(drive.events.count { it.second.type == GuidanceEventType.ARRIVED_STOP }).isEqualTo(1)
    }

    @Test fun parkingBesideTheRoadIsStillAnArrival() {
        val drive = Drive(lRoute())
        drive.run(speedMps = 40 / 3.6, to = 3900.0)
        val u = drive.engine.update(GeoPoint(3 * deg1km + 50 / 111_320.0, -deg1km + 0.0001), 1.0, 12.0)
        assertThat(u.state.arrived).isTrue()
    }

    @Test fun theStopIsWhatComesNextOnceNoTurnIsLeftAndTheStreetIsKnown() {
        val drive = Drive(lRoute())
        drive.run(10.0, to = 2_000.0)
        val before = drive.engine.update(drive.at(2_000.0), 10.0, 5.0).state
        assertThat(before.upNext("Harbor").maneuver.streetNames).containsExactly("Harbor Ave")
        assertThat(drive.route.streetNow(before)).isEqualTo("Grand Blvd")
        drive.run(10.0, from = 2_000.0, to = 3_500.0)
        val last = drive.engine.update(drive.at(3_500.0), 10.0, 5.0).state
        assertThat(last.next).isNull()
        assertThat(last.upNext("Harbor").maneuver.streetNames).containsExactly("Harbor")
        assertThat(last.upNext("Harbor").distanceMeters).isWithin(40.0).of(500.0)
        assertThat(drive.route.streetNow(last)).isEqualTo("Harbor Ave")
    }

    @Test fun highwaySpeedAnnouncesEarly() {
        val drive = Drive(lRoute())
        drive.run(speedMps = 110 / 3.6)
        val turns = drive.events.filter { it.second.type == GuidanceEventType.MANEUVER }
        assertThat(turns.map { it.second.bucket?.key }).containsExactly("2km", "500m", null).inOrder()
        // 4 s of travel at 110 km/h is ~122 m: "now" comes ~100 m before the turn, earlier than in town.
        assertThat(3000.0 - turns.last().first).isAtLeast(90.0)
    }

    @Test fun startingCloseToATurnSkipsStaleFarAnnouncements() {
        val drive = Drive(lRoute())
        drive.run(speedMps = 50 / 3.6, from = 2700.0)
        val turns = drive.events.filter { it.second.type == GuidanceEventType.MANEUVER }
        // The 500 m point is already behind us: it is spoken once with the real distance, never replayed.
        assertThat(turns.map { it.second.bucket?.key }).containsExactly("300m", "200m", null).inOrder()
    }

    @Test fun imperialUnitsUseImperialBuckets() {
        val drive = Drive(lRoute(), Units.IMPERIAL)
        drive.run(speedMps = 50 / 3.6)
        val keys = drive.events.filter { it.second.type == GuidanceEventType.MANEUVER }.mapNotNull { it.second.bucket?.key }
        assertThat(keys).containsExactly("0.25mi", "500ft").inOrder()
    }

    /** Drives [fixes] (metres north and east of the start, course) once a second; the seconds at which it asks for a new route. */
    private fun reroutes(speed: Double, fixes: List<Triple<Double, Double, Double?>>, accuracy: (Int) -> Double = { 6.0 }): List<Int> {
        var time = 0L
        val engine = GuidanceEngine(lRoute(), Units.METRIC, { time })
        val m = 1 / 111_195.0
        return fixes.mapIndexedNotNull { i, (north, east, course) ->
            time = i * 1000L
            i.takeIf { engine.update(GeoPoint(north * m, east * m), speed, accuracy(i), course).rerouteNeeded }
        }
    }

    @Test fun aMissedTurnIsNoticedWithinSecondsOfDrivingAway() {
        // North on the route for 10 s, then a right turn and east.
        val away = reroutes(12.0, (0..10).map { Triple(it * 12.0, 0.0, 0.0) } + (1..12).map { Triple(120.0, it * 12.0, 90.0) })
        assertThat(away.first()).isAtMost(16)
        assertThat(away.zipWithNext { a, b -> b - a }.all { it >= 6 }).isTrue() // and not again within 6 s
    }

    @Test fun withoutADirectionItTakesFourSecondsAndComesAtMostEverySix() {
        val away = reroutes(10.0, listOf<Triple<Double, Double, Double?>>(Triple(500.0, 0.0, null)) + (1..25).map { Triple(500.0, 50.0 + it * 10.0, null) })
        assertThat(away).containsExactly(5, 11, 17, 23).inOrder()
    }

    @Test fun gpsSpikesNeverReroute() {
        // Between tall buildings: 30 m beside the road all the time, with a wild fix every four seconds.
        val fixes = (0..120).map { Triple(it * 12.0, if (it % 4 == 0) 95.0 else 30.0, if (it % 4 == 0) 70.0 else 0.0) }
        assertThat(reroutes(12.0, fixes)).isEmpty()
        assertThat(reroutes(12.0, fixes.map { Triple(it.first, it.second, null) })).isEmpty()
    }

    @Test fun driftWhileStandingNeverReroutes() {
        assertThat(reroutes(0.0, listOf<Triple<Double, Double, Double?>>(Triple(500.0, 0.0, null)) + (1..60).map { Triple(500.0 + it % 3, 60.0 + it % 5, null) })).isEmpty()
    }

    @Test fun aServiceLaneBesideTheRouteIsStillTheRoute() {
        assertThat(reroutes(12.0, (0..60).map { Triple(it * 12.0, 50.0, 2.0) })).isEmpty()
    }

    @Test fun walkingOutOfACarParkToTheRouteDoesNotReroute() {
        assertThat(reroutes(1.4, (0..60).map { Triple(300.0, 150.0 - it * 1.4, null) })).isEmpty()
    }

    @Test fun drivingTheRouteBackwardsAsksForANewOne() {
        assertThat(reroutes(12.0, (0..12).map { Triple(1_000.0 - it * 12.0, 3.0, 180.0) }).first()).isEqualTo(5)
    }

    @Test fun theRoadsKnowBetterThanTheDistance() {
        fun asks(sense: RoadSense, east: Double): List<Int> {
            var time = 0L
            val engine = GuidanceEngine(lRoute(), Units.METRIC, { time })
            val m = 1 / 111_195.0
            return (0..20).mapNotNull { i ->
                time = i * 1000L
                i.takeIf { engine.update(GeoPoint((500 + i * 12) * m, east * m), 12.0, 6.0, 0.0, sense).rerouteNeeded }
            }
        }
        assertThat(asks(RoadSense.LEFT, 15.0).first()).isEqualTo(0) // the other side of the road: at once
        assertThat(asks(RoadSense.WAIT, 15.0)).isEmpty()
        assertThat(asks(RoadSense.ON_ROUTE, 80.0)).isEmpty() // the GPS is off, the car is not
    }

    @Test fun walkingAroundAfterArrivingDoesNotReroute() {
        var time = 0L
        val engine = GuidanceEngine(lRoute(), Units.METRIC, { time })
        val end = lRoute().points.last()
        assertThat(engine.update(end, 5.0, 5.0).state.arrived).isTrue()
        repeat(60) { time += 1000; assertThat(engine.update(GeoPoint(end.lat, end.lon - it * 2 / 111_195.0), 1.4, 5.0).rerouteNeeded).isFalse() }
    }

    @Test fun poorGpsAccuracyWidensTheOffRouteLimit() {
        var time = 0L
        val engine = GuidanceEngine(lRoute(), Units.METRIC, { time })
        val near = GeoPoint(0.005, 0.0006) // ~67 m off
        var rerouted = false
        repeat(10) { rerouted = rerouted || engine.update(near, 10.0, accuracyMeters = 60.0).rerouteNeeded; time += 1000 }
        assertThat(rerouted).isFalse() // 67 m < 1.5 x 60 m accuracy
    }

    @Test fun multiStopRouteAnnouncesEachStop() {
        val a = GeoPoint(0.0, 0.0)
        val b = GeoPoint(deg1km, 0.0)
        val c = GeoPoint(2 * deg1km, 0.0)
        val route = Route(
            listOf(
                RouteLeg(listOf(a, b), 1000.0, 80.0, listOf(m(1, 0, "A"), m(4, 1, ""))),
                RouteLeg(listOf(b, c), 1000.0, 80.0, listOf(m(1, 0, "B"), m(4, 1, ""))),
            ),
            2000.0, 160.0, TravelMode.DRIVE,
        )
        val drive = Drive(route)
        drive.run(10.0)
        val stops = drive.events.filter { it.second.type == GuidanceEventType.ARRIVED_STOP }
        assertThat(stops.map { it.second.stopNumber }).containsExactly(1)
        assertThat(stops.single().first).isWithin(30.0).of(990.0)
        assertThat(drive.events.count { it.second.type == GuidanceEventType.ARRIVED }).isEqualTo(1)
    }

    @Test fun replaceRouteDoesNotRepeatDepart() {
        var time = 0L
        val engine = GuidanceEngine(lRoute(), Units.METRIC, { time })
        assertThat(engine.update(GeoPoint(0.0, 0.0), 0.0, 5.0).events.map { it.type }).contains(GuidanceEventType.DEPART)
        engine.replaceRoute(lRoute())
        assertThat(engine.update(GeoPoint(0.0, 0.0), 0.0, 5.0).events.map { it.type }).doesNotContain(GuidanceEventType.DEPART)
    }

    @Test fun bucketsSnapToNearest() {
        assertThat(DistanceBuckets.snap(230.0, Units.METRIC).key).isEqualTo("200m")
        assertThat(DistanceBuckets.snap(1300.0, Units.METRIC).key).isEqualTo("1.5km")
        assertThat(DistanceBuckets.snap(410.0, Units.IMPERIAL).key).isEqualTo("0.25mi")
    }

    @Test fun multiStopReportsNextStopAndOverallMetrics() {
        val a = GeoPoint(0.0, 0.0)
        val b = GeoPoint(0.0 + 0.0089932, 0.0) // ~1 km north
        val c = GeoPoint(0.0 + 3 * 0.0089932, 0.0) // ~3 km north (2 km second leg)
        val m = { type: Int, idx: Int -> Maneuver(type, "", emptyList(), 0.0, 0.0, idx) }
        val route = Route(
            listOf(
                RouteLeg(listOf(a, b), 1000.0, 120.0, listOf(m(1, 0), m(4, 1))),
                RouteLeg(listOf(b, c), 2000.0, 180.0, listOf(m(1, 0), m(4, 1))),
            ),
            3000.0, 300.0, TravelMode.DRIVE,
        )
        val engine = GuidanceEngine(route, Units.METRIC, { 0L })
        val midFirst = engine.update(GeoPoint(0.0 + 0.5 * 0.0089932, 0.0), 10.0, 5.0).state
        assertThat(midFirst.currentLegIndex).isEqualTo(0)
        assertThat(midFirst.nextStopDistanceRemaining).isWithin(25.0).of(500.0)
        assertThat(midFirst.nextStopSecondsRemaining).isWithin(5.0).of(60.0)
        assertThat(midFirst.distanceRemaining).isWithin(25.0).of(2500.0)
        assertThat(midFirst.secondsRemaining).isWithin(5.0).of(240.0)

        val midSecond = engine.update(GeoPoint(0.0 + 2.0 * 0.0089932, 0.0), 10.0, 5.0).state
        assertThat(midSecond.currentLegIndex).isEqualTo(1)
        assertThat(midSecond.nextStopDistanceRemaining).isWithin(25.0).of(1000.0)
        assertThat(midSecond.nextStopSecondsRemaining).isWithin(5.0).of(90.0)
        assertThat(midSecond.distanceRemaining).isWithin(25.0).of(1000.0)
        assertThat(midSecond.secondsRemaining).isWithin(5.0).of(90.0)
    }

    @Test fun replaceRouteClearsStopsReachedAfterReroute() {
        val km = 0.0089932
        val a = GeoPoint(0.0, 0.0)
        val b = GeoPoint(0.0 + km, 0.0)
        val c = GeoPoint(0.0 + 2 * km, 0.0)
        val m = { type: Int, idx: Int -> Maneuver(type, "", emptyList(), 0.0, 0.0, idx) }
        val twoLegs = Route(
            listOf(
                RouteLeg(listOf(a, b), 1000.0, 100.0, listOf(m(1, 0), m(4, 1))),
                RouteLeg(listOf(b, c), 1000.0, 100.0, listOf(m(1, 0), m(4, 1))),
            ),
            2000.0, 200.0, TravelMode.DRIVE,
        )
        val engine = GuidanceEngine(twoLegs, Units.METRIC, { 0L })
        val reached1 = engine.update(b, 10.0, 5.0).events
        assertThat(reached1.map { it.type }).contains(GuidanceEventType.ARRIVED_STOP)

        // After reaching stop 1, rerouting produces a fresh 2-leg route through remaining stops.
        val d = GeoPoint(0.0 + 3 * km, 0.0)
        val rerouted = Route(
            listOf(
                RouteLeg(listOf(b, c), 1000.0, 100.0, listOf(m(1, 0), m(4, 1))),
                RouteLeg(listOf(c, d), 1000.0, 100.0, listOf(m(1, 0), m(4, 1))),
            ),
            2000.0, 200.0, TravelMode.DRIVE,
        )
        engine.replaceRoute(rerouted)
        val midNewLeg0 = engine.update(GeoPoint(0.0 + 1.5 * km, 0.0), 10.0, 5.0).state
        assertThat(midNewLeg0.currentLegIndex).isEqualTo(0)
        val reachedNextStop = engine.update(c, 10.0, 5.0).events
        assertThat(reachedNextStop.map { it.type }).contains(GuidanceEventType.ARRIVED_STOP)
    }

    /** Walks to [to] metres and back to [back], 1.3 m/s, with GPS noise. Returns where a new route was asked for. */
    private fun walk(to: Double, back: Double): Double? {
        val drive = Drive(lRoute())
        val random = java.util.Random(5)
        fun step(d: Double): Boolean {
            val p = drive.at(d)
            val u = drive.engine.update(GeoPoint(p.lat + random.nextGaussian() * 2e-5, p.lon + random.nextGaussian() * 3e-5), 1.3, 8.0, null)
            drive.time += 1000
            return u.rerouteNeeded
        }
        var d = 0.0
        while (d < to) { if (step(d)) error("a new route while walking on, at $d"); d += 1.3 }
        while (d > back) { if (step(d)) return d; d -= 1.3 }
        return null
    }

    @Test fun walkingBackAsksForANewWay() {
        val at = walk(to = 150.0, back = 20.0)
        assertThat(at).isNotNull()
        assertThat(150.0 - at!!).isIn(com.google.common.collect.Range.closed(25.0, 50.0))
    }

    @Test fun aFewStepsBackDoNot() = assertThat(walk(to = 150.0, back = 132.0)).isNull()

    /** Without GPS the app took the car to drive on, but it had stopped: back to where it really is, without a new way. */
    @Test fun aCarThatStoppedInAGapDidNotTurnBack() {
        for (tooFar in listOf(20.0, 40.0, 165.0)) {
            val drive = Drive(lRoute())
            var asked = false
            fun at(d: Double, speed: Double, course: Double?) {
                asked = asked || drive.engine.update(drive.at(d), speed, 8.0, course).rerouteNeeded
                drive.time += 1000
            }
            var d = 0.0
            while (d < 500 + tooFar) { at(d, 11.0, 0.0); d += 11 }
            repeat(20) { at(500.0, 0.0, null) }
            assertThat(asked).isFalse()
        }
    }

    @Test fun crawlingBesideTheOtherLaneAfterAUTurnIsNotTurningBack() {
        // Out 200 m, U-turn, back 8 m beside it: standing in a queue the GPS jumps between the lanes.
        val lat = { m: Double -> m / 1000 * deg1km }
        val lane = 8.0 / 1000 * deg1km
        val pts = listOf(GeoPoint(0.0, 0.0), GeoPoint(lat(200.0), 0.0), GeoPoint(lat(200.0), lane), GeoPoint(0.0, lane))
        val drive = Drive(Route(listOf(RouteLeg(pts, 408.0, 60.0, listOf(m(1, 0, "A"), m(12, 1, "A"), m(4, 3, "")))), 408.0, 60.0, TravelMode.DRIVE))
        val random = java.util.Random(11)
        repeat(130) { i ->
            val u = drive.engine.update(GeoPoint(lat(i * 1.5), lane * 0.4 + random.nextGaussian() * 3e-5), 1.5, 8.0, null)
            drive.time += 1000
            assertThat(u.rerouteNeeded).isFalse()
        }
    }
}
