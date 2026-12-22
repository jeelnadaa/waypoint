package io.github.jeelnadaa.waypoint.core.nav

import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.IncidentKind
import io.github.jeelnadaa.waypoint.core.model.JamLevel
import io.github.jeelnadaa.waypoint.core.model.Maneuver
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteLeg
import io.github.jeelnadaa.waypoint.core.model.RouteTraffic
import io.github.jeelnadaa.waypoint.core.model.TrafficJam
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.core.model.delayAhead
import io.github.jeelnadaa.waypoint.core.model.timeline
import io.github.jeelnadaa.waypoint.core.model.withTraffic
import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.junit.Test

class TrafficClientTest {
    private lateinit var server: MockWebServer
    @Before fun setUp() { server = MockWebServer(); server.start() }
    @After fun tearDown() { server.close() }

    private val step = 0.001 // ~111 m of latitude

    /** 1.1 km straight north at longitude [lon], 11 points. */
    private fun route(lon: Double, seconds: Double, mode: TravelMode = TravelMode.DRIVE): Route {
        val pts = (0..10).map { GeoPoint(28.6 + it * step, lon) }
        return Route(listOf(RouteLeg(pts, 1112.0, seconds, listOf(Maneuver(1, "", listOf("Ring Road"), 1112.0, seconds, 0)))), 1112.0, seconds, mode)
    }

    private fun answer(lon: Double, seconds: Int, delay: Int, length: Int = 1110, sections: String = "") = """{"routes":[{
        "summary":{"lengthInMeters":$length,"travelTimeInSeconds":$seconds,"trafficDelayInSeconds":$delay},
        "legs":[{"points":[${(0..10).joinToString(",") { """{"latitude":${28.6 + it * step},"longitude":$lon}""" }}]}],
        "sections":[$sections]}]}"""

    private fun client(key: String? = "test-key") = TrafficClient(OkHttpClient(), { key }, server.url("/").toString().trimEnd('/'))

    @Test fun liveTimesReorderRoutesSoTheQuickestNowComesFirst() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                // The normally quicker road (77.20) is jammed right now.
                val jammed = request.url.encodedPath.contains("77.2:") || request.url.encodedPath.contains("77.2%3A")
                val jam = """{"sectionType":"TRAFFIC","startPointIndex":4,"endPointIndex":7,"magnitudeOfDelay":3,"delayInSeconds":240}"""
                return MockResponse(body = if (jammed) answer(77.2, 360, 240, sections = jam) else answer(77.3, 180, 0))
            }
        }
        val out = client().apply(listOf(route(77.2, 120.0), route(77.3, 170.0)))
        assertThat(out.map { it.durationSeconds }).containsExactly(180.0, 360.0).inOrder()
        val slow = out[1]
        assertThat(slow.freeFlowSeconds).isEqualTo(120.0)
        assertThat(slow.legs.single().durationSeconds).isWithin(0.1).of(360.0)
        val jam = slow.traffic!!.jams.single()
        assertThat(jam.level).isEqualTo(JamLevel.STOPPED)
        assertThat(jam.begin).isIn(3..4)
        assertThat(jam.end).isIn(7..8)
    }

    @Test fun withoutAKeyOrOnFootNothingIsAsked() = runTest {
        val routes = listOf(route(77.2, 120.0))
        assertThat(client(key = null).apply(routes)).isEqualTo(routes)
        assertThat(client().apply(listOf(route(77.2, 120.0, TravelMode.WALK))).single().traffic).isNull()
        assertThat(server.requestCount).isEqualTo(0)
    }

    @Test fun aServiceErrorKeepsTheNormalTimes() = runTest {
        server.enqueue(MockResponse(code = 403))
        val out = client().apply(listOf(route(77.2, 120.0)))
        assertThat(out.single().durationSeconds).isEqualTo(120.0)
        assertThat(out.single().traffic).isNull()
    }

    @Test fun anAnswerForAnotherRoadIsIgnored() {
        assertThat(TrafficClient.parseRoute(answer(77.2, 300, 0, length = 2400), route(77.2, 120.0))).isNull()
    }

    @Test fun incidentsAreReadWithKindPlaceAndRoad() {
        val found = TrafficClient.parseIncidents(
            """{"incidents":[
              {"type":"Feature","geometry":{"type":"LineString","coordinates":[[77.21,28.61],[77.22,28.62]]},
               "properties":{"id":"a1","iconCategory":1,"magnitudeOfDelay":2,"events":[{"description":"Accident"}],"roadNumbers":["NH48"],"delay":420}},
              {"type":"Feature","geometry":{"type":"Point","coordinates":[77.3,28.5]},
               "properties":{"id":"b2","iconCategory":8,"events":[{"description":"Closed"}],"from":"Mathura Road"}},
              {"type":"Feature","geometry":{"type":"Point","coordinates":[]},"properties":{"id":"broken","iconCategory":9}}]}""",
        )
        assertThat(found.map { it.kind }).containsExactly(IncidentKind.ACCIDENT, IncidentKind.CLOSED).inOrder()
        assertThat(found[0].point).isEqualTo(GeoPoint(28.61, 77.21))
        assertThat(found[0].road).isEqualTo("NH48")
        assertThat(found[1].road).isEqualTo("Mathura Road")
    }

    @Test fun theTimelinePutsAJamsDelayWhereTheJamIs() {
        val r = route(77.2, 100.0).withTraffic(RouteTraffic(300.0, 200.0, listOf(TrafficJam(4, 6, JamLevel.HEAVY, 200.0))))
        val t = r.timeline()
        assertThat(t.last()).isWithin(0.5).of(300.0)
        assertThat(t[4]).isWithin(1.0).of(40.0) // free road before the jam
        assertThat(t[6] - t[4]).isWithin(1.0).of(220.0) // the jam itself
        assertThat(r.delayAhead(0)).isEqualTo(200.0)
        assertThat(r.delayAhead(5)).isEqualTo(100.0)
        assertThat(r.delayAhead(6)).isEqualTo(0.0)
    }
}
