package io.github.jeelnadaa.waypoint.core.location

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.withTimeoutOrNull

/** How long the GPS may say nothing before it is asked anew; longer each time, as in a cellar no asking helps. */
internal object SilenceWatch {
    val LIMITS_MS = listOf(12_000L, 25_000L, 60_000L)
}

/**
 * Filtered fixes from [source], started over with a new filter whenever [restarts] counts up, and by itself when the
 * GPS falls silent. [source] is told whether it must leave out old positions.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun steadyFixes(restarts: Flow<Int>, limitsMs: List<Long>, source: (fresh: Boolean) -> Flow<LocationFix>): Flow<LocationFix> = channelFlow {
    val first = restarts.first()
    restarts.collectLatest { n ->
        var silent = 0
        var fresh = n != first
        while (true) {
            val filter = FixFilter()
            var ended = false
            val raw = source(fresh).onCompletion { ended = true }.produceIn(this@channelFlow)
            try {
                while (true) {
                    // Nothing within the limit: ask again. A source that ended (no permission) has nothing more to say.
                    val got = withTimeoutOrNull(limitsMs[silent.coerceAtMost(limitsMs.lastIndex)]) { raw.receiveCatching() } ?: break
                    val fix = got.getOrNull() ?: run { ended = true; null } ?: break
                    silent = 0
                    filter.accept(fix)?.let { send(it) }
                }
            } finally {
                raw.cancel()
            }
            if (ended) return@collectLatest
            silent++
            fresh = true
        }
    }
}
