package io.github.jeelnadaa.waypoint.core.data

import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.RouteStop
import io.github.jeelnadaa.waypoint.core.model.SavedPlace
import io.github.jeelnadaa.waypoint.core.model.SavedPlaceKind
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PlacesBackupTest {
    @get:Rule val tmp = TemporaryFolder()
    private val home = SavedPlace("1", "Flat", GeoPoint(22.72, 75.88), SavedPlaceKind.HOME, "Palasia")
    private val cafe = SavedPlace("2", "Corner Cafe", GeoPoint(22.73, 75.87), address = "MG Road", createdAt = 5)

    @Test fun aBackupComesBackAsItWas() {
        val text = PlacesBackup.write(listOf(home, cafe, SavedPlace("3", "", GeoPoint(1.0, 1.0), SavedPlaceKind.PARKED)))
        assertThat(PlacesBackup.read(text)).containsExactly(home, cafe).inOrder()
    }

    @Test fun readsGoogleTakeoutOldAndNew() {
        val text = """{"type":"FeatureCollection","features":[
            {"geometry":{"coordinates":[75.8577,22.7196],"type":"Point"},"properties":{"date":"2024-01-01T00:00:00Z","google_maps_url":"http://maps.google.com/?cid=1","location":{"address":"Rajwada, Indore","country_code":"IN","name":"Rajwada Palace"}},"type":"Feature"},
            {"geometry":{"coordinates":[0,0],"type":"Point"},"properties":{"location":{"name":"Only a name"}},"type":"Feature"},
            {"geometry":{"coordinates":[72.8777,19.076],"type":"Point"},"properties":{"Title":"Gateway","Location":{"Address":"Apollo Bandar, Mumbai"}},"type":"Feature"},
            {"properties":{"Location":{"Address":"12 Lake Road, Bhopal","Geo Coordinates":{"Latitude":"23.2599","Longitude":"77.4126"}}},"type":"Feature"}]}"""
        val got = PlacesBackup.read(text)!!
        assertThat(got.map { it.name }).containsExactly("Rajwada Palace", "Gateway", "12 Lake Road").inOrder()
        assertThat(got[0].point).isEqualTo(GeoPoint(22.7196, 75.8577))
        assertThat(got[2].point).isEqualTo(GeoPoint(23.2599, 77.4126))
        assertThat(got[1].address).isEqualTo("Apollo Bandar, Mumbai")
    }

    @Test fun otherFilesAreRefused() {
        listOf("", "hello", "[1,2]", "{\"a\":1}", "{\"waypoint\":1,\"saved\":3}").forEach { assertThat(PlacesBackup.read(it)).isNull() }
    }

    @Test fun nothingIsDoubledAndHomeStaysHome() {
        val otherHome = home.copy(id = "9", name = "Old flat", point = GeoPoint(23.0, 76.0))
        val news = PlacesBackup.news(listOf(home, cafe), listOf(cafe.copy(id = ""), cafe.copy(name = "corner cafe"), otherHome, cafe.copy(name = "Upstairs"), home))
        assertThat(news.map { it.name to it.kind }).containsExactly("Old flat" to SavedPlaceKind.CUSTOM, "Upstairs" to SavedPlaceKind.CUSTOM).inOrder()
        assertThat(PlacesBackup.news(emptyList(), listOf(home)).single().kind).isEqualTo(SavedPlaceKind.HOME)
    }

    @Test fun anOpenTripIsRememberedForAFewHours() {
        var now = 1_000_000L
        val memory = TripMemory(File(tmp.root, "deep/trip.json")) { now }
        assertThat(memory.load()).isNull()
        memory.save(listOf(RouteStop(GeoPoint(22.7, 75.8), "Fuel", passThrough = true), RouteStop(GeoPoint(22.8, 75.9), "Bhopal")), TravelMode.DRIVE)
        now += 3_600_000
        val trip = memory.load()!!
        assertThat(trip.routeStops.map { it.name }).containsExactly("Fuel", "Bhopal").inOrder()
        assertThat(trip.routeStops[0].passThrough).isTrue()
        now += 6 * 3_600_000
        assertThat(memory.load()).isNull()
        memory.clear()
        memory.clear()
        assertThat(memory.load()).isNull()
    }
}
