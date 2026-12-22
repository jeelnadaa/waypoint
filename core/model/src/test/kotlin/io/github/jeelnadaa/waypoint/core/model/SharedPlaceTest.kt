package io.github.jeelnadaa.waypoint.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SharedPlaceTest {
    private fun at(text: String) = SharedPlace.parse(text) as SharedPlace.At

    private fun check(text: String, lat: Double, lon: Double, label: String = "") {
        val a = at(text)
        assertThat(a.point.lat).isWithin(1e-6).of(lat)
        assertThat(a.point.lon).isWithin(1e-6).of(lon)
        assertThat(a.label).isEqualTo(label)
    }

    @Test fun coordinatesInEveryUsualForm() {
        check("28.6129, 77.2295", 28.6129, 77.2295)
        check("  -33.8568 151.2153 ", -33.8568, 151.2153)
        check("28°36'46.4\"N 77°13'46.2\"E", 28.0 + 36 / 60.0 + 46.4 / 3600, 77.0 + 13 / 60.0 + 46.2 / 3600)
        check("geo:28.6129,77.2295?q=28.6129,77.2295(India+Gate)", 28.6129, 77.2295, "India Gate")
    }

    @Test fun mapLinks() {
        check("https://maps.google.com/?q=28.6129,77.2295", 28.6129, 77.2295)
        check("https://www.google.com/maps/search/?api=1&query=28.6129%2C77.2295", 28.6129, 77.2295)
        check("https://www.google.com/maps/dir/?api=1&destination=28.6129,77.2295", 28.6129, 77.2295)
        check("https://www.google.com/maps/search/28.6129,+77.2295?entry=tts", 28.6129, 77.2295)
        // The pin, not the middle of the map it was looked at in.
        check("https://www.google.com/maps/place/India+Gate/@28.60,77.20,17z/data=!3m1!4b1!4m6!3m5!1s0x0:0x1!8m2!3d28.612912!4d77.2295097!16z", 28.612912, 77.2295097, "India Gate")
        check("https://www.openstreetmap.org/?mlat=28.6129&mlon=77.2295#map=18/28.7/77.3", 28.6129, 77.2295)
        check("https://www.openstreetmap.org/#map=18/28.6129/77.2295", 28.6129, 77.2295)
        check("https://maps.apple.com/?ll=28.6129,77.2295&t=m", 28.6129, 77.2295)
        check("https://consent.google.com/m?continue=https://maps.google.com/?q%3D28.6129,77.2295&gl=DE", 28.6129, 77.2295)
        check("Our office\nhttps://maps.google.com/?q=28.6129,77.2295", 28.6129, 77.2295, "Our office")
    }

    @Test fun shortLinksAndNamesNeedAnotherStep() {
        assertThat(SharedPlace.parse("Cafe Blue\nhttps://maps.app.goo.gl/AbC123")).isEqualTo(SharedPlace.Link("https://maps.app.goo.gl/AbC123", "Cafe Blue"))
        assertThat(SharedPlace.parse("https://maps.google.com/?q=India+Gate,+New+Delhi")).isEqualTo(SharedPlace.Named("India Gate, New Delhi"))
        assertThat(SharedPlace.parse("https://example.com/maps.app.goo.gl/x")).isNull()
        // Another site that only looks like a map link is never opened.
        assertThat(SharedPlace.parse("https://maps.app.goo.gl.example.com/x")).isNull()
    }

    @Test fun ordinaryWordsStayASearch() {
        for (q in listOf("", "fuel station", "sector 21", "24/7 shop", "12.5 km", "gate 4, 5", "C++ institute")) assertThat(SharedPlace.parse(q)).isNull()
    }

    @Test fun plusCodes() {
        val p = PlusCode.decode("8FVC2222+22")!!
        assertThat(p.lat).isWithin(1e-3).of(47.0000625)
        assertThat(p.lon).isWithin(1e-3).of(8.0000625)
        for (g in listOf(GeoPoint(28.612912, 77.229510), GeoPoint(-33.8568, 151.2153), GeoPoint(22.7196, 75.8577), GeoPoint(40.0, -73.99))) {
            val digits = PlusCode.encode(g)
            val full = digits.take(8) + "+" + digits.drop(8)
            assertThat(Geo.distance(PlusCode.decode(full)!!, g)).isLessThan(12.0)
            // The short form, seen from up to 30 km away in any direction.
            for ((dLat, dLon) in listOf(0.2 to 0.2, -0.2 to 0.2, 0.2 to -0.2, -0.2 to -0.2, 0.0 to 0.0)) {
                val short = full.drop(4)
                assertThat(Geo.distance(PlusCode.decode(short, GeoPoint(g.lat + dLat, g.lon + dLon))!!, g)).isLessThan(12.0)
            }
            assertThat(SharedPlace.parse(full)).isInstanceOf(SharedPlace.At::class.java)
        }
        assertThat(PlusCode.decode("9QHG+PR")).isNull()
        assertThat(SharedPlace.parse("9qhg+pr Indore, Madhya Pradesh")).isEqualTo(SharedPlace.ShortCode("9QHG+PR", "Indore, Madhya Pradesh"))
    }
}
