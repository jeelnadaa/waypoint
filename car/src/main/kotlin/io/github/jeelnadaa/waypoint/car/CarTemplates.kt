package io.github.jeelnadaa.waypoint.car

import androidx.car.app.CarContext
import androidx.car.app.model.Action
import androidx.car.app.model.CarIcon
import androidx.car.app.model.DateTimeWithZone
import androidx.car.app.navigation.model.Lane
import androidx.car.app.navigation.model.LaneDirection as CarLaneDirection
import androidx.car.app.navigation.model.Maneuver
import androidx.car.app.navigation.model.Step
import androidx.car.app.navigation.model.TravelEstimate
import androidx.core.graphics.drawable.IconCompat
import io.github.jeelnadaa.waypoint.core.model.LaneDirection
import io.github.jeelnadaa.waypoint.core.model.LaneInfo
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.core.nav.UpcomingManeuver
import java.util.TimeZone

/** Small builders shared by the car screens. */
internal object CarTemplates {

    fun icon(ctx: CarContext, res: Int): CarIcon = CarIcon.Builder(IconCompat.createWithResource(ctx, res)).build()

    fun action(ctx: CarContext, title: String, iconRes: Int? = null, onClick: () -> Unit): Action =
        Action.Builder().setTitle(title).apply { iconRes?.let { setIcon(icon(ctx, it)) } }.setOnClickListener(onClick).build()

    fun iconAction(ctx: CarContext, iconRes: Int, onClick: () -> Unit): Action =
        Action.Builder().setIcon(icon(ctx, iconRes)).setOnClickListener(onClick).build()

    fun step(ctx: CarContext, next: UpcomingManeuver, lanes: List<LaneInfo> = emptyList(), drivesOnLeft: Boolean = false): Step {
        val exit = next.maneuver.roundaboutExit
        val type = CarFormat.maneuverType(next.maneuver.type, drivesOnLeft, exit)
        val maneuver = Maneuver.Builder(type).setIcon(icon(ctx, CarFormat.maneuverIcon(type))).apply {
            if (type == Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CW || type == Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CCW) setRoundaboutExitNumber(exit!!)
        }.build()
        return Step.Builder(next.maneuver.instruction).setManeuver(maneuver).apply {
            next.maneuver.streetNames.firstOrNull()?.let { setRoad(it) }
            if (lanes.isNotEmpty()) {
                val activeLane = lanes.firstOrNull { it.active } ?: lanes.first()
                lanes.forEach { l ->
                    val lb = Lane.Builder()
                    l.directions.forEach { dir -> lb.addDirection(CarLaneDirection.create(laneShape(dir), l.active)) }
                    addLane(lb.build())
                }
                setLanesImage(icon(ctx, laneImageRes(activeLane.directions.firstOrNull())))
            }
        }.build()
    }

    internal fun laneShape(dir: LaneDirection): Int = when (dir) {
        LaneDirection.THROUGH -> CarLaneDirection.SHAPE_STRAIGHT
        LaneDirection.SLIGHT_LEFT -> CarLaneDirection.SHAPE_SLIGHT_LEFT
        LaneDirection.LEFT -> CarLaneDirection.SHAPE_NORMAL_LEFT
        LaneDirection.SHARP_LEFT -> CarLaneDirection.SHAPE_SHARP_LEFT
        LaneDirection.SLIGHT_RIGHT -> CarLaneDirection.SHAPE_SLIGHT_RIGHT
        LaneDirection.RIGHT -> CarLaneDirection.SHAPE_NORMAL_RIGHT
        LaneDirection.SHARP_RIGHT -> CarLaneDirection.SHAPE_SHARP_RIGHT
        LaneDirection.UTURN -> CarLaneDirection.SHAPE_U_TURN_LEFT
        LaneDirection.MERGE_LEFT -> CarLaneDirection.SHAPE_SLIGHT_LEFT
        LaneDirection.MERGE_RIGHT -> CarLaneDirection.SHAPE_SLIGHT_RIGHT
    }

    private fun laneImageRes(dir: LaneDirection?): Int = when (dir) {
        LaneDirection.LEFT -> R.drawable.ic_mnv_turn_left
        LaneDirection.SLIGHT_LEFT, LaneDirection.MERGE_LEFT -> R.drawable.ic_mnv_slight_left
        LaneDirection.SHARP_LEFT -> R.drawable.ic_mnv_sharp_left
        LaneDirection.RIGHT -> R.drawable.ic_mnv_turn_right
        LaneDirection.SLIGHT_RIGHT, LaneDirection.MERGE_RIGHT -> R.drawable.ic_mnv_slight_right
        LaneDirection.SHARP_RIGHT -> R.drawable.ic_mnv_sharp_right
        LaneDirection.UTURN -> R.drawable.ic_mnv_uturn
        else -> R.drawable.ic_mnv_straight
    }

    fun estimate(meters: Double, seconds: Double, units: Units, now: Long = System.currentTimeMillis()): TravelEstimate =
        TravelEstimate.Builder(
            CarFormat.distance(meters, units),
            DateTimeWithZone.create(now + (seconds * 1000).toLong(), TimeZone.getDefault()),
        ).setRemainingTimeSeconds(seconds.toLong().coerceAtLeast(0)).build()
}
