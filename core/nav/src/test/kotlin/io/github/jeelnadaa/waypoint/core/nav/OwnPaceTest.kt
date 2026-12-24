package io.github.jeelnadaa.waypoint.core.nav

import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import org.junit.Test
import kotlin.random.Random

class OwnPaceTest {
    private val indore = GeoPoint(22.72, 75.86)
    private val delhi = GeoPoint(28.63, 77.22)
    private val car = TravelMode.DRIVE

    /** A trip that the average plan gives [minutes], driven at [truth] times its speed. */
    private fun OwnPace.trip(truth: Double, minutes: Int = 25, at: GeoPoint = indore, urban: Boolean = true): Double {
        val planned = minutes * 60 / speedup(at, urban, car)
        val actual = minutes * 60 / truth
        repeat(minutes * 60) { drove(at, urban, car, actual / (minutes * 60), planned / (minutes * 60)) }
        learn()
        return kotlin.math.abs(planned / actual - 1)
    }

    @Test fun aSlowCityIsKnownAfterAFewTrips() {
        val own = OwnPace()
        val errors = (1..8).map { own.trip(0.75) }
        assertThat(errors.first()).isGreaterThan(0.2)
        assertThat(errors.last()).isLessThan(0.05)
        assertThat(own.speedup(indore, true, car)).isWithin(0.04).of(0.75)
        // Other places, the country and other vehicles are not touched.
        assertThat(own.speedup(delhi, true, car)).isEqualTo(1.0)
        assertThat(own.speedup(indore, false, car)).isEqualTo(1.0)
        assertThat(own.speedup(indore, true, TravelMode.MOTORBIKE)).isEqualTo(1.0)
    }

    @Test fun oneBadDayDoesNotTurnItAround() {
        val own = OwnPace()
        repeat(20) { own.trip(1.0) }
        own.trip(0.5)
        assertThat(own.speedup(indore, true, car)).isGreaterThan(0.93)
    }

    @Test fun tripsThatVaryStillGiveTheMiddle() {
        val own = OwnPace()
        val random = Random(5)
        repeat(40) { own.trip(0.9 * kotlin.math.exp((random.nextDouble() - 0.5) * 0.5)) }
        assertThat(own.speedup(indore, true, car)).isWithin(0.06).of(0.9)
    }

    @Test fun itSurvivesARestartAndCanBeForgotten() {
        val own = OwnPace()
        own.trip(0.8)
        own.trip(1.2, urban = false)
        val again = OwnPace(own.save())
        assertThat(again.speedup(indore, true, car)).isEqualTo(own.speedup(indore, true, car))
        assertThat(again.speedup(indore, false, car)).isGreaterThan(1.0)
        assertThat(again.hours).isGreaterThan(0.7)
        assertThat(OwnPace("not json").hours).isEqualTo(0.0)
        again.forget()
        assertThat(again.speedup(indore, true, car)).isEqualTo(1.0)
    }

    /** Where trips go is nobody's business: only about which city is kept. */
    @Test fun onlyARoughPlaceIsKept() {
        val own = OwnPace()
        own.trip(0.8, at = GeoPoint(22.719568, 75.857727))
        assertThat(own.save()).contains("22.7")
        assertThat(own.save()).doesNotContain("22.71")
        assertThat(own.save()).doesNotContain("75.85")
    }

    @Test fun aFewMinutesTeachNothing() {
        val own = OwnPace()
        own.trip(0.5, minutes = 2)
        assertThat(own.speedup(indore, true, car)).isEqualTo(1.0)
    }
}
