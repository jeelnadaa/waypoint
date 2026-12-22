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
