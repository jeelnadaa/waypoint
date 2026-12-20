package io.github.jeelnadaa.waypoint.core.map

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TileMathTest {
    @Test fun zoomZeroIsOneTile() {
        assertThat(TileMath.count(-80.0, -170.0, 80.0, 170.0, 0, 0)).isEqualTo(1)
    }

    @Test fun knownTileCoordinates() {
        // Null Island at zoom 1 is tile (1, 1).
        assertThat(TileMath.tileX(0.0001, 1)).isEqualTo(1)
        assertThat(TileMath.tileY(-0.0001, 1)).isEqualTo(1)
        // Berlin at z10: x=550, y=335 (OSM wiki).
        assertThat(TileMath.tileX(13.4, 10)).isEqualTo(550)
        assertThat(TileMath.tileY(52.52, 10)).isEqualTo(335)
    }

    @Test fun cityAreaIsAReasonableSize() {
        // ~10 x 10 km around a city centre, zoom 0-14.
        val tiles = TileMath.count(52.47, 13.33, 52.56, 13.47, 0, 14)
        assertThat(tiles).isIn(com.google.common.collect.Range.closed(100L, 2_000L))
        assertThat(TileMath.estimateBytes(tiles)).isLessThan(60_000_000L)
    }
}
