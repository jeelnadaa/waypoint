package io.github.jeelnadaa.waypoint.car

import android.graphics.Canvas
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.model.Action
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.model.CarText
import androidx.car.app.model.DateTimeWithZone
import androidx.car.app.model.Row
import androidx.car.app.navigation.model.Lane
import androidx.car.app.navigation.model.LaneDirection as CarLaneDirection
import androidx.car.app.navigation.model.Maneuver
import androidx.car.app.navigation.model.Step
import androidx.car.app.navigation.model.TravelEstimate
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.IconCompat
import io.github.jeelnadaa.waypoint.core.map.MapOverlayColors
import io.github.jeelnadaa.waypoint.core.model.LaneDirection
import io.github.jeelnadaa.waypoint.core.model.LaneInfo
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.core.nav.UpcomingManeuver
import io.github.jeelnadaa.waypoint.core.themes.Contrast
import java.util.TimeZone

/** Small builders shared by the car screens. */
internal object CarTemplates {

    /** The car tints it, so it can be seen on its light and its dark panels. */
    fun icon(ctx: android.content.Context, res: Int): CarIcon = CarIcon.Builder(IconCompat.createWithResource(ctx, res)).setTint(CarColor.DEFAULT).build()

    /** How many rows this car shows in a list (often six while driving). */
    fun rows(ctx: CarContext): Int = runCatching {
        ctx.getCarService(ConstraintManager::class.java).getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST)
    }.getOrDefault(6).coerceAtLeast(2)

    /** One page of [all]; when they do not fit, the last row leads to the next page (and from the last one back to the first). */
    fun <T> page(ctx: CarContext, all: List<T>, page: Int, more: (Int) -> Unit, row: (T) -> Row): List<Row> {
        val fits = rows(ctx)
        if (all.size <= fits) return all.map(row)
        val pages = all.chunked(fits - 1)
        val at = page.mod(pages.size)
        return pages[at].map(row) + Row.Builder().setTitle(ctx.getString(R.string.car_more)).setBrowsable(true).setOnClickListener { more((at + 1) % pages.size) }.build()
    }

    fun toast(ctx: CarContext, text: String) {
        runCatching { CarToast.makeText(ctx, text, CarToast.LENGTH_LONG).show() }
    }

    /** The turn card in the world's own colour, as long as white text can be read on it; else the car's. */
    fun cardColor(colors: MapOverlayColors): CarColor? = listOf(colors.route, colors.surface).map { it or 0xFF000000.toInt() }
        .firstOrNull { Contrast.ratio(it, 0xFFFFFFFF.toInt()) >= 4.5 }?.let { CarColor.createCustom(it, it) }

    /** [main]: the one button that matters most here, in the world's own colour. */
    fun action(ctx: CarContext, world: CarWorld, title: String, iconRes: Int? = null, main: Boolean = false, onClick: () -> Unit): Action =
        Action.Builder().setTitle(title).apply {
            iconRes?.let { setIcon(CarIcons.panel(ctx, world, it)) }
            if (main) CarIcons.accent(world)?.let { setFlags(Action.FLAG_PRIMARY).setBackgroundColor(it) }
        }.setOnClickListener(onClick).build()

    fun iconAction(ctx: CarContext, world: CarWorld, iconRes: Int, onClick: () -> Unit): Action =
        Action.Builder().setIcon(CarIcons.panel(ctx, world, iconRes)).setOnClickListener(onClick).build()

    fun step(ctx: CarContext, next: UpcomingManeuver, lanes: List<LaneInfo> = emptyList(), drivesOnLeft: Boolean = false): Step {
        val exit = next.maneuver.roundaboutExit
        val type = CarFormat.maneuverType(next.maneuver.type, drivesOnLeft, exit)
        val maneuver = Maneuver.Builder(type).setIcon(icon(ctx, CarFormat.maneuverIcon(type))).apply {
            if (type == Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CW || type == Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CCW) setRoundaboutExitNumber(exit!!)
        }.build()
        val street = next.maneuver.streetNames.firstOrNull()
        return Step.Builder(next.maneuver.instruction.ifBlank { street.orEmpty() }).setManeuver(maneuver).apply {
            street?.let { setRoad(it) }
            if (lanes.isNotEmpty()) {
                lanes.forEach { l ->
                    val lb = Lane.Builder()
                    l.directions.forEach { dir -> lb.addDirection(CarLaneDirection.create(laneShape(dir), l.active)) }
                    addLane(lb.build())
                }
                setLanesImage(lanesImage(ctx, lanes))
            }
        }.build()
    }

    /** All lanes side by side, the ones to be in bright: this picture is what the car shows. */
    private fun lanesImage(ctx: CarContext, lanes: List<LaneInfo>): CarIcon {
        val side = 74
        val picture = createBitmap(side * lanes.size, side)
        val canvas = Canvas(picture)
        lanes.forEachIndexed { i, lane ->
            ContextCompat.getDrawable(ctx, laneImageRes(lane.directions.firstOrNull()))?.mutate()?.apply {
                alpha = if (lane.active) 255 else 90
                setBounds(i * side + 7, 7, (i + 1) * side - 7, side - 7)
                draw(canvas)
            }
        }
        return CarIcon.Builder(IconCompat.createWithBitmap(picture)).setTint(CarColor.DEFAULT).build()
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

    fun estimate(meters: Double, seconds: Double, units: Units, to: String? = null, now: Long = System.currentTimeMillis()): TravelEstimate =
        TravelEstimate.Builder(
            CarFormat.distance(meters, units),
            DateTimeWithZone.create(now + (seconds * 1000).toLong(), TimeZone.getDefault()),
        ).setRemainingTimeSeconds(seconds.toLong().coerceAtLeast(0)).apply { to?.let { setTripText(CarText.create(it)) } }.build()
}
