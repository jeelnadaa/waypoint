package io.github.jeelnadaa.waypoint.navigation

import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.core.location.LocationFix
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Maneuver
import io.github.jeelnadaa.waypoint.core.model.RoadSpot
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteLeg
import io.github.jeelnadaa.waypoint.core.model.RouteStop
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.core.themes.Lexicon
import io.github.jeelnadaa.waypoint.core.voice.Utterance
import io.github.jeelnadaa.waypoint.core.voice.VoiceDirector
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Test

class NavigationSessionTest {
    private val km = 0.0089932
    private fun m(type: Int, idx: Int, s: String) = Maneuver(type, "", listOf(s), 0.0, 0.0, idx)

    /** Two legs: 1 km north to a stop, then 1 km north and a left turn, 0.5 km west. */
    private fun route(): Route {
        val a = GeoPoint(0.0, 0.0); val b = GeoPoint(km, 0.0); val c = GeoPoint(2 * km, 0.0); val d = GeoPoint(2 * km, -0.5 * km)
        return Route(
            listOf(
                RouteLeg(listOf(a, b), 1000.0, 100.0, listOf(m(1, 0, "Grand Blvd"), m(4, 1, ""))),
                RouteLeg(listOf(b, c, d), 1500.0, 150.0, listOf(m(1, 0, "Grand Blvd"), m(15, 1, "Harbor Ave"), m(4, 2, ""))),
            ),
            2500.0, 250.0, TravelMode.DRIVE,
        )
    }

    private val lexicon = Lexicon(mapOf("arrived" to JsonPrimitive("Bounty claimed"), "stop" to JsonPrimitive("Watering hole"), "start_navigation" to JsonPrimitive("Ride out")))
    private val stops = listOf(RouteStop(GeoPoint(0.0, 0.0)), RouteStop(GeoPoint(km, 0.0), "Fuel"), RouteStop(GeoPoint(2 * km, -0.5 * km), "Saloon"))

    private fun fix(lat: Double, lon: Double, t: Long, speed: Double = 14.0, bearing: Double? = 0.0) =
        LocationFix(GeoPoint(lat, lon), 5f, bearing, speed, 0.0, t)

    @Test fun driveSpeaksThemedLinesAndConsumesStops() = runTest(UnconfinedTestDispatcher()) {
        var now = 0L
        val said = mutableListOf<Utterance>()
        val session = NavigationSession(this, router = { _, _, _ -> error("no reroute expected") }, say = { said += it }, clock = { now })
        session.start(route(), stops, TravelMode.DRIVE, Units.METRIC, VoiceDirector(null, lexicon, Units.METRIC))
        // Drive north along the route, 14 m/s.
        var lat = 0.0
        while (lat <= 2 * km) { session.onFix(fix(lat, 0.0, now)); lat += 14 / 111_195.0; now += 1000 }
        var lon = 0.0
        while (lon >= -0.5 * km - 0.0003) { session.onFix(fix(2 * km, lon, now, bearing = 270.0)); lon -= 14 / 111_195.0; now += 1000 }

        val texts = said.map { it.text }
        assertThat(texts.first()).isEqualTo("Ride out.")
        assertThat(texts).contains("Watering hole 1 reached.")
        assertThat(texts.any { it.contains("turn left onto Harbor Ave") }).isTrue()
        assertThat(texts.last()).isEqualTo("Bounty claimed.")
        assertThat(session.state.value!!.remainingStops.map { it.name }).containsExactly("Saloon")
        assertThat(session.state.value!!.guidance!!.arrived).isTrue()
    }

