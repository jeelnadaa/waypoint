package io.github.jeelnadaa.waypoint.core.nav

import kotlin.math.exp
import kotlin.math.min

/**
 * How this trip really goes compared to the plan: heavy traffic, an empty road at night, a slow or a brisk walker. The
 * time that is left follows it, the near part fully and the far part half, since ahead it may be different again.
 */
internal class TripPace(
    /** Told every stretch that counts: seconds taken, and seconds planned for it. */
    private val drove: (actual: Double, planned: Double) -> Unit = { _, _ -> },
) {
    private var actual = 0.0
    private var planned = 0.0
    private var lastTime: Long? = null
    private var lastAt: Double? = null
    private var still = 0.0

    /** 1 = as planned, 1.3 = takes 30 % longer. */
    val factor: Double get() = ((actual + TRUST_S) / (planned + TRUST_S)).coerceIn(MIN, MAX)

    /** [at] is where the plan would be at this place, in seconds from the route's start; null while not on the route. */
    fun moved(now: Long, at: Double?, speedMps: Double) {
        val before = lastTime
        val from = lastAt
        lastTime = now
        lastAt = at
        if (before == null || from == null || at == null) return
        val dt = (now - before) / 1000.0
        val step = at - from
        // A gap in the fixes, another part of the route or a new route says nothing about the pace.
        if (dt <= 0 || dt > 10 || step < -5 || step > 60) return
        // Waiting at a light is part of the pace, a stop at a shop is not.
        still = if (speedMps < 0.5) still + dt else 0.0
        if (still > BREAK_S) return
        val fade = exp(-dt / MEMORY_S)
        actual = actual * fade + dt
        planned = planned * fade + step.coerceAtLeast(0.0)
        drove(dt, step)
    }

    fun adjust(seconds: Double): Double {
        val f = factor
        val near = min(seconds, NEAR_S)
        return near * f + (seconds - near) * (1 + (f - 1) / 2)
    }

    private companion object {
        const val TRUST_S = 240.0
        const val MEMORY_S = 480.0
        const val NEAR_S = 900.0
        const val BREAK_S = 90.0
        const val MIN = 0.6
        const val MAX = 1.8
    }
}
