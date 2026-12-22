package io.github.jeelnadaa.waypoint.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class StopOrderTest {
    private fun p(x: Double) = GeoPoint(28.6, 77.2 + x / 100)

    @Test fun stopsAreVisitedInTheShortestOrder() {
        assertThat(StopOrder.best(listOf(p(0.0), p(3.0), p(1.0), p(2.0), p(4.0)))).containsExactly(0, 2, 3, 1, 4).inOrder()
    }

    @Test fun aGoodOrderAndShortTripsStayAsTheyAre() {
        assertThat(StopOrder.best(listOf(p(0.0), p(1.0), p(2.0), p(4.0)))).containsExactly(0, 1, 2, 3).inOrder()
        assertThat(StopOrder.best(listOf(p(0.0), p(9.0), p(1.0)))).containsExactly(0, 1, 2).inOrder()
    }

    @Test fun aNewStopGoesWhereItCostsTheLeast() {
        val way = listOf(p(0.0), p(4.0), p(8.0))
        assertThat(StopOrder.insertAt(way, p(2.0))).isEqualTo(1)
        assertThat(StopOrder.insertAt(way, p(6.0))).isEqualTo(2)
        assertThat(StopOrder.insertAt(way, p(12.0))).isEqualTo(2) // never after the destination
        assertThat(StopOrder.insertAt(way, p(-3.0))).isEqualTo(1) // never before the start
    }

    @Test fun eightStopsAreQuick() {
        val points = listOf(p(0.0)) + listOf(5, 2, 8, 1, 7, 3, 6, 4).map { p(it.toDouble()) } + p(9.0)
        val start = System.nanoTime()
        assertThat(StopOrder.best(points).map { points[it] }).isEqualTo((0..9).map { p(it.toDouble()) })
        assertThat((System.nanoTime() - start) / 1e6).isLessThan(1_000.0)
    }
}
