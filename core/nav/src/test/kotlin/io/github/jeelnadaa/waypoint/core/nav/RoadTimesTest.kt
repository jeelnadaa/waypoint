package io.github.jeelnadaa.waypoint.core.nav

import com.google.common.collect.Range
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Maneuver
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteLeg
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import org.junit.Test

/** Answers recorded on 2026-12-22 from the phone's engine with the India roads, and from the online server. */
class RoadTimesTest {
    private fun read(name: String) = javaClass.getResource("/roadtimes/$name.json")!!.readText()
    private fun phone(name: String, mode: TravelMode = TravelMode.DRIVE) =
        RoadTimes.onPhone(ValhallaClient.parse(read("${name}_phone"), mode).first().copy(attributes = ValhallaClient.parseTraceAttributes(read("${name}_roads"))))
    private fun online(name: String, mode: TravelMode = TravelMode.DRIVE) = RoadTimes.online(ValhallaClient.parse(read("${name}_online"), mode).first())
    private fun Route.kmh() = distanceMeters / durationSeconds * 3.6

    @Test fun aCityDriveTakesAsLongAsCityDrivesDo() {
        for (city in listOf("indore_city", "indore_streets", "ahmedabad")) for (r in listOf(phone(city), online(city))) {
            assertWithMessage("$city ${r.durationSeconds / 60} min").that(r.kmh()).isIn(Range.closed(18.0, 27.0))
        }
    }

    @Test fun phoneAndServerAgree() {
        for (trip in listOf("indore_city", "indore_streets", "ahmedabad", "vadodara_bharuch")) {
            assertWithMessage(trip).that(phone(trip).durationSeconds / online(trip).durationSeconds).isIn(Range.closed(0.85, 1.18))
        }
    }

    @Test fun aHighwayIsNotACity() {
        assertThat(phone("vadodara_bharuch").kmh()).isIn(Range.closed(50.0, 62.0))
        assertThat(online("vadodara_bharuch").kmh()).isIn(Range.closed(50.0, 62.0))
    }

    @Test fun aMotorbikeIsQuickerInTheCityAndSlowerOnTheHighway() {
        assertThat(phone("indore_city", TravelMode.MOTORBIKE).durationSeconds).isLessThan(phone("indore_city").durationSeconds)
        assertThat(phone("vadodara_bharuch", TravelMode.MOTORBIKE).durationSeconds).isGreaterThan(phone("vadodara_bharuch").durationSeconds)
    }

    @Test fun walkingCyclingAndOtherCountriesStayAsTheyAre() {
        for (mode in listOf(TravelMode.WALK, TravelMode.BIKE)) {
            val raw = ValhallaClient.parse(read("indore_city_online"), mode).first()
            assertThat(RoadTimes.online(raw)).isSameInstanceAs(raw)
        }
        val berlin = line(GeoPoint(52.5, 13.4), 3_000.0, 300.0)
        assertThat(RoadTimes.online(berlin)).isSameInstanceAs(berlin)
        assertThat(RoadTimes.onPhone(berlin)).isSameInstanceAs(berlin)
    }

    @Test fun legStepAndTotalTimesFitTogetherEvenWithoutKnownRoads() {
        val far = line(GeoPoint(19.0, 73.0), 260_000.0, 260_000.0 / 25)
        val r = RoadTimes.onPhone(far)
        assertThat(r.kmh()).isWithin(1.0).of(62.0)
        for (route in listOf(r, phone("ahmedabad"), online("ahmedabad"))) {
            assertThat(route.legs.sumOf { it.durationSeconds }).isWithin(0.5).of(route.durationSeconds)
            assertThat(route.legs.flatMap { it.maneuvers }.sumOf { it.timeSeconds }).isWithin(0.5).of(route.durationSeconds)
            assertThat(route.freeFlowSeconds).isEqualTo(route.durationSeconds)
        }
    }

    private fun line(from: GeoPoint, meters: Double, seconds: Double) = Route(
        listOf(RouteLeg(listOf(from, GeoPoint(from.lat + meters / 111_195, from.lon)), meters, seconds, listOf(Maneuver(1, "", emptyList(), meters, seconds, 0), Maneuver(4, "", emptyList(), 0.0, 0.0, 1)))),
        meters, seconds, TravelMode.DRIVE,
    )
}
