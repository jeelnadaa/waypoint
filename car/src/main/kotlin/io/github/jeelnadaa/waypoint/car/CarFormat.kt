package io.github.jeelnadaa.waypoint.car

import androidx.car.app.model.Distance
import androidx.car.app.navigation.model.Maneuver
import io.github.jeelnadaa.waypoint.core.model.Units
import kotlin.math.roundToInt

/** Pure mappings from Waypoint's routing data to Car App Library values (unit-tested). */
object CarFormat {

    /** A distance the way a driver reads it: rounded, in the owner's units. */
    fun distance(meters: Double, units: Units): Distance {
        val m = meters.coerceAtLeast(0.0)
        return when (units) {
            Units.METRIC -> when {
                m < 100 -> Distance.create(((m / 5).roundToInt() * 5).toDouble(), Distance.UNIT_METERS)
                m < 1000 -> Distance.create(((m / 10).roundToInt() * 10).toDouble(), Distance.UNIT_METERS)
                m < 10_000 -> Distance.create((m / 100).roundToInt() / 10.0, Distance.UNIT_KILOMETERS_P1)
                else -> Distance.create((m / 1000).roundToInt().toDouble(), Distance.UNIT_KILOMETERS)
            }
            Units.IMPERIAL -> {
                val miles = m / 1609.344
                when {
                    miles < 0.1 -> Distance.create(((m * 3.28084 / 50).roundToInt() * 50).toDouble(), Distance.UNIT_FEET)
                    miles < 10 -> Distance.create((miles * 10).roundToInt() / 10.0, Distance.UNIT_MILES_P1)
                    else -> Distance.create(miles.roundToInt().toDouble(), Distance.UNIT_MILES)
                }
            }
        }
    }

    /** Valhalla maneuver type -> Car App Library maneuver type. A roundabout with a known [exit] says so on the car's own displays. */
    fun maneuverType(valhalla: Int, drivesOnLeft: Boolean = false, exit: Int? = null): Int = when (valhalla) {
        1, 2, 3 -> Maneuver.TYPE_DEPART
        4 -> Maneuver.TYPE_DESTINATION
        5 -> Maneuver.TYPE_DESTINATION_RIGHT
        6 -> Maneuver.TYPE_DESTINATION_LEFT
        7 -> Maneuver.TYPE_NAME_CHANGE
        8, 17, 22 -> Maneuver.TYPE_STRAIGHT
        9 -> Maneuver.TYPE_TURN_SLIGHT_RIGHT
        10 -> Maneuver.TYPE_TURN_NORMAL_RIGHT
        11 -> Maneuver.TYPE_TURN_SHARP_RIGHT
        12 -> Maneuver.TYPE_U_TURN_RIGHT
        13 -> Maneuver.TYPE_U_TURN_LEFT
        14 -> Maneuver.TYPE_TURN_SHARP_LEFT
        15 -> Maneuver.TYPE_TURN_NORMAL_LEFT
        16 -> Maneuver.TYPE_TURN_SLIGHT_LEFT
        18 -> Maneuver.TYPE_ON_RAMP_SLIGHT_RIGHT
        19 -> Maneuver.TYPE_ON_RAMP_SLIGHT_LEFT
        20 -> Maneuver.TYPE_OFF_RAMP_SLIGHT_RIGHT
        21 -> Maneuver.TYPE_OFF_RAMP_SLIGHT_LEFT
        23 -> Maneuver.TYPE_KEEP_RIGHT
        24 -> Maneuver.TYPE_KEEP_LEFT
        25 -> Maneuver.TYPE_MERGE_SIDE_UNSPECIFIED
        37 -> Maneuver.TYPE_MERGE_RIGHT
        38 -> Maneuver.TYPE_MERGE_LEFT
        26 -> when {
            exit != null && exit > 0 -> if (drivesOnLeft) Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CW else Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CCW
            else -> if (drivesOnLeft) Maneuver.TYPE_ROUNDABOUT_ENTER_CW else Maneuver.TYPE_ROUNDABOUT_ENTER_CCW
        }
        27 -> if (drivesOnLeft) Maneuver.TYPE_ROUNDABOUT_EXIT_CW else Maneuver.TYPE_ROUNDABOUT_EXIT_CCW
        28, 29 -> Maneuver.TYPE_FERRY_BOAT
        else -> Maneuver.TYPE_UNKNOWN
    }

    /** Arrow drawn for a Car App Library maneuver type. */
    fun maneuverIcon(carType: Int): Int = when (carType) {
        Maneuver.TYPE_TURN_NORMAL_LEFT -> R.drawable.ic_mnv_turn_left
        Maneuver.TYPE_TURN_NORMAL_RIGHT -> R.drawable.ic_mnv_turn_right
        Maneuver.TYPE_TURN_SLIGHT_LEFT, Maneuver.TYPE_KEEP_LEFT, Maneuver.TYPE_ON_RAMP_SLIGHT_LEFT,
        Maneuver.TYPE_OFF_RAMP_SLIGHT_LEFT, Maneuver.TYPE_MERGE_LEFT -> R.drawable.ic_mnv_slight_left
        Maneuver.TYPE_TURN_SLIGHT_RIGHT, Maneuver.TYPE_KEEP_RIGHT, Maneuver.TYPE_ON_RAMP_SLIGHT_RIGHT,
        Maneuver.TYPE_OFF_RAMP_SLIGHT_RIGHT, Maneuver.TYPE_MERGE_RIGHT -> R.drawable.ic_mnv_slight_right
        Maneuver.TYPE_TURN_SHARP_LEFT -> R.drawable.ic_mnv_sharp_left
        Maneuver.TYPE_TURN_SHARP_RIGHT -> R.drawable.ic_mnv_sharp_right
        Maneuver.TYPE_U_TURN_LEFT, Maneuver.TYPE_U_TURN_RIGHT -> R.drawable.ic_mnv_uturn
        Maneuver.TYPE_ROUNDABOUT_ENTER_CCW, Maneuver.TYPE_ROUNDABOUT_EXIT_CCW, Maneuver.TYPE_ROUNDABOUT_ENTER_CW, Maneuver.TYPE_ROUNDABOUT_EXIT_CW,
        Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CCW, Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CW -> R.drawable.ic_mnv_roundabout
        Maneuver.TYPE_DESTINATION, Maneuver.TYPE_DESTINATION_LEFT, Maneuver.TYPE_DESTINATION_RIGHT -> R.drawable.ic_mnv_arrive
        else -> R.drawable.ic_mnv_straight
    }
}
