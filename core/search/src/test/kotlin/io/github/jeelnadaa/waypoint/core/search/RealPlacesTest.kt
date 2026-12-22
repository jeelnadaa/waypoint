package io.github.jeelnadaa.waypoint.core.search

import com.google.common.truth.Truth.assertWithMessage
import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.system.measureNanoTime

/** Real searches on a real database: set WAYPOINT_PLACES_DB to a places file covering Delhi (tools/places). Skipped without one. */
class RealPlacesTest {
    private val file = System.getenv("WAYPOINT_PLACES_DB")?.let(::File)

    /**
     * Any other town: WAYPOINT_PLACES_CASES is a text file with "lat,lon" on the first line, then "what people type = the name that
     * must come first" per line.
     */
    @Test fun findsWhatPeopleTypeInATownOfYourChoice() {
        val cases = System.getenv("WAYPOINT_PLACES_CASES")?.let(::File)
        val db = System.getenv("WAYPOINT_TOWN_DB")?.let(::File)
        assumeTrue("no WAYPOINT_PLACES_CASES and WAYPOINT_TOWN_DB", cases?.isFile == true && db?.isFile == true)
        val lines = cases!!.readLines().filter { it.isNotBlank() }
        val here = lines.first().split(',').let { (lat, lon) -> GeoPoint(lat.trim().toDouble(), lon.trim().toDouble()) }
        PlacesDb(db!!).use { d ->
            val wrong = lines.drop(1).map { it.split('=').map(String::trim) }.mapNotNull { (query, name) ->
                var found = emptyList<RankedPlace>()
                val ms = measureNanoTime { found = d.search(query, here, 5) } / 1e6
                println("%-20s %6.1f ms  %s".format(query, ms, found.joinToString(" | ") { "${it.place.name} [${it.place.category}] ${(Geo.distance(here, it.place.point) / 100).toInt() / 10.0} km" }))
                query.takeIf { found.firstOrNull()?.place?.name?.contains(name, ignoreCase = true) != true }
            }
            assertWithMessage("searches that went wrong").that(wrong).isEmpty()
        }
    }

    @Test fun kindsAreaNamesAndTheWayAheadInDelhi() = kotlinx.coroutines.test.runTest {
        assumeTrue("no WAYPOINT_PLACES_DB", file?.isFile == true)
        val cp = GeoPoint(28.6315, 77.2167)
        val area = SearchArea("delhi", "Delhi", listOf(76.0, 28.0, 78.0, 29.0), 1, PlacesDb.FORMAT, 8, 1, "", emptyList())
        val offline = PhotonClient("http://localhost:1", okhttp3.OkHttpClient())
        val search = HybridSearch(offline, kotlinx.coroutines.Dispatchers.Unconfined) { listOf(InstalledSearchArea(area, file!!.absolutePath)) }
        // What must be a kind of place somewhere, and what must stay a name (null).
        val wanted = mapOf(
            "fuel station" to "", "atm in lajpat nagar" to "Lajpat Nagar", "petrol pump near hauz khas" to "Hauz Khas", "karol bagh hotels" to "Karol Bagh", "gym in saket" to "Saket",
            "pharmacy dwarka" to "Dwarka", "apollo hospital" to null, "cafe coffee day" to null, "bank of baroda" to null, "delhi public school" to null, "max hospital" to null,
            "park hotel" to null, "state bank of india" to null, "modern school" to null, "food court" to null, "ganga ram hospital" to null, "taj hotel" to null, "lotus temple" to null, "birla mandir" to null,
            "delhi police" to null, "lodhi garden" to null, "national museum" to null, "pvr cinema" to null, "garden of five senses" to null,
        )
        val wrong = wanted.mapNotNull { (typed, where) ->
            val r = ArrayList<SearchResults>().also { l -> search.search(typed, cp, onlineAllowed = false).collect { l += it } }.last()
            println("%-28s %-9s %-14s %s".format(typed, r.category, r.area?.name, r.places.take(3).joinToString(" | ") { it.name }))
            typed.takeIf { (r.category != null) != (where != null) || (!where.isNullOrEmpty() && r.area?.name?.contains(where) != true) || r.places.isEmpty() }
        }
        val road = io.github.jeelnadaa.waypoint.core.model.RoadLine(listOf(cp, GeoPoint(28.5921, 77.2290), GeoPoint(28.5494, 77.2001), GeoPoint(28.4595, 77.0266)))
        for (c in listOf(PlaceCategory.FUEL, PlaceCategory.ATM, PlaceCategory.TOILET)) {
            var way = emptyList<PlaceAhead>()
            println("$c on the way %.0f ms ".format(measureNanoTime { way = search.along(c, road, 0.0, onlineAllowed = false) } / 1e6) + way.joinToString(" | ") { "${it.place.name} ${(it.ahead / 1000).toInt()}km +${it.off.toInt()}m" })
            assertWithMessage("$c on the way").that(way).isNotEmpty()
        }
        assertWithMessage("searches that went wrong").that(wrong).isEmpty()
    }

    @Test fun findsWhatPeopleTypeInDelhi() {
        assumeTrue("no WAYPOINT_PLACES_DB", file?.isFile == true)
        val cp = GeoPoint(28.6315, 77.2167)
        val wanted = mapOf(
            "india gate" to "India Gate", "karims" to "Karim", "select city" to "Select City", "hauz khas" to "Hauz Khas",
            "aiims" to "AIIMS", "lajpat nagar" to "Lajpat Nagar", "domino" to "Domino", "petrol pump" to "", "rajiv chowk metro" to "Rajiv Chowk",
            "khan market" to "Khan Market", "red fort" to "Red Fort", "sarojini" to "Sarojini", "haldiram" to "Haldiram", "dilli haat" to "Dilli Haat", "राजीव चौक" to "Rajiv Chowk",
        )
        PlacesDb(file!!).use { db ->
            db.search("warm up", cp)
            val wrong = wanted.mapNotNull { (query, name) ->
                var found = emptyList<RankedPlace>()
                val ms = measureNanoTime { found = db.search(query, cp, 5) } / 1e6
                println("%-20s %6.1f ms  %s".format(query, ms, found.joinToString(" | ") { "${it.place.name} [${it.place.icon}] ${(Geo.distance(cp, it.place.point) / 100).toInt() / 10.0} km" }))
                query.takeIf { ms > 400 || found.take(3).none { it.place.name.contains(name, ignoreCase = true) } }
            }
            var near = emptyList<RankedPlace>()
            println("nearby fuel %.1f ms".format(measureNanoTime { near = db.nearby(PlaceCategory.FUEL.badges.toSet(), cp) } / 1e6) + " " + near.take(4).map { it.place.name })
            var seen = emptyList<RankedPlace>()
            for (z in listOf(15.0, 16.5, 18.0)) {
                val d = 0.02 / (1 shl (z - 15).toInt())
                println("map z$z %.1f ms".format(measureNanoTime { seen = db.inView(GeoBox(cp.lat - d, cp.lon - d / 2, cp.lat + d, cp.lon + d / 2), z) } / 1e6) + " ${seen.size} places")
                assertWithMessage("places on the map at $z").that(seen.size).isGreaterThan(20)
            }
            assertWithMessage("searches that went wrong").that(wrong).isEmpty()
            assertWithMessage("fuel nearby").that(near.size).isGreaterThan(5)
        }
    }
}
