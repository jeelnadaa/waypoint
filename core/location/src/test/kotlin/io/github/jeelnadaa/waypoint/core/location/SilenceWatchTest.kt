package io.github.jeelnadaa.waypoint.core.location

import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SilenceWatchTest {
    private fun at(north: Double, timeMs: Long) = LocationFix(GeoPoint(north / 111_195.0, 0.0), 5f, null, 1.0, 0.0, timeMs)

    @Test fun aSilentGpsIsAskedAgainLessAndLessOften() = runTest {
        val asked = mutableListOf<Pair<Long, Boolean>>()
        val job = launch {
            steadyFixes(MutableStateFlow(0), listOf(12_000, 25_000, 60_000)) { fresh ->
                asked += currentTime to fresh
                flow { awaitCancellation() }
            }.collect {}
        }
        advanceTimeBy(100_000)
        job.cancel()
        assertThat(asked).containsExactly(0L to false, 12_000L to true, 37_000L to true, 97_000L to true).inOrder()
    }

    @Test fun aWorkingGpsIsLeftAlone() = runTest {
        var asked = 0
        val got = mutableListOf<LocationFix>()
        val job = launch {
            steadyFixes(MutableStateFlow(0), listOf(12_000)) {
                asked++
                flow { repeat(60) { emit(at(it.toDouble(), currentTime)); delay(1_000) }; awaitCancellation() }
            }.collect { got += it }
        }
        advanceTimeBy(59_500)
        job.cancel()
        assertThat(asked).isEqualTo(1)
        assertThat(got).hasSize(60)
    }

    @Test fun recalibratingForgetsTheOldPosition() = runTest {
        val restarts = MutableStateFlow(0)
        val got = mutableListOf<LocationFix>()
        val job = launch {
            steadyFixes(restarts, listOf(12_000)) { fresh ->
                // The first position was wrong by 5 km, which the filter would hold on to for a while.
                flow { emit(at(if (fresh) 5_000.0 else 0.0, currentTime)); awaitCancellation() }
            }.collect { got += it }
        }
        advanceTimeBy(2_000)
        restarts.value++
        advanceTimeBy(1_000)
        job.cancel()
        assertThat(got.map { it.point.lat * 111_195 }.last()).isWithin(1.0).of(5_000.0)
    }

    @Test fun withoutPermissionNothingIsAskedAgainUntilRecalibrated() = runTest {
        var asked = 0
        val job = launch { steadyFixes(MutableStateFlow(0), listOf(1_000)) { asked++; emptyFlow() }.collect {} }
        advanceTimeBy(60_000)
        job.cancel()
        assertThat(asked).isEqualTo(1)
    }
}
