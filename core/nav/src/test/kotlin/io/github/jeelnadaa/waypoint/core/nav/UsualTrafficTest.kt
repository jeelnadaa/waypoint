package io.github.jeelnadaa.waypoint.core.nav

import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone

class UsualTrafficTest {
    private val india = TimeZone.getTimeZone("Asia/Kolkata")
    private val delhi = GeoPoint(28.63, 77.22)
    private val palanpur = GeoPoint(24.17, 72.43)
    private fun ms(text: String) = LocalDateTime.parse(text).atZone(ZoneId.of("Asia/Kolkata")).toInstant().toEpochMilli()
    private fun at(text: String, place: GeoPoint = delhi, urban: Boolean = true, mode: TravelMode = TravelMode.DRIVE, after: Double = 0.0) =
        UsualTraffic({ ms(text) }, { india }).speedup(place, urban, mode, after)

    /** 2026-12-24 is a Thursday. */
    @Test fun eveningsAreSlowAndNightsAreQuick() {
        val evening = at("2026-12-24T18:30")
        val noon = at("2026-12-24T12:30")
        val night = at("2026-12-24T03:30")
        assertThat(evening).isLessThan(noon)
        // Delhi's own measured speeds: 19.0 km/h at half past six, 39.9 at half past three.
        assertThat(night / evening).isWithin(0.15).of(39.9 / 19.0)
    }

    @Test fun aSundayMorningIsNotAMondayMorning() {
        assertThat(at("2026-12-27T09:30") / at("2026-12-28T09:30")).isGreaterThan(1.15)
        // Saturday night runs into Sunday without a jump.
        assertThat(at("2026-12-26T23:59")).isWithin(0.02).of(at("2026-12-27T00:01"))
    }

    @Test fun aSmallTownAndTheCountryChangeLess() {
        fun swing(place: GeoPoint, urban: Boolean) = at("2026-12-24T03:30", place, urban) / at("2026-12-24T18:30", place, urban)
        assertThat(swing(palanpur, true)).isIn(com.google.common.collect.Range.closed(1.2, 1.45))
        assertThat(swing(palanpur, false)).isLessThan(swing(palanpur, true))
        assertThat(swing(delhi, false)).isLessThan(swing(delhi, true))
        assertThat(at("2026-12-24T18:30", mode = TravelMode.MOTORBIKE)).isGreaterThan(at("2026-12-24T18:30"))
    }

    @Test fun aLongTripGetsTheTrafficOfTheHourItIsThere() {
        assertThat(at("2026-12-24T15:30", after = 3 * 3600.0)).isWithin(1e-9).of(at("2026-12-24T18:30"))
        assertThat(at("2026-12-24T18:30", after = 6 * 3600.0)).isGreaterThan(1.2 * at("2026-12-24T18:30"))
    }

    @Test fun whatWasLearnedCounts() {
        val slow = UsualTraffic({ ms("2026-12-24T12:30") }, { india }) { _, _, _ -> 0.8 }
        assertThat(slow.speedup(delhi, true, TravelMode.DRIVE, 0.0)).isWithin(1e-9).of(0.8 * at("2026-12-24T12:30"))
    }
}