    /** Known at the destination, also when the app is closed there without ending the trip. */
    @Test fun aTripTeachesHowLongThisDriverTakes() = runTest(UnconfinedTestDispatcher()) {
        var now = 0L
        var saved = 0
        val own = io.github.jeelnadaa.waypoint.core.nav.OwnPace()
        val session = NavigationSession(this, router = { _, _, _ -> error("no reroute expected") }, say = {}, clock = { now }, ownPace = own, onLearned = { saved++ })
        val from = GeoPoint(22.72, 75.86); val to = GeoPoint(from.lat + 5 * km, from.lon)
        // 5 km in the city, planned with 36 km/h and driven with 27.
        val route = Route(
            listOf(RouteLeg(listOf(from, to), 5000.0, 500.0, listOf(m(1, 0, "Ring Road").copy(lengthMeters = 5000.0, timeSeconds = 500.0), m(4, 1, "")))), 5000.0, 500.0, TravelMode.DRIVE,
            attributes = io.github.jeelnadaa.waypoint.core.model.RouteAttributes(listOf(io.github.jeelnadaa.waypoint.core.model.EdgeAttribute(0, 1, urban = true))),
        )
        session.start(route, listOf(RouteStop(from), RouteStop(to, "Khajrana")), TravelMode.DRIVE, Units.METRIC, VoiceDirector(null, lexicon, Units.METRIC))
        var lat = from.lat
        while (lat <= to.lat + 0.0002) { session.onFix(fix(lat, from.lon, now, speed = 7.5)); lat += 7.5 / 111_195.0; now += 1000 }
        assertThat(session.state.value!!.guidance!!.arrived).isTrue()
        assertThat(saved).isEqualTo(1)
        assertThat(own.hours * 3600).isWithin(30.0).of(500.0)
        assertThat(own.speedup(from, true, TravelMode.DRIVE)).isIn(com.google.common.collect.Range.closed(0.9, 0.97)) // one trip is no proof
        session.stop()
        assertThat(saved).isEqualTo(1) // and not twice
    }

    @Test fun offRouteReroutesFromHereWithHeadingAndRemainingStops() = runTest(UnconfinedTestDispatcher()) {
        var now = 0L
        val requests = mutableListOf<List<RouteStop>>()
        val session = NavigationSession(this, router = { s, _, _ -> requests += s; listOf(route()) }, say = {}, clock = { now })
        session.start(route(), stops, TravelMode.DRIVE, Units.METRIC, VoiceDirector(null, lexicon, Units.METRIC))
        session.onFix(fix(0.004, 0.0, now)); now += 1000
        repeat(7) { session.onFix(fix(0.004, 0.003 + it * 0.00013, now, bearing = 95.0)); now += 1000 } // driving away, ~330 m east of the route
        assertThat(requests).hasSize(1)
        val req = requests.single()
        assertThat(req.first().headingDeg).isEqualTo(95.0)
        assertThat(req.drop(1).map { it.name }).containsExactly("Fuel", "Saloon").inOrder()
        assertThat(session.state.value!!.rerouting).isFalse()
    }

    private fun beside(t: Long, north: Double, against: Boolean, kind: RoadSpot.Kind = RoadSpot.Kind.OTHER) =
        fix(north / 111_195.0, 15 / 111_195.0, t).copy(road = RoadSpot(kind, GeoPoint(north / 111_195.0, 16 / 111_195.0), null, against))

    @Test fun theWrongSideOfTheRoadGetsOneNewRouteFromThatVerySideAndANotice() = runTest(UnconfinedTestDispatcher()) {
        var now = 0L
        val quick = mutableListOf<List<RouteStop>>()
        val session = NavigationSession(this, router = { _, _, _ -> error("the quick one is asked") }, say = {}, clock = { now }, quickRouter = { s, _, _ -> quick += s; listOf(route()) })
        session.start(route(), stops, TravelMode.DRIVE, Units.METRIC, VoiceDirector(null, lexicon, Units.METRIC))
        session.onFix(fix(0.0009, 0.0, now)); now += 1000
        repeat(30) { session.onFix(beside(now, 110.0 + it * 14, against = true)); now += 1000 }
        assertThat(quick).hasSize(1)
        assertThat(quick.single().first().point.lon * 111_195).isWithin(0.1).of(16.0)
        assertThat(session.state.value!!.wrongSide).isTrue()
        // Off the wrong side, onto a service lane: a new way at once.
        session.onFix(beside(now, 540.0, against = false))
        assertThat(quick).hasSize(2)
        assertThat(session.state.value!!.wrongSide).isFalse()
    }

