package io.github.jeelnadaa.waypoint.ui

import io.github.jeelnadaa.waypoint.core.location.PlayerState
import io.github.jeelnadaa.waypoint.core.model.Geo

/** Player updates too small to show: skipped before they reach the UI (SPEC.md §13). */
object PlayerChange {
    fun insignificant(a: PlayerState, b: PlayerState): Boolean {
        val fa = a.fix
        val fb = b.fix
        val sameFix = fa === fb || (fa != null && fb != null && fa.timeMs == fb.timeMs)
        return sameFix &&
            kotlin.math.abs(Geo.angleDelta(a.heading.heading, b.heading.heading)) < 1.5 &&
            kotlin.math.abs(a.heading.coneWidthDeg - b.heading.coneWidthDeg) < 10 &&
            a.heading.source == b.heading.source &&
            a.heading.locked == b.heading.locked &&
            a.heading.needsCalibration == b.heading.needsCalibration
    }
}
