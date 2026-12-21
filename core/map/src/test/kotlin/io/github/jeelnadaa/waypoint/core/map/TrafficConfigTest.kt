package io.github.jeelnadaa.waypoint.core.map

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TrafficConfigTest {
    @Test fun buildsTomTomVectorFlowUrlAndDetectsConfiguredKeys() {
        assertThat(TrafficConfig.isConfigured(null)).isFalse()
        assertThat(TrafficConfig.isConfigured("   ")).isFalse()
        assertThat(TrafficConfig.isConfigured("abc123")).isTrue()
        assertThat(TrafficConfig.tileUrl("  abc123  ")).isEqualTo(
            "https://api.tomtom.com/traffic/map/4/tile/flow/relative/{z}/{x}/{y}.pbf?key=abc123",
        )
        assertThat(TrafficConfig.LEVEL_SEVERE).isLessThan(TrafficConfig.LEVEL_HEAVY)
        assertThat(TrafficConfig.LEVEL_HEAVY).isLessThan(TrafficConfig.LEVEL_MODERATE)
        assertThat(TrafficConfig.LEVEL_MODERATE).isLessThan(TrafficConfig.LEVEL_FREE)
    }

    @Test(expected = IllegalArgumentException::class)
    fun blankKeyThrows() {
        TrafficConfig.tileUrl("   ")
    }
}