    @Test fun theNewRouteDoesNotWaitForLiveTraffic() = runTest(UnconfinedTestDispatcher()) {
        var now = 0L
        val traffic = CompletableDeferred<List<Route>>()
        val new = route().copy(durationSeconds = 400.0)
        val session = NavigationSession(this, router = { _, _, _ -> traffic.await() }, say = {}, clock = { now }, quickRouter = { _, _, _ -> listOf(new) })
        session.start(route(), listOf(stops.first(), stops.last()), TravelMode.DRIVE, Units.METRIC, VoiceDirector(null, lexicon, Units.METRIC))
        session.onFix(beside(now, 100.0, against = false)); now += 1000
        assertThat(session.state.value!!.route.durationSeconds).isEqualTo(400.0)
        assertThat(session.state.value!!.rerouting).isFalse()
        session.onFix(fix(0.0011, 0.0, now)) // other ways and traffic are asked for now, and guidance goes on
        assertThat(session.state.value!!.route.durationSeconds).isEqualTo(400.0)
        traffic.complete(emptyList())
        session.stop()
    }

    @Test fun aSecondWrongTurnStartsTheSearchAgain() = runTest(UnconfinedTestDispatcher()) {
        var now = 0L
        val asked = mutableListOf<CompletableDeferred<List<Route>>>()
        val session = NavigationSession(this, router = { _, _, _ -> emptyList() }, say = {}, clock = { now }, quickRouter = { _, _, _ -> CompletableDeferred<List<Route>>().also { asked += it }.await() })
        session.start(route(), stops, TravelMode.DRIVE, Units.METRIC, VoiceDirector(null, lexicon, Units.METRIC))
        repeat(8) { session.onFix(beside(now, 100.0 + it * 14, against = false)); now += 1000 }
        assertThat(asked).hasSize(2)
        assertThat(asked.first().isCancelled || !asked.first().isCompleted).isTrue()
        asked.last().complete(listOf(route().copy(durationSeconds = 77.0)))
        assertThat(session.state.value!!.route.durationSeconds).isEqualTo(77.0)
        session.stop()
    }

    @Test fun walkingBackFindsANewWayFromHereWithoutADirection() = runTest(UnconfinedTestDispatcher()) {
        var now = 0L
        val requests = mutableListOf<List<RouteStop>>()
        val session = NavigationSession(this, router = { s, _, _ -> requests += s; listOf(route()) }, say = {}, clock = { now })
        session.start(route(), stops, TravelMode.WALK, Units.METRIC, VoiceDirector(null, lexicon, Units.METRIC))
        val meters = (0..100).map { it * 1.3 } + (0..40).map { 130 - it * 1.3 }
        for (m in meters) { if (requests.isEmpty()) session.onFix(fix(m / 111_195.0, 0.0, now, speed = 1.3, bearing = if (now < 101_000) 0.0 else 180.0)); now += 1000 }
        assertThat(requests).hasSize(1)
        assertThat(requests.single().first().headingDeg).isNull()
        assertThat(requests.single().first().point.lat * 111_195).isWithin(20.0).of(95.0)
    }

    @Test fun recalibratingFarFromTheRouteFindsANewOneAtOnce() = runTest(UnconfinedTestDispatcher()) {
        var now = 0L
        var asked = 0
        val session = NavigationSession(this, router = { _, _, _ -> asked++; listOf(route()) }, say = {}, clock = { now })
        session.start(route(), stops, TravelMode.DRIVE, Units.METRIC, VoiceDirector(null, lexicon, Units.METRIC))
        session.onFix(fix(0.004, 0.0, now)); now += 1000
        session.rematch()
        session.onFix(fix(0.0041, 0.0, now, speed = 0.0, bearing = null)); now += 1000 // still on it: nothing to do
        assertThat(asked).isEqualTo(0)
        session.rematch()
        session.onFix(fix(0.0041, 0.002, now, speed = 0.0, bearing = null)) // 220 m beside it
        assertThat(asked).isEqualTo(1)
    }

    @Test fun aPassedThroughStopIsDoneAndNoRerouteLeadsBackToIt() = runTest(UnconfinedTestDispatcher()) {
        var now = 0L
        val session = NavigationSession(this, router = { _, _, _ -> error("no reroute expected") }, say = {}, clock = { now })
        val through = listOf(stops[0], RouteStop(GeoPoint(km / 2, 0.0), "Bridge", passThrough = true)) + stops.drop(1)
        session.start(route(), through, TravelMode.DRIVE, Units.METRIC, VoiceDirector(null, lexicon, Units.METRIC))
        var lat = 0.0
        while (lat <= 0.7 * km) { session.onFix(fix(lat, 0.0, now)); lat += 14 / 111_195.0; now += 1000 }
        assertThat(session.state.value!!.remainingStops.map { it.name }).containsExactly("Fuel", "Saloon").inOrder()
        while (lat <= 1.2 * km) { session.onFix(fix(lat, 0.0, now)); lat += 14 / 111_195.0; now += 1000 }
        assertThat(session.state.value!!.remainingStops.map { it.name }).containsExactly("Saloon")
        assertThat(session.state.value!!.stopsDone).isEqualTo(2)
    }

