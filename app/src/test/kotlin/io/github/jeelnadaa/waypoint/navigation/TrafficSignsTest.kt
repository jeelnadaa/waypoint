package io.github.jeelnadaa.waypoint.navigation

import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.core.map.VisibleArea
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.IncidentKind
import io.github.jeelnadaa.waypoint.core.model.TrafficIncident
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** Phone and car ask together, and rarely: the free key has a monthly limit. */
@OptIn(ExperimentalCoroutinesApi::class)
class TrafficSignsTest {
    private fun area(lat: Double, zoom: Double = 15.0) = VisibleArea(GeoPoint(lat, 77.2), zoom, lat - 0.01, 77.19, lat + 0.01, 77.21)
    private val works = TrafficIncident("i", IncidentKind.ROADWORKS, GeoPoint(28.6, 77.2), "Road works")

    @Test fun oneBigBoxServesADriveAndBothScreens() = runTest {
        var asked = 0
        var now = 0L
        val signs = TrafficSigns(this, { _, _, _, _ -> asked++; listOf(works) }, { now })
        signs.lookAt(area(28.60))
        advanceUntilIdle()
        assertThat(signs.incidents.value).containsExactly(works)
        repeat(50) { signs.lookAt(area(28.60 + it * 0.002)); advanceUntilIdle() }
        assertThat(asked).isEqualTo(1)
        now = 301_000 // older than five minutes
        signs.lookAt(area(28.60))
        advanceUntilIdle()
        assertThat(asked).isEqualTo(2)
        signs.lookAt(area(29.60)) // somewhere else
        advanceUntilIdle()
        assertThat(asked).isEqualTo(3)
    }

    @Test fun farOutNothingIsAskedAndAFailureKeepsWhatIsKnown() = runTest {
        var fail = false
        var asked = 0
        val signs = TrafficSigns(this, { _, _, _, _ -> asked++; if (fail) error("limit reached") else listOf(works) }, { 0 })
        signs.lookAt(area(28.6, zoom = 8.0))
        advanceUntilIdle()
        assertThat(asked).isEqualTo(0)
        signs.lookAt(area(28.6))
        advanceUntilIdle()
        fail = true
        signs.lookAt(area(29.6))
        advanceUntilIdle()
        assertThat(asked).isEqualTo(2)
        assertThat(signs.incidents.value).containsExactly(works)
        signs.clear()
        assertThat(signs.incidents.value).isEmpty()
    }
}
