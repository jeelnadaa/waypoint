package io.github.jeelnadaa.waypoint.car

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** The map must fit any landscape car screen: small, standard, wide, and narrow leftovers in a split view. */
class CarLayoutTest {
    private fun of(w: Int, h: Int, left: Int, right: Int, driving: Boolean = true) =
        CarLayout.of(w.dp, h.dp, PaddingValues(start = left.dp, end = right.dp), driving)

    @Test fun aSevenInchScreenKeepsTheSignsSmallAndSideBySide() {
        val l = of(800, 480, left = 330, right = 70)
        assertThat(l.scale).isEqualTo(1f)
        assertThat(l.stacked).isFalse()
    }

    @Test fun signsGrowWithTheScreenButNeverWithoutLimit() {
        assertThat(of(1280, 720, 460, 80).scale).isEqualTo(1.5f)
        assertThat(of(1920, 1080, 620, 90).scale).isEqualTo(1.5f)
        assertThat(of(1920, 720, 620, 90).scale).isEqualTo(1.5f)
    }

    @Test fun aNarrowLeftoverStacksTheSignsAndTheyStillFit() {
        val l = of(560, 480, left = 330, right = 110)
        assertThat(l.stacked).isTrue()
        assertThat(64 * l.scale + 12).isLessThan(120f)
    }

    @Test fun signsAlwaysFitBetweenTheCardAndTheButtons() {
        for (w in 480..2400 step 80) for (h in 320..1080 step 40) {
            val free = w * 0.5f
            val l = of(w, h, left = (w * 0.4f).toInt(), right = (w * 0.1f).toInt())
            val signs = if (l.stacked) 64 * l.scale else 132 * l.scale
            assertThat(signs + 12).isAtMost(free)
            val tall = if (l.stacked) 132 * l.scale else 64 * l.scale
            assertThat(tall + 40).isAtMost(h.toFloat())
        }
    }

    @Test fun whileDrivingMostOfTheHeightShowsTheRoadAhead() {
        assertThat(of(800, 480, 330, 70).padding.calculateTopPadding().value).isWithin(1f).of(192f)
        assertThat(of(800, 480, 330, 70, driving = false).padding.calculateTopPadding().value).isEqualTo(0f)
    }

    @Test fun aCoveredScreenDoesNotCrash() {
        assertThat(of(800, 480, 500, 500).scale).isEqualTo(0.8f)
    }
}
