package io.github.jeelnadaa.waypoint.core.map

import com.google.common.truth.Truth.assertThat
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.Buffer
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** tiles.pmtiles was written by the reference Python library: 9,000 scattered tiles that say where they are, in nested directories. */
class TileServerTest {
    @get:Rule val tmp = TemporaryFolder()
    private val whole = javaClass.classLoader!!.getResourceAsStream("tiles.pmtiles")!!.use { it.readBytes() }
    private val server = MockWebServer()
    private val asked = mutableListOf<RecordedRequest>()
    private var answers: (RecordedRequest) -> MockResponse = ::release
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val files = mutableMapOf<String, ByteArray>()

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                synchronized(asked) { asked += request }
                return answers(request)
            }
        }
        server.start()
    }

    @After fun stop() {
        scope.cancel()
        server.close()
    }

    /** Like a GitHub release: forwards to storage, which hands out pieces. */
    private fun release(r: RecordedRequest): MockResponse {
        val name = r.url.pathSegments.last()
        if (r.url.pathSegments.first() == "release" && !name.endsWith(".json")) return MockResponse(302, okhttp3.Headers.headersOf("Location", server.url("/storage/$name").toString()))
        val body = files[name] ?: return MockResponse(404)
        val range = r.headers["Range"]?.removePrefix("bytes=")?.split("-") ?: return MockResponse.Builder().body(Buffer().write(body)).build()
        val from = range[0].toInt()
        val to = range[1].toIntOrNull() ?: (body.size - 1)
        return MockResponse.Builder().code(206).body(Buffer().write(body, from, to - from + 1)).build()
    }

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    /** Cut inside a directory and inside tiles, so reads cross from one piece to the next. */
    private fun parts(): List<ByteArray> = listOf(whole.copyOfRange(0, 9_000), whole.copyOfRange(9_000, 70_001), whole.copyOfRange(70_001, whole.size))

    private fun local(list: List<ByteArray>): List<File> = list.mapIndexed { i, b -> tmp.newFile("p$i").apply { writeBytes(b) } }

    private fun client(state: () -> OfflineTilesState) = OkHttpClient.Builder().addInterceptor(TileServer(OkHttpClient(), File(tmp.root, "letters"), state = state)).build()

    private fun OkHttpClient.get(url: String): Response = newCall(Request.Builder().url(url).build()).execute()
    private fun building(z: Int, x: Int, y: Int) = TileServer.BUILDINGS.replace("{z}", "$z").replace("{x}", "$x").replace("{y}", "$y")

    @Test fun readsEveryTileOfAFileInPieces() {
        val tiles = PmTiles(PartBytes(local(parts())))
        assertThat(tiles.minZoom to tiles.maxZoom).isEqualTo(0 to 14)
        assertThat(PmTiles.tileId(14, 11650, 7001)).isEqualTo(309_580_092)
        assertThat(tiles.tile(0, 0, 0)!!.decodeToString()).isEqualTo("0/0/0")
        listOf(8140 to 5890, 7998 to 2682, 9838 to 16223, 11255 to 14707).forEach { (x, y) -> assertThat(tiles.tile(14, x, y)!!.decodeToString()).isEqualTo("14/$x/$y") }
        // Five tiles in a row that are the same are one entry.
        listOf(500 to 400, 501 to 400, 502 to 400, 502 to 401, 503 to 401).forEach { (x, y) -> assertThat(tiles.tile(10, x, y)!!.decodeToString()).isEqualTo("same") }
        assertThat(tiles.tile(10, 504, 401)).isNull()
        assertThat(tiles.tile(15, 0, 0)).isNull()
        // Any tile is either itself or nothing.
        var found = 0
        for (x in 0 until 16384 step 37) for (y in 0 until 16384 step 41) tiles.tile(14, x, y)?.let { found++; assertThat(it.decodeToString()).isEqualTo("14/$x/$y") }
        assertThat(found).isGreaterThan(0)
    }

    @Test fun aDownloadedCountryAnswersInsideItsOwnSquaresAndEverywhereWithoutInternet() {
        val map = BaseMap("india", "India", listOf(68.0, 6.0, 98.0, 36.0), 20261222, parts().indices.map { MapPart("p$it", 1, "") }, own = listOf(listOf(8140 shr 6, 5890 shr 6)))
        val state = OfflineTilesState(installedMaps = listOf(map), files = local(parts()).associateBy { it.name })
        files["5890.pbf"] = "online".toByteArray()
        files["2682.pbf"] = "online".toByteArray()
        fun url(x: Int, y: Int, z: Int = 14) = server.url("/planet/latest/$z/$x/$y.pbf").toString()
        val c = client { state }
        assertThat(c.get(url(8140, 5890)).body.string()).isEqualTo("14/8140/5890")
        assertThat(asked).isEmpty()
        // Inside the country with nothing to draw: no need to ask anybody.
        assertThat(c.get(url(8141, 5890)).code).isEqualTo(if (PmTiles(PartBytes(state.files.values.toList())).tile(14, 8141, 5890) == null) 204 else 200)
        // Elsewhere the internet knows better, as long as it is there.
        assertThat(c.get(url(7998, 2682)).body.string()).isEqualTo("online")
        server.close()
        assertThat(c.get(url(7998, 2682)).body.string()).isEqualTo("14/7998/2682")
        assertThat(c.get(url(0, 0, 0)).body.string()).isEqualTo("0/0/0")
        assertThat(runCatching { c.get(url(1, 1)) }.exceptionOrNull()).isInstanceOf(IOException::class.java)
    }

    @Test fun buildingsComeFromTheReleaseAFewBytesAtATimeAndFromThePhoneWhenDownloaded() {
        val name = "buildings-india-20261216-${8140 shr 6}-${5890 shr 6}.pmtiles"
        files[name] = whole
        val square = BuildingSquare(8140 shr 6, 5890 shr 6, name, whole.size.toLong(), sha(whole), 1, server.url("/release/$name").toString())
        var state = OfflineTilesState()
        val c = client { state }
        // Until the list is known the map must ask again later.
        assertThat(runCatching { c.get(building(14, 8140, 5890)) }.exceptionOrNull()).isInstanceOf(IOException::class.java)
        state = OfflineTilesState(buildings = listOf(BuildingArea("india", "India", 20261216, listOf(square))))
        assertThat(c.get(building(14, 8140, 5890)).body.string()).isEqualTo("14/8140/5890")
        assertThat(asked.sumOf { it.headers["Range"]!!.removePrefix("bytes=").split("-").let { (a, b) -> b.toLong() - a.toLong() + 1 } }).isLessThan(whole.size / 2L)
        // The storage address is remembered: one forward for all of it.
        assertThat(asked.count { it.url.pathSegments.first() == "release" }).isEqualTo(1)
        assertThat(c.get(building(14, 1, 1)).code).isEqualTo(204)
        val before = asked.size
        val onPhone = File(tmp.root, name).apply { writeBytes(whole) }
        state = state.copy(files = mapOf(name to onPhone))
        assertThat(c.get(building(14, 8140, 5890)).body.string()).isEqualTo("14/8140/5890")
        assertThat(asked.size).isEqualTo(before)
    }

    @Test fun lettersAreKeptForWhenThereIsNoInternet() {
        files["0-255.pbf"] = "letters".toByteArray()
        val c = client { OfflineTilesState() }
        val url = server.url("/fonts/Noto%20Sans%20Bold/0-255.pbf").toString()
        repeat(2) { assertThat(c.get(url).body.string()).isEqualTo("letters") }
        assertThat(asked).hasSize(1)
        assertThat(c.get(server.url("/fonts/Noto%20Sans%20Bold/256-511.pbf").toString()).code).isEqualTo(404)
    }

    private fun lists(): Pair<BaseMap, List<BuildingSquare>> {
        val map = BaseMap("india", "India", listOf(68.0, 6.0, 98.0, 36.0), 20261222,
            parts().mapIndexed { i, b -> MapPart("basemap-india-20261222.pmtiles.0$i", b.size.toLong(), sha(b)) }, listOf(listOf(181, 105)))
        parts().forEachIndexed { i, b -> files[map.parts[i].file] = b }
        val squares = listOf(181 to 105, 181 to 106).map { (x, y) -> BuildingSquare(x, y, "buildings-india-20261216-$x-$y.pmtiles", whole.size.toLong(), sha(whole), 9) }
        squares.forEach { files[it.file] = whole }
        fun part(p: TileFile) = """{"file":"${p.file}","size":${p.size},"sha256":"${p.sha256}"}"""
        files["basemap.json"] = """{"schema":1,"areas":[{"id":"india","name":"India","bbox":[68,6,98,36],"version":20261222,"parts":[${map.parts.joinToString(",") { part(it) }}],"own":[[181,105]]}]}""".toByteArray()
        files["buildings.json"] = """{"schema":1,"areas":[{"id":"india","name":"India","version":20261216,"cells":[${squares.joinToString(",") { """{"x":${it.x},"y":${it.y},"count":9,""" + part(it).drop(1) }}]}]}""".toByteArray()
        return map to squares
    }

    private fun store(dir: File) = TileStore(OkHttpClient(), dir, server.url("/release/basemap.json").toString(), server.url("/release/buildings.json").toString())

    private suspend fun OfflineTiles.until(what: (OfflineTilesState) -> Boolean) = withTimeout(20_000) { state.first(what) }

    @Test fun downloadsACountryAndItsBuildingsAndRemembersThem() = runBlocking {
        lists()
        val dir = File(tmp.root, "tiles")
        var letters = 0
        val tiles = OfflineTiles(store(dir), scope) { letters++ }
        tiles.refresh()
        val s = tiles.until { it.maps.isNotEmpty() && it.buildings.isNotEmpty() }
        val everything = s.maps[0].parts + s.buildings[0].cells
        assertThat(s.squaresIn(28.0, 75.0, 28.5, 75.5)).hasSize(1)
        tiles.download(everything)
        assertThat(tiles.state.value.isDownloading(everything)).isTrue()
        val done = tiles.until { it.queue.isEmpty() && it.installedMaps.isNotEmpty() && it.isComplete(everything) }
        assertThat(done.fraction(everything)).isEqualTo(1f)
        assertThat(done.error).isNull()
        assertThat(letters).isEqualTo(1)
        // After a restart, without internet.
        server.close()
        val again = OfflineTiles(store(dir), scope).until { it.installedMaps.isNotEmpty() }
        assertThat(again.isComplete(everything)).isTrue()
        assertThat(again.maps.single().size).isEqualTo(whole.size.toLong())
        val c = client { again }
        assertThat(c.get(building(14, 11650, 6800)).code).isAnyOf(200, 204)
        OfflineTiles(store(dir), scope).run {
            until { it.installedMaps.isNotEmpty() }
            removeMap("india")
            assertThat(state.value.installedMaps).isEmpty()
            assertThat(state.value.files).hasSize(2)
            removeBuildings()
            assertThat(state.value.files).isEmpty()
        }
        assertThat(dir.list()!!.toList()).containsExactly("basemap.json", "buildings.json")
        Unit
    }

    /** A new phone on a shaky connection: the extra buildings come as soon as their list can be had. */
    @Test fun aListThatDidNotComeIsAskedForAgain() = runBlocking {
        lists()
        var broken = 3
        answers = { r -> if (r.url.pathSegments.last() == "buildings.json" && broken-- > 0) MockResponse(503) else release(r) }
        val tiles = OfflineTiles(store(File(tmp.root, "tiles")), scope, askAgainMs = 20)
        tiles.refresh()
        assertThat(tiles.until { it.buildings.isNotEmpty() && !it.loading }.error).isNull()
        val times = synchronized(asked) { asked.count { it.url.pathSegments.last() == "buildings.json" } }
        assertThat(times).isEqualTo(4) // and then no more
        kotlinx.coroutines.delay(400)
        assertThat(synchronized(asked) { asked.count { it.url.pathSegments.last() == "buildings.json" } }).isEqualTo(4)
    }

    @Test fun aBrokenConnectionCarriesOnWhereItStoppedAndDamagedFilesAreRefused() = runBlocking {
        val (map, _) = lists()
        val dir = File(tmp.root, "tiles")
        val big = map.parts[1].file
        var cut = true
        answers = { r ->
            if (r.url.encodedPath == "/storage/$big" && cut) {
                cut = false
                MockResponse.Builder().body(Buffer().write(files[big]!!)).onResponseBody(SocketEffect.CloseSocket()).build()
            } else release(r)
        }
        val tiles = OfflineTiles(store(dir), scope)
        tiles.refresh()
        tiles.download(tiles.until { it.maps.isNotEmpty() }.maps[0].parts)
        tiles.until { it.installedMaps.isNotEmpty() }
        val tries = asked.filter { it.url.encodedPath == "/storage/$big" }
        assertThat(tries).hasSize(2)

        // The release got new files under old names: refuse what is not on the list.
        files[map.parts[0].file] = ByteArray(9_000)
        val other = File(tmp.root, "other")
        val refused = runCatching { store(other).fetch(tiles.state.value.maps[0].parts[0]) {} }.exceptionOrNull() as TilesException
        assertThat(refused.error).isEqualTo(TilesError.CHECKSUM)
        assertThat(other.list()!!.toList()).isEmpty()
    }

    /** The release as the builders leave it: new files and lists, no older files. */
    private fun newer() {
        listOf("basemap" to "20261222", "buildings" to "20261216").forEach { (kind, v) ->
            files.keys.filter { it.startsWith("$kind-") }.forEach { files[it.replace(v, "20270101")] = files.remove(it)!! }
            files["$kind.json"] = files["$kind.json"]!!.decodeToString().replace(v, "20270101").toByteArray()
        }
    }

    @Test fun whatIsHereIsBroughtUpToDateAndNothingElse() = runBlocking {
        lists()
        val dir = File(tmp.root, "tiles")
        OfflineTiles(store(dir), scope).run {
            refresh()
            val s = until { it.maps.isNotEmpty() && it.buildings.isNotEmpty() }
            download(s.maps[0].parts + s.buildings[0].cells.take(1))
            assertThat(until { it.queue.isEmpty() && it.installedMaps.isNotEmpty() && it.files.size == 4 }.updates).isEmpty()
        }
        newer()
        val tiles = OfflineTiles(store(dir), scope)
        tiles.until { it.installedMaps.isNotEmpty() }
        tiles.refresh() // asked for less than a day ago
        assertThat(tiles.until { !it.loading }.updates).isEmpty()
        tiles.refresh(now = true)
        val s = tiles.until { it.updates.isNotEmpty() }
        assertThat(s.updates).hasSize(4) // three parts of the map and the one square that is here
        assertThat(s.updatesOf(s.buildings[0].cells)).containsExactly(s.buildings[0].cells[0])
        tiles.download(s.updates)
        val done = tiles.until { it.updates.isEmpty() && it.installedMaps.single().version == 20270101 }
        assertThat(done.installedMaps.single().version).isEqualTo(20270101)
        assertThat(done.files.keys.all { "20270101" in it }).isTrue()
        assertThat(done.files).hasSize(4)
    }

    @Test fun aDownloadFromAnOldListGoesOnWithTheNewFiles() = runBlocking {
        lists()
        val dir = File(tmp.root, "tiles")
        val tiles = OfflineTiles(store(dir), scope)
        tiles.refresh()
        val s = tiles.until { it.maps.isNotEmpty() && it.buildings.isNotEmpty() }
        newer()
        tiles.download(s.buildings[0].cells + s.maps[0].parts)
        val done = tiles.until { it.error != null || (it.installedMaps.isNotEmpty() && it.files.size == 5) }
        assertThat(done.error).isNull()
        assertThat(done.installedMaps.single().version).isEqualTo(20270101)
        // Gone for good is an error, at once.
        files.keys.removeAll { it.startsWith("buildings-") }
        tiles.removeBuildings()
        tiles.download(done.buildings[0].cells)
        assertThat(tiles.until { it.error != null }.error).isEqualTo(TilesError.NETWORK)
    }

    @Test fun aNewVersionReplacesTheOldOneOnlyWhenItIsComplete() {
        val dir = File(tmp.root, "tiles").apply { mkdirs() }
        val store = store(dir)
        fun version(v: Int) = BaseMap("india", "India", listOf(0.0, 0.0, 1.0, 1.0), v, listOf(MapPart("basemap-india-$v.pmtiles.00", 3, ""), MapPart("basemap-india-$v.pmtiles.01", 3, "")))
        version(20261101).parts.forEach { File(dir, it.file).writeText("old") }
        store.install(version(20261101))
        File(dir, "basemap-india-20261201.pmtiles.00").writeText("new")
        assertThat(store.installedMaps().single().version).isEqualTo(20261101)
        File(dir, "basemap-india-20261201.pmtiles.01").writeText("new")
        store.install(version(20261201))
        assertThat(store.installedMaps().single().version).isEqualTo(20261201)
        assertThat(store.files().keys).containsExactly("basemap-india-20261201.pmtiles.00", "basemap-india-20261201.pmtiles.01")
    }
}
