package io.github.jeelnadaa.waypoint.feature.game

import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.ZoneOffset

class GameTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun cellsRoundTripAndNeighboursDiffer() {
        val p = GeoPoint(52.52, 13.405)
        assertThat(Cells.center(Cells.id(p)).let { kotlin.math.abs(it.lat - p.lat) < Cells.SIZE_DEG && kotlin.math.abs(it.lon - p.lon) < Cells.SIZE_DEG }).isTrue()
        assertThat(Cells.id(GeoPoint(52.52, 13.405))).isNotEqualTo(Cells.id(GeoPoint(52.5203, 13.405)))
        assertThat(Cells.id(GeoPoint(-33.9, -70.6))).isNotEqualTo(Cells.id(GeoPoint(33.9, 70.6)))
    }

    @Test fun exploredCellsPersistAcrossRestarts() {
        val f = tmp.root.resolve("game/cells.bin")
        val a = ExploredCells(f)
        assertThat(a.visit(GeoPoint(1.0, 1.0))).isTrue()
        assertThat(a.visit(GeoPoint(1.00001, 1.00001))).isFalse() // same cell
        a.visit(GeoPoint(1.001, 1.0))
        a.flush()
        val b = ExploredCells(f)
        assertThat(b.size).isEqualTo(2)
        assertThat(GeoPoint(1.0, 1.0) in b).isTrue()
        assertThat(b.within(0.9, 0.9, 1.1, 1.1)).hasSize(2)
    }

    @Test fun tripCountsNewGroundOnlyOnce() {
        val cells = ExploredCells(null)
        val first = TripTracker(cells, 0)
        val step = 0.0001 // ~11 m
        for (i in 0..900) first.onFix(GeoPoint(i * step, 0.0), 5.0, 12.0) // ~10 km north
        assertThat(first.meters).isWithin(100.0).of(10_000.0)
        assertThat(first.newGroundMeters).isWithin(1.0).of(first.meters) // all new ground
        val second = TripTracker(cells, 0)
        for (i in 0..900) second.onFix(GeoPoint(i * step, 0.0), 5.0, 12.0)
        assertThat(second.newGroundMeters).isEqualTo(0.0)
    }

    @Test fun jitterAndJumpsEarnNothing() {
        val t = TripTracker(ExploredCells(null), 0)
        t.onFix(GeoPoint(1.0, 1.0), 5.0, 0.0)
        repeat(50) { t.onFix(GeoPoint(1.00001 * (if (it % 2 == 0) 1.0 else 1.0), 1.0 + (it % 2) * 0.00002), 5.0, 0.2) } // 2 m wobble, standing
        t.onFix(GeoPoint(1.1, 1.0), 5.0, 30.0) // 11 km jump: GPS glitch
        t.onFix(GeoPoint(1.1, 1.0), 80.0, 30.0) // bad accuracy
        assertThat(t.meters).isLessThan(10.0)
    }

    @Test fun xpLevelsAndAchievements() {
        assertThat(Rules.xpForLevel(1)).isEqualTo(0)
        assertThat(Rules.xpForLevel(2)).isEqualTo(500)
        assertThat(Rules.xpForLevel(3)).isEqualTo(1500)
        assertThat(Rules.level(1499)).isEqualTo(2)
        assertThat(Rules.level(1500)).isEqualTo(3)

        val trip = TripSummary(meters = 12_000.0, newGroundMeters = 4_000.0, seconds = 900, stopsReached = 3, arrived = true, arrivedAtMs = 0)
        assertThat(Rules.xpFor(trip)).isEqualTo(40 + 16 + 50 + 75)
        val night = 22L * 3600 * 1000 // 22:00 UTC
        val r = Rules.apply(Progress(), trip.copy(arrivedAtMs = night), exploredCells = 10, zone = ZoneOffset.UTC)
        assertThat(r.unlocked).containsExactly(Achievement.FIRST_OBJECTIVE, Achievement.MULTI_STOP)
        assertThat(r.progress.nightArrivals).isEqualTo(1)
        // Already unlocked achievements are not awarded twice.
        assertThat(Rules.apply(r.progress, trip, 10, ZoneOffset.UTC).unlocked).isEmpty()
    }

    @Test fun levelUpIsReported() {
        val r = Rules.apply(Progress(xp = 490), TripSummary(1000.0, 1000.0, 60, 0, true, 0), 0, ZoneOffset.UTC)
        assertThat(r.levelBefore).isEqualTo(1)
        assertThat(r.levelAfter).isEqualTo(2)
    }

    @Test fun progressStoreRoundTrip() {
        val store = ProgressStore(tmp.root.resolve("game/progress.json"))
        assertThat(store.load()).isEqualTo(Progress())
        val p = Progress(xp = 1234, objectives = 3, achievements = mapOf("FIRST_OBJECTIVE" to 5L))
        store.save(p)
        assertThat(store.load()).isEqualTo(p)
        store.save(p.copy(xp = 2000))
        assertThat(store.load().xp).isEqualTo(2000)
    }

    @Test fun heatMeterRisesAndCoolsWithPostedLimits() {
        val heat = HeatMeter()
        assertThat(heat.update(speedKmh = 50.0, limitKmh = 50.0, nowMs = 0)).isEqualTo(0)
        // Mild speeding (> +5 km/h) rises every 10 s.
        assertThat(heat.update(speedKmh = 60.0, limitKmh = 50.0, nowMs = 1_000)).isEqualTo(0)
        assertThat(heat.update(speedKmh = 60.0, limitKmh = 50.0, nowMs = 11_000)).isEqualTo(1)
        // Heavy speeding (>= +20 km/h) rises every 5 s up to max 5.
        assertThat(heat.update(speedKmh = 80.0, limitKmh = 50.0, nowMs = 16_000)).isEqualTo(2)
        // Cooling down back below limit takes 15 s per bar.
        assertThat(heat.update(speedKmh = 45.0, limitKmh = 50.0, nowMs = 31_000)).isEqualTo(1)
        assertThat(heat.update(speedKmh = 45.0, limitKmh = 50.0, nowMs = 46_000)).isEqualTo(0)
    }

    @Test fun cleanRecordRequiresSpeedLimitDataAndZeroViolations() {
        val noData = TripSummary(1500.0, 1500.0, 120, 0, arrived = true, arrivedAtMs = 0, speedLimitSeen = false, speedingViolations = 0)
        assertThat(Rules.apply(Progress(), noData, 0, ZoneOffset.UTC).unlocked).doesNotContain(Achievement.CLEAN_RECORD)

        val violated = noData.copy(speedLimitSeen = true, speedingViolations = 1)
        assertThat(Rules.apply(Progress(), violated, 0, ZoneOffset.UTC).unlocked).doesNotContain(Achievement.CLEAN_RECORD)

        val clean = noData.copy(speedLimitSeen = true, speedingViolations = 0)
        assertThat(Rules.apply(Progress(), clean, 0, ZoneOffset.UTC).unlocked).contains(Achievement.CLEAN_RECORD)
    }
}
