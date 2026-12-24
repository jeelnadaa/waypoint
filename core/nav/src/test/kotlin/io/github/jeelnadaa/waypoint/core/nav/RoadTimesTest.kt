package io.github.jeelnadaa.waypoint.core.nav

import com.google.common.collect.Range
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Maneuver
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.RouteLeg
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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

    /** Otherwise the phone would look for the quickest way with other speeds than it then shows. */
    @Test fun theDownloadedRoadsUseTheSameSpeeds() {
        val india = Json.parseToJsonElement(java.io.File("../../tools/routing/speeds.json").readText()).jsonArray.single().jsonObject
        fun speeds(density: String) = india.getValue(density).jsonObject.getValue("way").jsonArray.map { it.jsonPrimitive.double }
        assertThat(speeds("urban")).isEqualTo(RoadTimes.SPEEDS.values.map { it.first })
        assertThat(speeds("rural")).isEqualTo(RoadTimes.SPEEDS.values.map { it.second })
    }

    /** The evening costs time, on the phone and from the server alike, and all parts still add up. */
    @Test fun theHourOfTheDayCounts() {
        fun traffic(hour: Int) = UsualTraffic({ 1_798_050_600_000 + hour * 3_600_000L }, { java.util.TimeZone.getTimeZone("Asia/Kolkata") })
        val phone = ValhallaClient.parse(read("ahmedabad_phone"), TravelMode.DRIVE).first().copy(attributes = ValhallaClient.parseTraceAttributes(read("ahmedabad_roads")))
        val online = ValhallaClient.parse(read("ahmedabad_online"), TravelMode.DRIVE).first()
        for (times in listOf<(Int) -> Route>({ RoadTimes.onPhone(phone, traffic(it)) }, { RoadTimes.online(online, traffic(it)) })) {
            val evening = times(18)
            val night = times(3)
            assertThat(evening.durationSeconds / night.durationSeconds).isIn(Range.closed(1.6, 2.1))
            assertThat(evening.legs.flatMap { it.maneuvers }.sumOf { it.timeSeconds }).isWithin(0.5).of(evening.durationSeconds)
        }
    }

    private fun line(from: GeoPoint, meters: Double, seconds: Double) = Route(
        listOf(RouteLeg(listOf(from, GeoPoint(from.lat + meters / 111_195, from.lon)), meters, seconds, listOf(Maneuver(1, "", emptyList(), meters, seconds, 0), Maneuver(4, "", emptyList(), 0.0, 0.0, 1)))),
        meters, seconds, TravelMode.DRIVE,
    )
}