    @Test fun rerouteFailureIsReportedNotCrashing() = runTest(UnconfinedTestDispatcher()) {
        var now = 0L
        val session = NavigationSession(this, router = { _, _, _ -> throw java.io.IOException("offline") }, say = {}, clock = { now })
        session.start(route(), stops, TravelMode.DRIVE, Units.METRIC, VoiceDirector(null, lexicon, Units.METRIC))
        session.onFix(fix(0.004, 0.0, now)); now += 1000
        repeat(7) { session.onFix(fix(0.004, 0.003 + it * 0.00013, now, bearing = 90.0)); now += 1000 }
        assertThat(session.state.value!!.rerouteError).isEqualTo("offline")
    }

    @Test fun stopEndsTheSession() = runTest(UnconfinedTestDispatcher()) {
        val session = NavigationSession(TestScope(), router = { _, _, _ -> emptyList() }, say = {})
        session.start(route(), stops, TravelMode.DRIVE, Units.METRIC, VoiceDirector(null, lexicon, Units.METRIC))
        assertThat(session.active).isTrue()
        session.stop()
        assertThat(session.state.value).isNull()
        session.onFix(fix(0.0, 0.0, 0)) // ignored after stop
    }

    @Test fun arrivalRecordsXpAndAchievements() = runTest(UnconfinedTestDispatcher()) {
        var now = 0L
        val game = io.github.jeelnadaa.waypoint.game.GameRecorder(null, io = UnconfinedTestDispatcher(testScheduler)).also { it.init() }
        val session = NavigationSession(this, router = { _, _, _ -> emptyList() }, say = {}, clock = { now }, game = game)
        session.start(route(), stops, TravelMode.DRIVE, Units.METRIC, VoiceDirector(null, lexicon, Units.METRIC))
        var lat = 0.0
        while (lat <= 2 * km) { session.onFix(fix(lat, 0.0, now)); lat += 14 / 111_195.0; now += 1000 }
        var lon = 0.0
        while (lon >= -0.5 * km - 0.0003) { session.onFix(fix(2 * km, lon, now, bearing = 270.0)); lon -= 14 / 111_195.0; now += 1000 }
        testScheduler.advanceUntilIdle()
        val result = session.state.value!!.result!!
        assertThat(result.xp).isAtLeast(50 + 25) // arrival + one stop, plus distance
        assertThat(result.unlocked.map { it.name }).contains("FIRST_OBJECTIVE")
        assertThat(game.progress.value.objectives).isEqualTo(1)
        assertThat(game.progress.value.meters).isWithin(150.0).of(2500.0)
        assertThat(session.state.value!!.stopsDone).isEqualTo(1)
    }

    @Test fun endingEarlyStillCountsDistanceWithoutArrival() = runTest(UnconfinedTestDispatcher()) {
        var now = 0L
        val game = io.github.jeelnadaa.waypoint.game.GameRecorder(null, io = UnconfinedTestDispatcher(testScheduler)).also { it.init() }
        val session = NavigationSession(this, router = { _, _, _ -> emptyList() }, say = {}, clock = { now }, game = game)
        session.start(route(), stops, TravelMode.DRIVE, Units.METRIC, VoiceDirector(null, lexicon, Units.METRIC))
        var lat = 0.0
        while (lat <= 0.5 * km) { session.onFix(fix(lat, 0.0, now)); lat += 14 / 111_195.0; now += 1000 }
        session.stop()
        testScheduler.advanceUntilIdle()
        assertThat(game.progress.value.objectives).isEqualTo(0)
        assertThat(game.progress.value.meters).isWithin(50.0).of(500.0)
        assertThat(game.progress.value.xp).isGreaterThan(0)
    }

