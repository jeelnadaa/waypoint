package io.github.jeelnadaa.waypoint.navigation

import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.core.location.LocationFix
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Maneuver
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteLeg
import io.github.jeelnadaa.waypoint.core.model.RouteStop
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.core.themes.Lexicon
import io.github.jeelnadaa.waypoint.core.voice.Utterance
import io.github.jeelnadaa.waypoint.core.voice.VoiceDirector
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

    @Test fun offRouteReroutesFromHereWithHeadingAndRemainingStops() = runTest(UnconfinedTestDispatcher()) {
        var now = 0L
        val requests = mutableListOf<List<RouteStop>>()
        val session = NavigationSession(this, router = { s, _, _ -> requests += s; listOf(route()) }, say = {}, clock = { now })
        session.start(route(), stops, TravelMode.DRIVE, Units.METRIC, VoiceDirector(null, lexicon, Units.METRIC))
        repeat(7) { session.onFix(fix(0.004, 0.003, now, bearing = 95.0)); now += 1000 } // ~330 m east of the route
        assertThat(requests).hasSize(1)
        val req = requests.single()
        assertThat(req.first().headingDeg).isEqualTo(95.0)
        assertThat(req.drop(1).map { it.name }).containsExactly("Fuel", "Saloon").inOrder()
        assertThat(session.state.value!!.rerouting).isFalse()
    }

    @Test fun rerouteFailureIsReportedNotCrashing() = runTest(UnconfinedTestDispatcher()) {
        var now = 0L
        val session = NavigationSession(this, router = { _, _, _ -> throw java.io.IOException("offline") }, say = {}, clock = { now })
        session.start(route(), stops, TravelMode.DRIVE, Units.METRIC, VoiceDirector(null, lexicon, Units.METRIC))
        repeat(7) { session.onFix(fix(0.004, 0.003, now)); now += 1000 }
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
}
