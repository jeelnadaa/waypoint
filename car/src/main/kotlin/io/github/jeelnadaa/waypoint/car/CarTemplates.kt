package io.github.jeelnadaa.waypoint.car

import androidx.car.app.CarContext
import androidx.car.app.model.Action
import androidx.car.app.model.CarIcon
import androidx.car.app.model.DateTimeWithZone
import androidx.car.app.navigation.model.Maneuver
import androidx.car.app.navigation.model.Step
import androidx.car.app.navigation.model.TravelEstimate
import androidx.core.graphics.drawable.IconCompat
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

    fun step(ctx: CarContext, next: UpcomingManeuver): Step {
        val type = CarFormat.maneuverType(next.maneuver.type)
        val maneuver = Maneuver.Builder(type).setIcon(icon(ctx, CarFormat.maneuverIcon(type))).build()
        return Step.Builder(next.maneuver.instruction).setManeuver(maneuver).apply {
            next.maneuver.streetNames.firstOrNull()?.let { setRoad(it) }
        }.build()
    }

    fun estimate(meters: Double, seconds: Double, units: Units, now: Long = System.currentTimeMillis()): TravelEstimate =
        TravelEstimate.Builder(
            CarFormat.distance(meters, units),
            DateTimeWithZone.create(now + (seconds * 1000).toLong(), TimeZone.getDefault()),
        ).setRemainingTimeSeconds(seconds.toLong().coerceAtLeast(0)).build()
}