    @Test fun switchesRouteLiveAndKeepsPreviousAsAlternative() = runTest(UnconfinedTestDispatcher()) {
        val km1 = 0.0089932
        val a = GeoPoint(0.0, 0.0)
        val d = GeoPoint(2 * km1, 0.0)
        val rMain = Route(
            listOf(RouteLeg((0..10).map { GeoPoint(it * 0.2 * km1, 0.0) }, 2000.0, 600.0, listOf(m(1, 0, "Main Rd"), m(4, 10, "")))),
            2000.0, 600.0, TravelMode.DRIVE,
        )
        val rAlt = Route(
            listOf(RouteLeg((0..10).map { i -> GeoPoint(i * 0.2 * km1, if (i in 2..8) 0.01 else 0.0) }, 2200.0, 420.0, listOf(m(1, 0, "Bypass"), m(4, 10, "")))),
            2200.0, 420.0, TravelMode.DRIVE,
        )
        val session = NavigationSession(this, router = { _, _, _ -> emptyList() }, say = {})
        session.start(rMain, listOf(RouteStop(a), RouteStop(d, "Dest")), TravelMode.DRIVE, Units.METRIC, VoiceDirector(null, lexicon, Units.METRIC), alternatives = listOf(rAlt))
        assertThat(session.state.value!!.alternatives).containsExactly(rAlt)
        assertThat(session.switchRoute(1)).isTrue()
        assertThat(session.state.value!!.route.durationSeconds).isEqualTo(420.0)
        assertThat(session.state.value!!.alternatives.map { it.durationSeconds }).containsExactly(600.0)
    }

    @Test fun refreshesAlternativesPeriodicallyAndLoadsSpeedLimits() = runTest(UnconfinedTestDispatcher()) {
        var now = 0L
        var calls = 0
        val a = GeoPoint(0.0, 0.0)
        val d = GeoPoint(4 * km, 0.0)
        val rMain = Route(
            listOf(RouteLeg((0..10).map { GeoPoint(it * 0.4 * km, 0.0) }, 4000.0, 600.0, listOf(m(1, 0, "Main Rd"), m(4, 10, "")))),
            4000.0, 600.0, TravelMode.DRIVE,
        )
        val rFaster = Route(
            listOf(RouteLeg((0..10).map { i -> GeoPoint(i * 0.4 * km, if (i in 2..8) 0.015 else 0.0) }, 4200.0, 420.0, listOf(m(1, 0, "Expressway"), m(4, 10, "")))),
            4200.0, 420.0, TravelMode.DRIVE,
        )
        val session = NavigationSession(
            this,
            router = { _, _, _ -> calls++; listOf(rFaster) },
            say = {},
            clock = { now },
            attributeLookup = {
                io.github.jeelnadaa.waypoint.core.model.RouteAttributes(
                    listOf(io.github.jeelnadaa.waypoint.core.model.EdgeAttribute(0, 10, speedLimitKmh = 60.0)),
                )
            },
        )
        session.start(rMain, listOf(RouteStop(a), RouteStop(d, "Dest")), TravelMode.DRIVE, Units.METRIC, VoiceDirector(null, lexicon, Units.METRIC))
        testScheduler.advanceUntilIdle()
        session.onFix(fix(0.0, 0.0, now))
        assertThat(session.state.value!!.guidance!!.speedLimitKmh).isEqualTo(60.0)
        assertThat(calls).isEqualTo(0)

        now = NavigationSession.ALT_REFRESH_EVERY_MS + 1_000L
        session.onFix(fix(0.0, 0.0, now))
        testScheduler.advanceUntilIdle()
        assertThat(calls).isEqualTo(1)
        assertThat(session.state.value!!.alternatives).containsExactly(rFaster)
    }

    /** 2 km north; [detour] bends it east in the middle. */
    private fun northRoute(seconds: Double, detour: Boolean = false, from: Int = 0) = Route(
        listOf(RouteLeg((from..10).map { GeoPoint(it * 0.2 * km, if (detour && it in 6..9) 0.01 else 0.0) }, 2000.0 - from * 200, seconds,
            listOf(Maneuver(1, "", listOf(if (detour) "Bypass" else "Main Rd"), 2000.0 - from * 200, seconds, 0), Maneuver(4, "", emptyList(), 0.0, 0.0, 10 - from)))),
        2000.0 - from * 200, seconds, TravelMode.DRIVE,
    )
    private val oneStop = listOf(RouteStop(GeoPoint(0.0, 0.0)), RouteStop(GeoPoint(2 * km, 0.0), "Dest"))

