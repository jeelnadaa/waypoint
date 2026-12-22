package io.github.jeelnadaa.waypoint.car

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/**
 * How the map uses the free part of a car's screen, for any size the car reports: from a 7-inch 800 x 480 screen
 * to very wide ones. Car screens are wide and low, and the turn card and the buttons take a good part of the width.
 */
internal data class CarLayout(
    /** Size of the speed and limit signs: 1 on a low 480 dp screen, larger where there is room. */
    val scale: Float,
    /** The signs stand on top of each other where the free part is too narrow for both. */
    val stacked: Boolean,
    /** What the map keeps free. While driving the arrow sits low, so most of the height shows the road ahead. */
    val padding: PaddingValues,
) {
    companion object {
        private const val BASE_HEIGHT = 480f
        private const val AHEAD = 0.4f

        fun of(width: Dp, height: Dp, covered: PaddingValues, driving: Boolean): CarLayout {
            val left = covered.calculateStartPadding(LayoutDirection.Ltr)
            val right = covered.calculateEndPadding(LayoutDirection.Ltr)
            val freeWidth = (width - left - right).coerceAtLeast(0.dp)
            val freeHeight = (height - covered.calculateTopPadding() - covered.calculateBottomPadding()).coerceAtLeast(0.dp)
            val scale = (minOf(freeHeight.value / BASE_HEIGHT, freeWidth.value / 300f)).coerceIn(0.8f, 1.5f)
            return CarLayout(
                scale = scale,
                stacked = freeWidth.value < 170f * scale,
                padding = PaddingValues(
                    start = left, end = right,
                    top = covered.calculateTopPadding() + if (driving) freeHeight * AHEAD else 0.dp,
                    bottom = covered.calculateBottomPadding(),
                ),
            )
        }
    }
}
