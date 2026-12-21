package io.github.jeelnadaa.waypoint.feature.game

/**
 * Rising/cooling "heat" meter driven by real posted speed limits (SPEC.md Phase 2b).
 * Levels 0..5: rises every [RISE_EVERY_MS] while exceeding the limit by more than [TOLERANCE_KMH],
 * cools by 1 level every [COOL_EVERY_MS] when back within the limit.
 */
class HeatMeter {
    var level: Int = 0
        private set
    private var speedingSinceMs: Long? = null
    private var lastChangeMs: Long? = null

    fun update(speedKmh: Double?, limitKmh: Double?, nowMs: Long): Int {
        if (speedKmh == null || limitKmh == null) {
            speedingSinceMs = null
            return cool(nowMs)
        }
        val over = speedKmh - limitKmh
        if (over > TOLERANCE_KMH) {
            val since = speedingSinceMs ?: nowMs.also { speedingSinceMs = it }
            val last = lastChangeMs ?: since
            val stepMs = if (over >= HIGH_OVER_KMH) RISE_FAST_MS else RISE_EVERY_MS
            if (level < MAX_LEVEL && nowMs - last >= stepMs) {
                level++
                lastChangeMs = nowMs
            }
        } else {
            speedingSinceMs = null
            cool(nowMs)
        }
        return level
    }

    private fun cool(nowMs: Long): Int {
        if (level == 0) return 0
        val last = lastChangeMs ?: nowMs.also { lastChangeMs = it }
        if (nowMs - last >= COOL_EVERY_MS) {
            level--
            lastChangeMs = nowMs
        }
        return level
    }

    fun reset() {
        level = 0
        speedingSinceMs = null
        lastChangeMs = null
    }

    companion object {
        const val MAX_LEVEL = 5
        const val TOLERANCE_KMH = 5.0
        const val HIGH_OVER_KMH = 20.0
        const val RISE_EVERY_MS = 10_000L
        const val RISE_FAST_MS = 5_000L
        const val COOL_EVERY_MS = 15_000L
    }
}
