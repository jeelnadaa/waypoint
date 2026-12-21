package io.github.jeelnadaa.waypoint.core.themes

import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class SunTimesTest {
    private val delhi = GeoPoint(28.6139, 77.2090)
    private val ist = ZoneId.of("Asia/Kolkata")

    private fun ms(year: Int, month: Int, day: Int, hour: Int, minute: Int, zone: ZoneId): Long =
        LocalDateTime.of(year, month, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Test fun noonIsDayAndMidnightIsNightInDelhi() {
        assertThat(SunTimes.isNight(ms(2026, 6, 21, 12, 0, ist), delhi, ist)).isFalse()
        assertThat(SunTimes.isNight(ms(2026, 6, 21, 2, 0, ist), delhi, ist)).isTrue()
        assertThat(SunTimes.isNight(ms(2026, 12, 21, 20, 0, ist), delhi, ist)).isTrue()
        assertThat(SunTimes.isNight(ms(2026, 12, 21, 10, 0, ist), delhi, ist)).isFalse()
    }

    @Test fun fallsBackToLocalHoursWithoutPosition() {
        assertThat(SunTimes.isNight(ms(2026, 6, 21, 12, 0, ist), null, ist)).isFalse()
        assertThat(SunTimes.isNight(ms(2026, 6, 21, 5, 30, ist), null, ist)).isTrue()
        assertThat(SunTimes.isNight(ms(2026, 6, 21, 19, 0, ist), null, ist)).isTrue()
    }
}
