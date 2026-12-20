package io.github.jeelnadaa.waypoint.core.nav

import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.RouteStop
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.core.model.Units
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.junit.Test

class ValhallaClientTest {
    private lateinit var server: MockWebServer
    private lateinit var client: ValhallaClient
    private val fixture = javaClass.getResource("/valhalla_route.json")!!.readText()

    @Before fun setUp() {
        server = MockWebServer()
        server.start()
        client = ValhallaClient(server.url("").toString().trimEnd('/'), OkHttpClient())
    }

    @After fun tearDown() = server.close()

    @Test fun parsesMainRouteAndAlternative() = runTest {
        server.enqueue(MockResponse.Builder().body(fixture).build())
        val routes = client.route(listOf(RouteStop(GeoPoint(1.0, 1.0)), RouteStop(GeoPoint(2.0, 2.0))), TravelMode.DRIVE)
        assertThat(routes).hasSize(2)
        val main = routes[0]
        assertThat(main.distanceMeters).isWithin(0.1).of(4200.0)
        assertThat(main.durationSeconds).isWithin(0.1).of(720.0)
        assertThat(main.legs.single().maneuvers.map { it.type }).containsExactly(1, 15, 4).inOrder()
        assertThat(main.viaStreets.first()).isEqualTo("Grand Blvd")
        assertThat(main.points).isNotEmpty()
        assertThat(routes[1].viaStreets).containsExactly("Mission St")
    }

    @Test fun requestCarriesStopsInOrderWithPassThrough() = runTest {
        server.enqueue(MockResponse.Builder().body(fixture).build())
        val stops = listOf(
            RouteStop(GeoPoint(1.0, 1.0), headingDeg = 271.6),
            RouteStop(GeoPoint(1.5, 1.5), name = "Fuel", passThrough = false),
            RouteStop(GeoPoint(1.7, 1.7), passThrough = true),
            RouteStop(GeoPoint(2.0, 2.0)),
        )
        client.route(stops, TravelMode.BIKE, Units.IMPERIAL)
        val sent = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
        val locs = sent["locations"]!!.jsonArray.map { it.jsonObject }
        assertThat(locs.map { it["type"]!!.jsonPrimitive.content }).containsExactly("break", "break", "through", "break").inOrder()
        assertThat(locs[1]["name"]!!.jsonPrimitive.content).isEqualTo("Fuel")
        assertThat(locs[0]["heading"]!!.jsonPrimitive.content).isEqualTo("272") // reroutes keep the direction of travel
        assertThat(locs[1].containsKey("heading")).isFalse()
        assertThat(sent["costing"]!!.jsonPrimitive.content).isEqualTo("bicycle")
        assertThat(sent.containsKey("alternates")).isFalse() // no alternatives with stops
        assertThat(sent["directions_options"]!!.jsonObject["units"]!!.jsonPrimitive.content).isEqualTo("miles")
    }

    @Test fun serverErrorBecomesReadableException() = runTest {
        server.enqueue(MockResponse.Builder().code(400).body("""{"error":"No path could be found for input"}""").build())
        val e = runCatching {
            client.route(listOf(RouteStop(GeoPoint(1.0, 1.0)), RouteStop(GeoPoint(2.0, 2.0))), TravelMode.WALK)
        }.exceptionOrNull()
        assertThat(e).isInstanceOf(RoutingException::class.java)
        assertThat(e!!.message).contains("No path")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsTooManyStops() = runTest {
        client.route(List(11) { RouteStop(GeoPoint(1.0, it.toDouble())) }, TravelMode.DRIVE)
    }
}
