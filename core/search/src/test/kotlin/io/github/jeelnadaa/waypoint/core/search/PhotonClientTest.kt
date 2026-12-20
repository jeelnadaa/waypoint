package io.github.jeelnadaa.waypoint.core.search

import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.junit.Test

class PhotonClientTest {
    private lateinit var server: MockWebServer
    private lateinit var client: PhotonClient

    private val body = """
        {"type":"FeatureCollection","features":[
          {"type":"Feature","geometry":{"type":"Point","coordinates":[-122.4192,37.7793]},
           "properties":{"osm_type":"N","osm_id":42,"name":"Blackline Coffee","street":"Harbor Ave","housenumber":"214","city":"Silver City","country":"Exampleland","osm_key":"amenity","osm_value":"cafe"}},
          {"type":"Feature","geometry":{"type":"Point","coordinates":[-122.4,37.78]},
           "properties":{"osm_type":"W","osm_id":7,"street":"Mission St","housenumber":"88","city":"Silver City"}},
          {"type":"Feature","geometry":{"type":"Point","coordinates":[1.0]},"properties":{"name":"Broken"}}
        ]}
    """.trimIndent()

    @Before fun setUp() {
        server = MockWebServer()
        server.start()
        client = PhotonClient(server.url("").toString().trimEnd('/'), OkHttpClient())
    }

    @After fun tearDown() = server.close()

    @Test fun parsesPlacesAndSkipsBrokenFeatures() {
        val places = PhotonClient.parse(body)
        assertThat(places).hasSize(2)
        assertThat(places[0].name).isEqualTo("Blackline Coffee")
        assertThat(places[0].subtitle).isEqualTo("214 Harbor Ave, Silver City, Exampleland")
        assertThat(places[0].category).isEqualTo("Cafe")
        assertThat(places[0].id).isEqualTo("N:42")
        assertThat(places[0].point.lat).isWithin(1e-9).of(37.7793)
        assertThat(places[1].name).isEqualTo("88 Mission St")
    }

    @Test fun searchSendsQueryAndBias() = runTest {
        server.enqueue(MockResponse.Builder().body(body).build())
        val places = client.search("coffee", near = GeoPoint(37.0, -122.0))
        assertThat(places).hasSize(2)
        val url = server.takeRequest().url
        assertThat(url.queryParameter("q")).isEqualTo("coffee")
        assertThat(url.queryParameter("lat")).isEqualTo("37.0")
        assertThat(url.encodedPath).isEqualTo("/api/")
    }

    @Test fun blankQueryMakesNoRequest() = runTest {
        assertThat(client.search("   ", null)).isEmpty()
        assertThat(server.requestCount).isEqualTo(0)
    }

    @Test fun reverseReturnsFirstPlace() = runTest {
        server.enqueue(MockResponse.Builder().body(body).build())
        assertThat(client.reverse(GeoPoint(37.0, -122.0))?.name).isEqualTo("Blackline Coffee")
        assertThat(server.takeRequest().url.encodedPath).isEqualTo("/reverse")
    }
}
