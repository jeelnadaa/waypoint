package io.github.jeelnadaa.waypoint.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import io.github.jeelnadaa.waypoint.core.designsystem.Wp
import kotlinx.coroutines.delay

/** The clock, refreshed often enough that arrival times never go stale, even when standing in a jam. */
@Composable
fun rememberNow(): Long {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(15_000)
            value = System.currentTimeMillis()
        }
    }
    return now
}

/** Text about traffic: readable on every world's panels, unlike the bright road colours. */
@Composable
fun trafficColor(slow: Boolean): Color = when {
    slow -> if (Wp.tokens.dark) Color(0xFFFFA07A) else Color(0xFFB3390F)
    else -> if (Wp.tokens.dark) Color(0xFF7BD88F) else Color(0xFF1E7A3C)
}
