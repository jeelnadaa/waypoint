package io.github.jeelnadaa.waypoint.core.nav

import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.core.model.EdgeAttribute
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.LaneDirection
import io.github.jeelnadaa.waypoint.core.model.LaneInfo
import io.github.jeelnadaa.waypoint.core.model.Maneuver
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteAttributes
import io.github.jeelnadaa.waypoint.core.model.RouteLeg
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.core.model.Units
import org.junit.Test

class RouteAlternativesAndAttributesTest {
    private val km = 0.0089932

    private fun straightRoute(latOffset: Double, durationSec: Double, distanceM: Double = 5000.0): Route {
        val pts = (0..10).map { i ->
            val midBump = if (i in 2..8) latOffset else 0.0
            GeoPoint(28.60 + midBump, 77.20 + i * 0.5 * km)
        }
        return Route(
            legs = listOf(
                RouteLeg(
                    points = pts,
                    distanceMeters = distanceM,
                    durationSeconds = durationSec,
                    maneuvers = listOf(
                        Maneuver(1, "Head east", listOf("Road A"), distanceM, durationSec, 0),
                        Maneuver(10, "Turn right", listOf("Road B"), 200.0, 20.0, 9),
                        Maneuver(4, "Arrive", emptyList(), 0.0, 0.0, 10),
                    ),
                ),
            ),
            distanceMeters = distanceM,
            durationSeconds = durationSec,
            mode = TravelMode.DRIVE,
        )
    }

    @Test fun deltaAndCalloutLabelsMatchGoogleStyle() {
        val current = straightRoute(0.0, durationSec = 1200.0)
        val faster = straightRoute(0.01, durationSec = 1020.0)
        val slower = straightRoute(-0.01, durationSec = 1440.0)
        val similar = straightRoute(0.02, durationSec = 1220.0)

        assertThat(RouteAlternatives.deltaLabel(faster, current)).isEqualTo("3 min faster")
        assertThat(RouteAlternatives.isFaster(faster, current)).isTrue()
        assertThat(RouteAlternatives.deltaLabel(slower, current)).isEqualTo("+4 min")
        assertThat(RouteAlternatives.isFaster(slower, current)).isFalse()
        assertThat(RouteAlternatives.deltaLabel(similar, current)).isEqualTo("Similar ETA")
        assertThat(RouteAlternatives.calloutLabel(current, current, isPrimary = true)).isEqualTo("20 min")
        assertThat(RouteAlternatives.calloutLabel(faster, current, isPrimary = false)).contains("3 min faster")
    }

    @Test fun calloutPointPicksWidestDivergenceAndDistinctFiltersDuplicates() {
        val main = straightRoute(0.0, 1200.0)
        val nearDup = straightRoute(0.0001, 1210.0)
        val distinct = straightRoute(0.01, 1080.0)

        assertThat(RouteAlternatives.isDistinct(nearDup, main)).isFalse()
        assertThat(RouteAlternatives.isDistinct(distinct, main)).isTrue()
        assertThat(RouteAlternatives.distinctAlternatives(main, listOf(nearDup, distinct))).containsExactly(distinct)

        val pt = RouteAlternatives.calloutPoint(distinct, listOf(main))!!
        assertThat(pt.lat).isGreaterThan(28.605)
    }

    @Test fun nearestAlternativeIndexHitsCloseAlternateOnly() {
        val main = straightRoute(0.0, 1200.0)
        val alt = straightRoute(0.01, 1100.0)
        val tapNearAlt = GeoPoint(28.6101, 77.20 + 2.5 * km)
        val tapFar = GeoPoint(28.70, 77.50)

        assertThat(RouteAlternatives.nearestAlternativeIndex(tapNearAlt, listOf(main, alt), primaryIndex = 0, maxDistanceMeters = 100.0)).isEqualTo(1)
        assertThat(RouteAlternatives.nearestAlternativeIndex(tapFar, listOf(main, alt), primaryIndex = 0, maxDistanceMeters = 100.0)).isNull()
    }