    @Test fun alternativesAreComparedWithWhatIsLeftOfTheTrip() = runTest(UnconfinedTestDispatcher()) {
        var now = 0L
        // Half way there after two minutes; the other way takes 280 s from here, staying takes 300 s.
        val session = NavigationSession(this, router = { _, _, _ -> listOf(northRoute(300.0, from = 5), northRoute(280.0, detour = true, from = 5)) }, say = {}, clock = { now })
        session.start(northRoute(600.0), oneStop, TravelMode.DRIVE, Units.METRIC, VoiceDirector(null, lexicon, Units.METRIC))
        session.onFix(fix(0.98 * km, 0.0, now))
        now = NavigationSession.ALT_REFRESH_EVERY_MS + 1
        session.onFix(fix(km, 0.0, now))
        val s = session.state.value!!
        assertThat(s.alternatives).hasSize(1)
        // Not "5 minutes faster", which comparing with the whole 600 s would claim.
        assertThat(s.alternativeDeltas.single()).isWithin(8.0).of(-20.0)
    }

    @Test fun anAlternativeLeavesOnceItsForkIsPassed() = runTest(UnconfinedTestDispatcher()) {
        var now = 0L
        val session = NavigationSession(this, router = { _, _, _ -> emptyList() }, say = {}, clock = { now })
        session.start(northRoute(600.0), oneStop, TravelMode.DRIVE, Units.METRIC, VoiceDirector(null, lexicon, Units.METRIC), alternatives = listOf(northRoute(500.0, detour = true)))
        session.onFix(fix(0.5 * km, 0.0, now))
        assertThat(session.state.value!!.alternatives).hasSize(1)
        now += 1000
        session.onFix(fix(1.4 * km, 0.0, now))
        assertThat(session.state.value!!.alternatives).isEmpty()
        assertThat(session.state.value!!.alternativeDeltas).isEmpty()
    }

    @Test fun aNewVoiceSpeaksTheVeryNextLine() = runTest(UnconfinedTestDispatcher()) {
        var now = 0L
        val said = mutableListOf<Utterance>()
        val session = NavigationSession(this, router = { _, _, _ -> emptyList() }, say = { said += it }, clock = { now })
        session.start(route(), stops, TravelMode.DRIVE, Units.METRIC, VoiceDirector(null, lexicon, Units.METRIC))
        session.onFix(fix(0.0, 0.0, now))
        assertThat(said.last().text).isEqualTo("Ride out.")
        session.setDirector(VoiceDirector(null, Lexicon(mapOf("stop" to JsonPrimitive("Checkpoint"))), Units.METRIC), Units.METRIC)
        var lat = 0.0
        while (lat <= 1.05 * km) { now += 1000; lat += 14 / 111_195.0; session.onFix(fix(lat, 0.0, now)) }
        assertThat(said.map { it.text }).contains("Checkpoint 1 reached.")
    }

    @Test fun liveTrafficUpdatesTheRunningRoute() = runTest(UnconfinedTestDispatcher()) {
        var now = 0L
        val live = io.github.jeelnadaa.waypoint.core.model.RouteTraffic(1200.0, 600.0, listOf(io.github.jeelnadaa.waypoint.core.model.TrafficJam(7, 9, io.github.jeelnadaa.waypoint.core.model.JamLevel.STOPPED, 600.0)))
        val session = NavigationSession(this, router = { _, _, _ -> emptyList() }, say = {}, clock = { now }, trafficLookup = { live })
        session.start(northRoute(600.0), oneStop, TravelMode.DRIVE, Units.METRIC, VoiceDirector(null, lexicon, Units.METRIC))
        session.onFix(fix(0.98 * km, 0.0, now))
        now = NavigationSession.ALT_REFRESH_EVERY_MS + 1
        session.onFix(fix(km, 0.0, now))
        val s = session.state.value!!
        assertThat(s.route.traffic).isEqualTo(live)
        // 300 s of free road left plus the ten minute jam ahead.
        assertThat(s.guidance!!.secondsRemaining).isWithin(30.0).of(900.0)
    }
}
