package io.github.jeelnadaa.waypoint.core.search

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.toList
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
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.zip.GZIPOutputStream

class PlacesSearchTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: MockWebServer
    private val http = OkHttpClient()
    private val cp = GeoPoint(28.6315, 77.2167) // Connaught Place

    @Before fun setUp() { server = MockWebServer(); server.start() }
    @After fun tearDown() { server.close() }

    private class Row(val name: String, val icon: String, val rank: Int, val at: GeoPoint, val extra: String = "", val phone: String? = null, val osm: Long? = null)

    /** The same layout tools/places/build_places.py writes. */
    private fun database(vararg rows: Row): File {
        val f = File(tmp.newFolder(), "p.db")
        val icons = listOf("cafe", "fuel", "restaurant", "monument", "locality", "road", "junction", "building", "village")
        BundledSQLiteDriver().open(f.absolutePath).use { db ->
            db.execSQL("create table meta(key text primary key, value text)")
            db.execSQL("create table label(id integer primary key, text text)")
            db.execSQL("create table area(id integer primary key, text text)")
            db.execSQL("create table place(id integer primary key, name text, icon int, label int, rank int, lat int, lon int, addr text, area int, phone text, web text, osm int)")
            db.execSQL("create virtual table search using fts5(name, extra, content='', columnsize=0, detail=column, tokenize=\"unicode61 remove_diacritics 2 categories 'L* N* Co Mc Mn'\")")
            db.execSQL("create table prominent(id integer primary key, place int)")
            db.execSQL("create virtual table top using fts5(name, extra, content='', columnsize=0, detail=column, tokenize=\"unicode61 remove_diacritics 2 categories 'L* N* Co Mc Mn'\")")
            db.execSQL("insert into meta values('schema','1'),('icons','[${icons.joinToString(",") { "\"$it\"" }}]')")
            db.execSQL("insert into label values(1,'Kind')")
            db.execSQL("insert into area values(1,'New Delhi')")
            val known = ArrayList<Pair<Long, Row>>()
            rows.groupBy { PlacesDb.quadkey(it.at, 16) }.forEach { (key, inTile) ->
                inTile.sortedByDescending { it.rank }.forEachIndexed { seq, r ->
                    val id = (key shl 20) or seq.toLong()
                    val phone = r.phone?.let { "'$it'" } ?: "null"
                    db.execSQL("insert into place values($id,'${r.name}',${icons.indexOf(r.icon)},1,${r.rank},${Math.round(r.at.lat * 1e6)},${Math.round(r.at.lon * 1e6)},'Block A',1,$phone,null,${r.osm ?: "null"})")
                    db.execSQL("insert into search(rowid,name,extra) values($id,'${r.name}','${r.extra}')")
                    if (r.rank >= 58) known += id to r
                }
            }
            known.sortedByDescending { it.second.rank }.forEachIndexed { i, (id, r) ->
                db.execSQL("insert into prominent values(${i + 1},$id)")
                db.execSQL("insert into top(rowid,name,extra) values(${i + 1},'${r.name}','${r.extra}')")
            }
        }
        return f
    }

    private fun at(dLat: Double, dLon: Double) = GeoPoint(cp.lat + dLat, cp.lon + dLon)

    private val delhi = arrayOf(
        Row("Indian Coffee House", "cafe", 40, at(0.001, 0.0), "cafe coffee"),
        Row("Indian Oil", "fuel", 50, at(0.004, 0.002), "petrol pump fuel", phone = "+9111"),
        Row("Bharat Petroleum", "fuel", 50, at(0.05, 0.04), "petrol pump fuel"),
        Row("Khan Chacha", "restaurant", 45, at(0.002, 0.003)),
        Row("Khan Chacha", "restaurant", 60, at(0.3, 0.3)),
        Row("India Gate", "monument", 80, at(-0.018, 0.013), osm = 105),
        Row("Hauz Khas", "locality", 74, at(-0.08, -0.01)),
        Row("Café Turtle", "cafe", 30, at(-0.03, 0.01)),
    )

    @Test fun famousPlacesAreFoundFromFarAwayBehindNearbyNamesakes() {
        val teaHouses = (1..60).map { Row("Taj Mahal Tea House $it", "cafe", 30, at(0.0004 * it, 0.0003 * it)) }
        val db = database(Row("Taj Mahal", "monument", 92, GeoPoint(27.1751, 78.0421)), *teaHouses.toTypedArray())
        assertThat(PlacesDb(db).use { it.search("taj mahal", cp) }.first().place.name).isEqualTo("Taj Mahal")
    }

    @Test fun hindiNamesAreFound() {
        val db = database(Row("Rajiv Chowk", "locality", 70, at(0.001, 0.001), extra = PlacesDb.normalize("राजीव चौक")))
        PlacesDb(db).use { for (q in listOf("राजीव चौक", "राजी", "चौक")) assertThat(it.search(q, cp).map { p -> p.place.name }).containsExactly("Rajiv Chowk") }
    }

    private val town = arrayOf(
        Row("Yogi Chowk", "junction", 58, at(0.004, 0.004)), Row("Palanpur Jakatnaka", "locality", 74, at(0.01, 0.0), extra = "indore gujarat"),
        Row("Khajrana", "locality", 57, at(0.02, 0.0), extra = "new delhi"), Row("Vraj Chowk", "junction", 58, at(0.0, 0.01)), Row("Laxmi Society", "building", 40, at(0.0, 0.012)),
        *Array(40) { Row("Hospital $it", "restaurant", 57, at(0.003 + it * 0.0001, 0.003), extra = "yogi chowk khajrana new delhi") },
    )

    @Test fun areasAndChowksComeBeforeTheShopsInThem() {
        PlacesDb(database(*town)).use { db ->
            for (q in listOf("yogi chowk", "yogichowk", "Yogi Chouk", "yogi chok")) assertThat(db.search(q, cp).first().place.name).isEqualTo("Yogi Chowk")
            assertThat(db.search("khajrana new delhi", cp).first().place.name).isEqualTo("Khajrana")
        }
    }

    @Test fun spellingSpacesAndExtraWordsAreForgiven() {
        PlacesDb(database(*town)).use { db ->
            for ((typed, name) in listOf(
                "palanpur jakat naka" to "Palanpur Jakatnaka", "palnpur" to "Palanpur Jakatnaka", "palanpur main gate" to "Palanpur Jakatnaka", "khajrna" to "Khajrana",
                "lakshmi soc" to "Laxmi Society", "near vraj chowk" to "Vraj Chowk", "vraj chowk circle" to "Vraj Chowk",
            )) assertThat("$typed -> ${db.search(typed, cp).firstOrNull()?.place?.name}").isEqualTo("$typed -> $name")
            assertThat(db.search("qwertyuiop", cp)).isEmpty()
        }
    }

    @Test fun aTypoMeansTheAreaNextDoorNotAFarVillage() {
        PlacesDb(database(*town, Row("Khajrna", "village", 30, at(8.0, 3.0)))).use { db ->
            assertThat(db.search("khajrna", cp).first().place.name).isEqualTo("Khajrana")
            assertThat(db.search("khajrna", at(8.0, 3.0)).first().place.name).isEqualTo("Khajrna")
        }
    }

    @Test fun halfTypedWordsFindWhatTheyBegin() {
        PlacesDb(database(*town)).use { db ->
            for (typed in listOf("kha", "khajr", "pal", "palanpur jak", "yogi cho")) assertThat(db.search(typed, cp).first().place.name).startsWith(typed.take(3).replaceFirstChar { it.uppercase() })
        }
    }

    @Test fun theMapShowsAreasOnlyTheDatabaseKnows() {
        PlacesDb(database(Row("Khajrana", "locality", 57, cp), Row("Rajiv Chowk", "locality", 60, cp, osm = 5), Row("MG Road", "road", 40, cp))).use { db ->
            assertThat(db.inView(GeoBox(cp.lat - 0.01, cp.lon - 0.01, cp.lat + 0.01, cp.lon + 0.01), 15.0).map { it.place.name }).containsExactly("Khajrana")
        }
    }

    @Test fun apostrophesDoNotMatter() {
        val db = database(Row("Karim''s", "restaurant", 40, at(0.01, 0.01)), Row("Karma Studio", "cafe", 40, at(0.001, 0.001)))
        PlacesDb(db).use { for (q in listOf("karims", "karim's", "Karim’s", "karim")) assertThat(it.search(q, cp).map { p -> p.place.name }).containsExactly("Karim's") }
    }

    @Test fun findsAnyWordPutsTheNearOneFirstAndIgnoresAccents() {
        PlacesDb(database(*delhi)).use { db ->
            assertThat(db.search("chacha", cp).map { it.rank }).containsExactly(45, 60).inOrder() // the near one, though the far one is better known
            assertThat(db.search("cafe turt", cp).first().place.name).isEqualTo("Café Turtle")
            assertThat(db.search("hauz", cp).first().place.icon).isEqualTo("locality")
            assertThat(db.search("india", cp).first().place.name).isEqualTo("India Gate") // prominent beats a nearer chain
            assertThat(db.search("\"; drop table place", cp)).isEmpty() // typed text is never SQL or search syntax
            assertThat(db.search("a", cp)).isEmpty()
        }
    }

    @Test fun nearbyWidensUntilThereIsEnough() {
        PlacesDb(database(*delhi)).use { db ->
            assertThat(db.nearby(setOf("fuel"), cp, limit = 1).map { it.place.name }).containsExactly("Indian Oil")
            assertThat(db.nearby(setOf("fuel"), cp, limit = 5).map { it.place.name }).containsExactly("Indian Oil", "Bharat Petroleum").inOrder()
            assertThat(db.nearby(setOf("no-such-badge"), cp)).isEmpty()
        }
    }

    @Test fun mapShowsImportantPlacesFirstAndSkipsWhatTheBaseMapDraws() {
        PlacesDb(database(*delhi)).use { db ->
            val box = GeoBox(cp.lat - 0.1, cp.lon - 0.1, cp.lat + 0.1, cp.lon + 0.1)
            assertThat(db.inView(box, 12.0)).isEmpty()
            val near = GeoBox(cp.lat - 0.03, cp.lon - 0.03, cp.lat + 0.03, cp.lon + 0.03)
            val names = db.inView(near, 17.0).map { it.place.name }
            assertThat(names).containsExactly("Indian Oil", "Khan Chacha", "Indian Coffee House").inOrder()
            assertThat(names).doesNotContain("India Gate") // already on the base map (it has an OSM id)
        }
    }

    @Test fun aTappedPlaceGetsItsPhoneFromTheDatabase() = runTest {
        val search = hybrid(database(*delhi))
        val tapped = io.github.jeelnadaa.waypoint.core.model.Place("poi", "Indian Oil", at(0.0041, 0.002))
        val rich = search.enrich(tapped)
        assertThat(rich.phone).isEqualTo("+9111")
        assertThat(rich.subtitle).isEqualTo("Block A, New Delhi")
        assertThat(search.enrich(tapped.copy(name = "Somewhere else")).phone).isEmpty()
    }

    private fun area(id: String = "india") = SearchArea(id, "India", listOf(68.0, 6.5, 97.5, 35.7), 1, PlacesDb.FORMAT, 8, 1, "", emptyList())

    private fun hybrid(db: File?) = HybridSearch(PhotonClient(server.url("").toString().trimEnd('/'), http), Dispatchers.Unconfined) {
        listOfNotNull(db?.let { InstalledSearchArea(area(), it.absolutePath) })
    }

    private val photonFuel = """{"features":[{"geometry":{"coordinates":[77.2177,28.6337]},"properties":{"osm_type":"W","osm_id":7,"name":"Indian Oil","osm_value":"fuel"}}]}"""

    @Test fun petrolPumpIsACategoryNotAName() = runTest {
        assertThat(PlaceCategory.fromQuery("Petrol pump near me")).isEqualTo(PlaceCategory.FUEL)
        assertThat(PlaceCategory.fromQuery("Indian Oil")).isNull()
        val local = hybrid(database(*delhi)).search("petrol pump", cp, onlineAllowed = true).toList().single()
        assertThat(local.category).isEqualTo(PlaceCategory.FUEL)
        assertThat(local.places.first().name).isEqualTo("Indian Oil")
        assertThat(server.requestCount).isEqualTo(0) // the database answered

        server.enqueue(MockResponse.Builder().body(photonFuel).build())
        val online = hybrid(null).search("fuel", cp, onlineAllowed = true).toList().single()
        assertThat(online.places.single().icon).isEqualTo("fuel")
        val request = server.takeRequest().url
        assertThat(request.encodedPath).isEqualTo("/reverse")
        assertThat(request.queryParameter("osm_tag")).isEqualTo("amenity:fuel")
    }

    @Test fun everydayWordsMeanAKindOfPlace() {
        val all = mapOf(
            "fuel station" to PlaceCategory.FUEL, "Fuel stations near me" to PlaceCategory.FUEL, "nearest petrol bunk" to PlaceCategory.FUEL, "show me petrol pumps" to PlaceCategory.FUEL,
            "cng" to PlaceCategory.FUEL, "find a coffee shop nearby" to PlaceCategory.CAFE, "ATMs" to PlaceCategory.ATM, "medical stores open now" to PlaceCategory.PHARMACY, "pharmacies" to PlaceCategory.PHARMACY,
            "puncture shop" to PlaceCategory.GARAGE, "police station" to PlaceCategory.POLICE, "mandir" to PlaceCategory.WORSHIP, "gym near me" to PlaceCategory.GYM, "movie theatre" to PlaceCategory.CINEMA,
            "places to eat" to PlaceCategory.FOOD, "ev charging station" to PlaceCategory.CHARGING, "bus stops" to PlaceCategory.TRANSIT, "where is the nearest hospital" to PlaceCategory.HOSPITAL,
        )
        all.forEach { (typed, kind) -> assertThat(PlaceCategory.parse(typed)).isEqualTo(Asked(kind, null, certain = true)) }
        assertThat(PlaceCategory.parse("atm in hauz khas")).isEqualTo(Asked(PlaceCategory.ATM, "hauz khas", certain = true))
        assertThat(PlaceCategory.parse("hauz khas petrol pump")).isEqualTo(Asked(PlaceCategory.FUEL, "hauz khas", certain = false))
        for (name in listOf("indian oil", "india gate", "sagar ratna", "near")) assertThat(PlaceCategory.parse(name)).isNull()
    }

    @Test fun aKindInAnAreaIsLookedForThere() = runTest {
        val db = database(*delhi, Row("Green Park Pump", "fuel", 30, at(-0.081, -0.011)), Row("Bank of Baroda", "building", 40, at(0.0, 0.002)))
        val search = hybrid(db)
        for (typed in listOf("petrol pump in hauz khas", "petrol pumps near hauz khas", "hauz khas fuel station", "fuel station hauz khaas")) {
            val r = search.search(typed, cp, onlineAllowed = false).toList().single()
            assertThat(r.category).isEqualTo(PlaceCategory.FUEL)
            assertThat(r.area!!.name).isEqualTo("Hauz Khas")
            assertThat(r.places.first().name).isEqualTo("Green Park Pump")
        }
        // A name that starts with a kind of place stays a name.
        val bank = search.search("bank of baroda", cp, onlineAllowed = false).toList().single()
        assertThat(bank.category).isNull()
        assertThat(bank.places.first().name).isEqualTo("Bank of Baroda")
    }

    @Test fun placesOnTheWayComeInDrivingOrderWithoutThePassedAndFarOnes() = runTest {
        fun north(km: Double, eastM: Double = 0.0) = GeoPoint(cp.lat + km * 0.0089932, cp.lon + eastM / 97_800)
        val db = database(
            Row("Passed", "fuel", 50, north(1.0)), Row("Second", "fuel", 30, north(9.0, 300.0)), Row("First", "fuel", 30, north(4.0, -20.0)),
            Row("Far off", "fuel", 90, north(6.0, 3_000.0)), Row("Cafe", "cafe", 50, north(5.0)), Row("Beyond", "fuel", 50, north(14.0)),
        )
        val road = io.github.jeelnadaa.waypoint.core.model.RoadLine(listOf(north(0.0), north(6.0), north(12.0)))
        val way = hybrid(db).along(PlaceCategory.FUEL, road, 2_000.0, onlineAllowed = false)
        assertThat(way.map { it.place.name }).containsExactly("First", "Second").inOrder()
        assertThat(way[0].ahead).isWithin(30.0).of(2_000.0)
        assertThat(way[1].off).isWithin(10.0).of(300.0)
        assertThat(hybrid(null).along(PlaceCategory.FUEL, road, 0.0, onlineAllowed = false)).isEmpty()
    }

    @Test fun aLongWayIsCoveredToItsEnd() = runTest {
        fun north(km: Double) = GeoPoint(cp.lat + km * 0.0089932, cp.lon)
        val rows = (1..80).map { Row("Town $it", "fuel", 50, north(it * 0.05)) } + Row("Highway", "fuel", 20, north(150.0)) + Row("Last", "fuel", 20, north(199.0))
        val road = io.github.jeelnadaa.waypoint.core.model.RoadLine(listOf(north(0.0), north(200.0)))
        val start = System.nanoTime()
        val way = hybrid(database(*rows.toTypedArray())).along(PlaceCategory.FUEL, road, 0.0, onlineAllowed = false)
        assertThat((System.nanoTime() - start) / 1e6).isLessThan(2_000.0)
        assertThat(way.map { it.place.name }).containsAtLeast("Highway", "Last")
        assertThat(way.size).isLessThan(12)
    }

    @Test fun shortLinksAreFollowedToTheirPlace() = runTest {
        val resolver = LinkResolver(http)
        server.enqueue(MockResponse.Builder().code(302).addHeader("Location", "/maps/place/India+Gate/@28.6,77.2,17z/data=!3d28.612912!4d77.2295097").build())
        server.enqueue(MockResponse.Builder().body("<html>").build())
        val found = resolver.resolve(io.github.jeelnadaa.waypoint.core.model.SharedPlace.Link(server.url("/x").toString()))
        assertThat(found).isEqualTo(io.github.jeelnadaa.waypoint.core.model.SharedPlace.At(GeoPoint(28.612912, 77.2295097), "India Gate"))
        server.enqueue(MockResponse.Builder().code(404).build())
        assertThat(resolver.resolve(io.github.jeelnadaa.waypoint.core.model.SharedPlace.Link(server.url("/y").toString()))).isNull()
    }

    @Test fun openingHoursOfAWholeListInOneRequest() = runTest {
        server.enqueue(MockResponse.Builder().body(
            """[{"osm_type":"node","osm_id":12,"extratags":{"opening_hours":"24/7"}},{"osm_type":"way","osm_id":5,"extratags":{"opening_hours":"by appointment"}},
                {"osm_type":"way","osm_id":6,"extratags":null}]""").build())
        val hours = PlaceDetailsClient(server.url("").toString().trimEnd('/'), http).hours(listOf(121, 52, 62, 0))
        assertThat(server.takeRequest().url.queryParameter("osm_ids")).isEqualTo("N12,W5,W6")
        assertThat(hours.keys).containsExactly(121L)
        assertThat(hours[121L]!!.isOpen(LocalDateTime.of(2026, 12, 22, 3, 0))).isTrue()
    }

    @Test fun answersAtOnceThenAddsOnlineResultsWithoutDuplicates() = runTest {
        server.enqueue(MockResponse.Builder().body(
            """{"features":[
              {"geometry":{"coordinates":[77.2297,28.6135]},"properties":{"osm_type":"N","osm_id":10,"name":"India Gate","osm_value":"monument"}},
              {"geometry":{"coordinates":[77.0,28.4]},"properties":{"osm_type":"N","osm_id":11,"name":"India Gate Colony","osm_value":"residential"}}]}""").build())
        val steps = hybrid(database(*delhi)).search("india gate", cp, onlineAllowed = true).toList()
        assertThat(steps.map { it.complete }).containsExactly(false, true).inOrder()
        assertThat(steps[0].places.map { it.name }).containsExactly("India Gate")
        assertThat(steps[1].places.map { it.name }).containsExactly("India Gate", "India Gate Colony").inOrder()
    }

    @Test fun aLostRequestIsRepeatedOnce() = runTest {
        server.enqueue(MockResponse.Builder().code(503).build())
        server.enqueue(MockResponse.Builder().body("{\"features\":[{\"geometry\":{\"coordinates\":[77.2297,28.6135]},\"properties\":{\"osm_type\":\"N\",\"osm_id\":10,\"name\":\"India Gate\",\"osm_value\":\"monument\"}}]}").build())
        val last = HybridSearch(PhotonClient(server.url("").toString().trimEnd('/'), http)) { emptyList() }.search("india gate", cp, onlineAllowed = true).toList().last()
        assertThat(last.places.map { it.name }).containsExactly("India Gate")
        assertThat(last.onlineFailed).isFalse()
        assertThat(server.requestCount).isEqualTo(2)
    }

    @Test fun aRequestThatHangsIsNotWaitedFor() = runTest {
        server.enqueue(MockResponse.Builder().headersDelay(15, java.util.concurrent.TimeUnit.SECONDS).body(photonFuel).build())
        server.enqueue(MockResponse.Builder().body(photonFuel).build())
        val search = HybridSearch(PhotonClient(server.url("").toString().trimEnd('/'), http), Dispatchers.Unconfined, patienceMs = 300) { emptyList() }
        val began = System.nanoTime()
        assertThat(search.search("fuel", cp, onlineAllowed = true).toList().single().places.map { it.name }).containsExactly("Indian Oil")
        assertThat((System.nanoTime() - began) / 1_000_000).isLessThan(8_000)
        assertThat(server.requestCount).isEqualTo(2)
    }

    @Test fun offlineOrBrokenServerStillFindsLocalPlaces() = runTest {
        val search = hybrid(database(*delhi))
        assertThat(search.search("khan", cp, onlineAllowed = false).toList().single().places).hasSize(2)
        repeat(2) { server.enqueue(MockResponse.Builder().code(500).build()) }
        val last = search.search("khan", cp, onlineAllowed = true).toList().last()
        assertThat(last.onlineFailed).isTrue()
        assertThat(last.places).hasSize(2)
        val broken = File(tmp.root, "broken.db").apply { writeText("not a database") }
        assertThat(hybrid(broken).search("khan", cp, onlineAllowed = false).toList().single().places).isEmpty()
    }

    // --- Download --------------------------------------------------------------------------------------------------

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    private fun served(content: ByteArray, damagePart: Int? = null): SearchArea {
        val gz = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(content) } }.toByteArray()
        val parts = gz.toList().chunked(gz.size / 2 + 1).mapIndexed { i, c ->
            val bytes = c.toByteArray()
            server.enqueue(MockResponse.Builder().body(Buffer().write(bytes)).build())
            SearchPart("places-india-2.db.gz.0$i", bytes.size.toLong(), if (i == damagePart) "0".repeat(64) else sha(bytes), server.url("/$i").toString())
        }
        return area().copy(version = 2, size = content.size.toLong(), sha256 = sha(content), parts = parts)
    }

    @Test fun installsInPartsAndReplacesTheOldVersion() = runTest {
        val installer = SearchAreaInstaller(http, tmp.root)
        val v2 = served(ByteArray(90_000) { (it * 7 % 251).toByte() })
        val progress = mutableListOf<Float>()
        installer.install(v2) { progress += it }
        assertThat(progress.last()).isWithin(1e-5f).of(1f)
        installer.install(served(ByteArray(50_000) { 3 }).copy(version = 3))
        val now = installer.installed().single()
        assertThat(now.area.version).isEqualTo(3)
        assertThat(File(now.path).length()).isEqualTo(50_000)
        assertThat(File(tmp.root, "india").list()!!.toList()).containsExactly("places-3.db", "area.json")
    }

    @Test fun aDamagedDownloadInstallsNothing() = runTest {
        val installer = SearchAreaInstaller(http, tmp.root)
        val e = runCatching { installer.install(served(ByteArray(90_000) { it.toByte() }, damagePart = 1)) }.exceptionOrNull() as SearchAreaException
        assertThat(e.error).isEqualTo(SearchAreaError.CHECKSUM)
        assertThat(installer.installed()).isEmpty()
    }

    @Test fun catalogIgnoresOtherFormatsAndUnsafeFiles() {
        fun entry(id: String, format: Int, file: String) =
            """{"id":"$id","name":"x","bbox":[0,0,1,1],"version":1,"format":$format,"size":1,"sha256":"a","parts":[{"file":"$file","size":1,"sha256":"a"}]}"""
        val json = """{"schema":1,"areas":[${entry("india", 1, "a.gz.00")},${entry("later", 9, "a")},${entry("evil", 1, "../a")}]}"""
        val areas = SearchAreaCatalog.parse(json, "https://github.com/o/r/releases/download/places/places.json")
        assertThat(areas.single().parts.single().url).isEqualTo("https://github.com/o/r/releases/download/places/a.gz.00")
    }

    // --- Place page -------------------------------------------------------------------------------------------------

    @Test fun openingHours() {
        val tuesday = LocalDateTime.of(2026, 12, 22, 12, 0)
        fun at(h: Int, m: Int = 0, day: Long = 0) = tuesday.plusDays(day).withHour(h).withMinute(m)
        val shop = OpeningHours.parse("Mo-Sa 10:00-13:30,16:00-21:00; Su off; PH off")!!
        assertThat(shop.status(at(12))).isEqualTo(OpeningHours.Status.Open(LocalTime.of(13, 30)))
        assertThat(shop.status(at(14))).isEqualTo(OpeningHours.Status.Closed(LocalTime.of(16, 0), null))
        assertThat(shop.status(at(22, day = 4))).isEqualTo(OpeningHours.Status.Closed(LocalTime.of(10, 0), java.time.DayOfWeek.MONDAY))
        val bar = OpeningHours.parse("18:00-02:00")!!
        assertThat(bar.status(at(1))).isEqualTo(OpeningHours.Status.Open(LocalTime.of(2, 0)))
        assertThat(OpeningHours.parse("24/7")!!.status(at(3))).isEqualTo(OpeningHours.Status.AlwaysOpen)
        // Anything unusual is "unknown", never guessed.
        listOf("sunrise-sunset", "Mo-Fr 9-17", "Jan-Mar 10:00-12:00", "by appointment", "Mo 25:00-26:00").forEach { assertThat(OpeningHours.parse(it)).isNull() }
    }

    @Test fun detailsComeFromTheOpenStreetMapObject() = runTest {
        server.enqueue(MockResponse.Builder().body(
            """[{"osm_type":"node","address":{"road":"Radial Road 5","suburb":"Connaught Place","city":"New Delhi","postcode":"110001"},
               "extratags":{"opening_hours":"Mo-Su 11:00-23:00","contact:phone":"+91 11 1; +91 2","cuisine":"kebab;north_indian","wheelchair":"yes"}}]""").build())
        val d = PlaceDetailsClient(server.url("").toString().trimEnd('/'), http).lookup(105811812051)!!
        assertThat(server.takeRequest().url.queryParameter("osm_ids")).isEqualTo("N10581181205")
        assertThat(d.address).isEqualTo("Radial Road 5, Connaught Place, New Delhi, 110001")
        assertThat(d.phone).isEqualTo("+91 11 1")
        assertThat(d.cuisine).isEqualTo("Kebab, North Indian")
        assertThat(d.hours).isNotNull()
        assertThat(PlaceDetailsClient.parse("[]")).isNull()
    }
}