    @Test fun parsesValhallaTraceAttributesObjectAndStringLanes() {
        val json = """
            {
              "edges": [
                {
                  "begin_shape_index": 0,
                  "end_shape_index": 5,
                  "way_id": 123456,
                  "speed_limit": 60,
                  "speed": 50,
                  "lane_count": 3,
                  "turn_lanes": [
                    {"directions": ["left", "through"], "active": true},
                    {"directions": ["through"], "active": false},
                    {"directions": ["right"], "active": false}
                  ]
                },
                {
                  "begin_shape_index": 6,
                  "end_shape_index": 10,
                  "speed_limit": 40,
                  "turn_lanes": "slight_left|through;right"
                }
              ]
            }
        """.trimIndent()
        val attrs = ValhallaClient.parseTraceAttributes(json)
        assertThat(attrs.edges).hasSize(2)
        val e0 = attrs.edgeAt(3)!!
        assertThat(e0.speedLimitKmh).isEqualTo(60.0)
        assertThat(e0.lanes).hasSize(3)
        assertThat(e0.lanes[0].active).isTrue()
        assertThat(e0.lanes[0].directions).containsExactly(LaneDirection.LEFT, LaneDirection.THROUGH).inOrder()
        val e1 = attrs.edgeAt(8)!!
        assertThat(e1.speedLimitKmh).isEqualTo(40.0)
        assertThat(e1.lanes).hasSize(2)
        assertThat(e1.lanes[1].directions).containsExactly(LaneDirection.THROUGH, LaneDirection.RIGHT).inOrder()

        assertThat(ValhallaClient.parseTraceAttributes("not json").isEmpty).isTrue()
        assertThat(ValhallaClient.traceAttributesRequestJson(straightRoute(0.0, 600.0))).contains("edge.speed_limit")
    }

    @Test fun guidanceEmitsSpeedingAndLanesAndChatterOnLongQuietStraight() {
        var now = 0L
        val route = straightRoute(0.0, durationSec = 400.0, distanceM = 5000.0).copy(
            attributes = RouteAttributes(
                edges = listOf(
                    EdgeAttribute(
                        beginShapeIndex = 0,
                        endShapeIndex = 10,
                        speedLimitKmh = 50.0,
                        lanes = listOf(
                            LaneInfo(listOf(LaneDirection.THROUGH)),
                            LaneInfo(listOf(LaneDirection.RIGHT)),
                        ),
                    ),
                ),
            ),
        )
        val engine = GuidanceEngine(route, Units.METRIC, clock = { now }, announceDepart = false)

        // Over 50 km/h limit (driving 72 km/h = 20 m/s) for 5 seconds triggers SPEEDING.
        val p0 = GeoPoint(28.60, 77.20 + 0.1 * km)
        val r1 = engine.update(p0, speedMps = 20.0, accuracyMeters = 5.0)
        assertThat(r1.state.speedLimitKmh).isEqualTo(50.0)
        assertThat(r1.state.isSpeeding).isFalse()
        assertThat(r1.state.lanes.last().active).isTrue() // auto-matched to upcoming RIGHT maneuver

        now = 5_000L
        val r2 = engine.update(p0, speedMps = 20.0, accuracyMeters = 5.0)
        assertThat(r2.state.isSpeeding).isTrue()
        assertThat(r2.events.map { it.type }).contains(GuidanceEventType.SPEEDING)

        // Drive calmly within limit on a 5 km straight for 95 s -> CHATTER fires.
        now = 100_000L
        val r3 = engine.update(p0, speedMps = 12.0, accuracyMeters = 5.0)
        assertThat(r3.state.isSpeeding).isFalse()
        assertThat(r3.events.map { it.type }).contains(GuidanceEventType.CHATTER)

        // Cooldown prevents repeating chatter right away.
        now = 130_000L
        val r4 = engine.update(p0, speedMps = 12.0, accuracyMeters = 5.0)
        assertThat(r4.events.map { it.type }).doesNotContain(GuidanceEventType.CHATTER)
    }
}
