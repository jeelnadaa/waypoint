package io.github.jeelnadaa.waypoint.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class FormatTest {
    @Test fun metricDistances() {
        assertThat(Format.distance(43.0, Units.METRIC)).isEqualTo("40 m")
        assertThat(Format.distance(212.0, Units.METRIC)).isEqualTo("200 m")
        assertThat(Format.distance(4_230.0, Units.METRIC)).isEqualTo("4.2 km")
        assertThat(Format.distance(12_600.0, Units.METRIC)).isEqualTo("13 km")
    }

    @Test fun imperialDistances() {
        assertThat(Format.distance(100.0, Units.IMPERIAL)).isEqualTo("350 ft")
        assertThat(Format.distance(1609.344 * 2.25, Units.IMPERIAL)).isEqualTo("2.3 mi")
    }

    @Test fun durations() {
        assertThat(Format.duration(20.0)).isEqualTo("1 min")
        assertThat(Format.duration(12 * 60.0)).isEqualTo("12 min")
        assertThat(Format.duration(60 * 60.0)).isEqualTo("1 h")
        assertThat(Format.duration(95 * 60.0)).isEqualTo("1 h 35 min")
    }
}
