package io.github.jeelnadaa.waypoint.core.routing

import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteStop
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.core.nav.Router
import io.github.jeelnadaa.waypoint.core.nav.ValhallaClient
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream

@OptIn(ExperimentalCoroutinesApi::class)
class RoutingTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: MockWebServer
    private val http = OkHttpClient()
    private val fixture = javaClass.getResource("/valhalla_route.json")!!.readText()

    @Before fun setUp() { server = MockWebServer(); server.start() }
    @After fun tearDown() { server.close() }

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun gzip(b: ByteArray) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()

    /** A fake tiles.tar split into [parts] gzipped parts, served by the mock server. */
    private fun area(tar: ByteArray, parts: Int = 2, breakPart: Int? = null, id: String = "monaco"): RoutingArea {
        val gz = gzip(tar)
        val chunk = (gz.size + parts - 1) / parts
        val pieces = gz.toList().chunked(chunk).map { it.toByteArray() }
        val listed = pieces.mapIndexed { i, p ->
            TilePart("routing-$id-1.tar.gz.%02d".format(i), p.size.toLong(), if (i == breakPart) "00".repeat(32) else sha(p), server.url("/p$i").toString())
        }
        pieces.forEach { server.enqueue(MockResponse.Builder().body(Buffer().write(it)).build()) }
        return RoutingArea(id, "Monaco", listOf(7.40, 43.72, 7.44, 43.76), 20261221, "3.9.2", tar.size.toLong(), sha(tar), listed)
    }

    @Test fun catalogKeepsOnlyAreasForThisEngineWithSafeNames() {
        val json = """{"schema":1,"areas":[
          {"id":"monaco","name":"Monaco","bbox":[7.4,43.72,7.44,43.76],"version":20261221,"valhalla":"3.9.2","tarSize":10,"tarSha256":"ab",
           "parts":[{"file":"routing-monaco-20261221.tar.gz.00","size":5,"sha256":"cd"}]},
          {"id":"old","name":"Old","bbox":[0,0,1,1],"version":1,"valhalla":"3.8.0","tarSize":10,"tarSha256":"ab","parts":[{"file":"a","size":1,"sha256":"x"}]},
          {"id":"evil","name":"Evil","bbox":[0,0,1,1],"version":1,"valhalla":"3.9.2","tarSize":10,"tarSha256":"ab","parts":[{"file":"../a","size":1,"sha256":"x"}]}]}"""
        val areas = RoutingCatalog.parse(json, "https://github.com/o/r/releases/download/routing/routing.json")
        assertThat(areas.map { it.id }).containsExactly("monaco")
        assertThat(areas[0].parts[0].url).isEqualTo("https://github.com/o/r/releases/download/routing/routing-monaco-20261221.tar.gz.00")
        assertThat(areas[0].contains(GeoPoint(43.7384, 7.4246))).isTrue()
        assertThat(areas[0].contains(GeoPoint(48.85, 2.35))).isFalse()
    }

    @Test fun installsSplitGzippedTilesAndChecksEverything() = runTest {
        val tar = ByteArray(300_000) { (it * 31 % 251).toByte() }
        val a = area(tar, parts = 3)
        val installer = RoutingAreaInstaller(http, tmp.root)
        val progress = mutableListOf<Float>()
        installer.install(a) { progress += it }
        val installed = installer.installed().single()
        assertThat(File(installed.tilesPath).readBytes()).isEqualTo(tar)
        assertThat(installed.area.version).isEqualTo(20261221)
        assertThat(progress.last()).isWithin(1e-6f).of(1f)
        assertThat(File(tmp.root, "monaco").list()!!.toList()).containsExactly("tiles.tar", "area.json")
    }

    @Test fun aDamagedPartIsRejectedAndNothingIsInstalled() = runTest {
        val a = area(ByteArray(200_000) { it.toByte() }, parts = 2, breakPart = 1)
        val installer = RoutingAreaInstaller(http, tmp.root)
        val e = runCatching { installer.install(a) }.exceptionOrNull() as RoutingAreaException
        assertThat(e.error).isEqualTo(AreaError.CHECKSUM)
        assertThat(installer.installed()).isEmpty()
        assertThat(File(tmp.root, "monaco/.tiles.tar.partial").exists()).isFalse()
    }

    @Test fun partsKeptFromAStoppedDownloadAreNotFetchedAgainAndDamagedOnesAreThrownAway() = runTest {
        val tar = ByteArray(300_000) { (it * 31 % 251).toByte() }
        val gz = gzip(tar)
        val a = area(tar, parts = 1)
        val dir = File(tmp.root, "monaco").apply { mkdirs() }
        val kept = File(dir, ".kept-${a.parts.single().file}").apply { writeBytes(gz) }
        File(dir, ".kept-older").writeText("x")
        val installer = RoutingAreaInstaller(http, tmp.root)
        installer.install(a)
        assertThat(server.requestCount).isEqualTo(0)
        assertThat(dir.list()!!.toList()).containsExactly("tiles.tar", "area.json")

        kept.writeBytes(ByteArray(gz.size))
        val e = runCatching { installer.install(a) }.exceptionOrNull() as RoutingAreaException
        assertThat(e.error).isEqualTo(AreaError.CHECKSUM)
        assertThat(dir.list()!!.toList()).containsExactly("tiles.tar", "area.json") // the roads in use are untouched
    }

    @Test fun tilesThatDoNotMatchTheCatalogAreRejected() = runTest {
        val a = area(ByteArray(50_000) { 7 }).copy(tarSha256 = "11".repeat(32))
        val e = runCatching { RoutingAreaInstaller(http, tmp.root).install(a) }.exceptionOrNull() as RoutingAreaException
        assertThat(e.error).isEqualTo(AreaError.CHECKSUM)
    }

    @Test fun managerListsInstallsAndRemoves() = runTest(UnconfinedTestDispatcher()) {
        val tar = ByteArray(10_000) { 3 }
        val gz = gzip(tar)
        val catalog = """{"schema":1,"areas":[{"id":"monaco","name":"Monaco","bbox":[7.4,43.72,7.44,43.76],"version":2,"valhalla":"3.9.2",
            "tarSize":${tar.size},"tarSha256":"${sha(tar)}","parts":[{"file":"m.tar.gz.00","size":${gz.size},"sha256":"${sha(gz)}"}]}]}"""
        server.enqueue(MockResponse.Builder().body(catalog).build())
        server.enqueue(MockResponse.Builder().body(Buffer().write(gz)).build())
        val m = RoutingAreaManager(RoutingCatalog(http, server.url("/routing.json").toString()), RoutingAreaInstaller(http, tmp.root), this)
        m.refresh().join()
        m.install(m.state.value.entries.single().area).join()
        assertThat(m.state.value.entries.single().installedVersion).isEqualTo(2)
        assertThat(m.state.value.installed.map { it.area.id }).containsExactly("monaco")
        m.remove("monaco")
        assertThat(m.state.value.installed).isEmpty()
    }

    @Test fun oldRoadsAreOfferedTheNewOnesAndAnOldListIsRenewedWhenItsFilesAreGone() = runTest(UnconfinedTestDispatcher()) {
        fun list(version: Int, tar: ByteArray) = gzip(tar).let { gz ->
            """{"schema":1,"areas":[{"id":"monaco","name":"Monaco","bbox":[7.4,43.72,7.44,43.76],"version":$version,"valhalla":"3.9.2",
            "tarSize":${tar.size},"tarSha256":"${sha(tar)}","parts":[{"file":"m$version.tar.gz.00","size":${gz.size},"sha256":"${sha(gz)}"}]}]}"""
        }
        fun manager() = RoutingAreaManager(RoutingCatalog(http, server.url("/routing.json").toString()), RoutingAreaInstaller(http, tmp.root), this)
        fun text(s: String) = server.enqueue(MockResponse.Builder().body(s).build())
        fun bytes(b: ByteArray) = server.enqueue(MockResponse.Builder().body(Buffer().write(gzip(b))).build())
        val old = ByteArray(10_000) { 3 }
        val new = ByteArray(12_000) { 4 }
        text(list(1, old)); bytes(old)
        manager().run { refresh().join(); install(state.value.entries.single().area).join() }

        val m = manager() // after a restart, without internet: what is here is on the list, and can be removed
        assertThat(m.state.value.entries.single().installedVersion).isEqualTo(1)
        text(list(2, new))
        m.refresh().join()
        assertThat(m.state.value.entries.single().updateAvailable).isTrue()

        val late = manager()
        late.remove("monaco")
        assertThat(late.state.value.entries.single().installed).isFalse()
        server.enqueue(MockResponse(404)); text(list(2, new)); bytes(new)
        late.install(late.state.value.entries.single().area).join()
        assertThat(late.state.value.entries.single().error).isNull()
        assertThat(late.state.value.entries.single().installedVersion).isEqualTo(2)
    }

    // --- Router choice --------------------------------------------------------------------------

    private val monaco = InstalledArea(RoutingArea("monaco", "Monaco", listOf(7.40, 43.72, 7.44, 43.76), 1, "3.9.2", 1, "x", emptyList()), "/tiles.tar")
    private val inMonaco = listOf(RouteStop(GeoPoint(43.7384, 7.4246)), RouteStop(GeoPoint(43.7311, 7.4197)))
    private val inParis = listOf(RouteStop(GeoPoint(48.85, 2.35)), RouteStop(GeoPoint(48.86, 2.36)))
    private var onlineCalls = 0
    private val online = object : Router {
        override suspend fun route(stops: List<RouteStop>, mode: TravelMode, units: io.github.jeelnadaa.waypoint.core.model.Units, others: Boolean): List<Route> {
            onlineCalls++
            return emptyList()
        }
    }
    private val requests = ValhallaClient("http://unused", http)

    @Test fun routesOnThePhoneWhenARegionCoversTheTrip() = runTest {
        val seen = mutableListOf<String>()
        val router = HybridRouter(online, requests, { listOf(monaco) }) { RouteEngine { req -> seen += req; fixture } }
        val routes = router.route(inMonaco, TravelMode.DRIVE)
        assertThat(routes).isNotEmpty()
        assertThat(router.lastSource).isEqualTo(HybridRouter.Source.DEVICE)
        assertThat(onlineCalls).isEqualTo(0)
        assertThat(seen.single()).contains("\"costing\":\"auto\"")
    }

    @Test fun usesTheServerOutsideDownloadedRegionsOrWhenThePhoneFails() = runTest {
        var opened = 0
        val router = HybridRouter(online, requests, { listOf(monaco) }) { opened++; RouteEngine { """{"error_code":171,"error":"No suitable edges"}""" } }
        router.route(inParis, TravelMode.DRIVE)
        assertThat(opened).isEqualTo(0) // Paris is not downloaded: the engine is not even opened
        assertThat(router.lastSource).isEqualTo(HybridRouter.Source.ONLINE)
        router.route(inMonaco, TravelMode.DRIVE)
        assertThat(onlineCalls).isEqualTo(2) // phone engine answered with an error -> server
        router.route(inMonaco, TravelMode.DRIVE)
        assertThat(opened).isEqualTo(1) // the engine stays open between routes
    }

    @Test fun positionsAreLaidOntoDownloadedRoadsOnly() = runTest {
        val body = """{"shape":"${io.github.jeelnadaa.waypoint.core.nav.Polyline.encode(inMonaco.map { it.point })}","edges":[{"forward":true,"traversability":"both"}],
            "matched_points":[{"type":"matched","edge_index":0,"lat":43.7384,"lon":7.4246,"distance_from_trace_point":2.5}]}"""
        val engine = object : RouteEngine {
            override fun routeJson(request: String): String = fixture
            override fun traceAttributesJson(request: String): String = body
        }
        val router = HybridRouter(online, requests, { listOf(monaco) }) { engine }
        val spot = router.match(listOf(inMonaco[0].point), TravelMode.DRIVE, free = false)!!.spots.single()!!
        assertThat(spot.distance).isEqualTo(2.5)
        assertThat(spot.against).isFalse()
        assertThat(router.match(listOf(inParis[0].point), TravelMode.DRIVE, free = false)).isNull()
        assertThat(onlineCalls).isEqualTo(0)
    }

    @Test fun traceAttributesUsesDeviceFirstThenFallsBackOnline() = runTest {
        val localAttrJson = """{"edges":[{"begin_shape_index":0,"end_shape_index":1,"speed_limit":50,"turn_lanes":"left|right"}]}"""
        val engine = object : RouteEngine {
            override fun routeJson(request: String): String = fixture
            override fun traceAttributesJson(request: String): String = localAttrJson
        }
        val onlineAttr = object : io.github.jeelnadaa.waypoint.core.nav.RouteAttributeLookup {
            var calls = 0
            override suspend fun attributes(route: Route): io.github.jeelnadaa.waypoint.core.model.RouteAttributes {
                calls++
                return io.github.jeelnadaa.waypoint.core.model.RouteAttributes(
                    listOf(io.github.jeelnadaa.waypoint.core.model.EdgeAttribute(0, 1, speedLimitKmh = 90.0)),
                )
            }
        }
        val router = HybridRouter(online, requests, { listOf(monaco) }, onlineAttr) { engine }
        val monacoRoute = Route(
            listOf(io.github.jeelnadaa.waypoint.core.model.RouteLeg(inMonaco.map { it.point }, 800.0, 60.0, emptyList())),
            800.0, 60.0, TravelMode.DRIVE,
        )
        val localAttrs = router.attributes(monacoRoute)
        assertThat(localAttrs.edgeAt(0)?.speedLimitKmh).isEqualTo(50.0)
        assertThat(onlineAttr.calls).isEqualTo(0)

        val parisRoute = Route(
            listOf(io.github.jeelnadaa.waypoint.core.model.RouteLeg(inParis.map { it.point }, 100.0, 10.0, emptyList())),
            100.0, 10.0, TravelMode.DRIVE,
        )
        assertThat(router.attributes(parisRoute).edgeAt(0)?.speedLimitKmh).isEqualTo(90.0)
        assertThat(onlineAttr.calls).isEqualTo(1)
    }
}
