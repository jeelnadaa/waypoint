package io.github.jeelnadaa.waypoint.car

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.Header
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.MessageInfo
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.navigation.model.RoutingInfo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.jeelnadaa.waypoint.core.map.FollowMode
import io.github.jeelnadaa.waypoint.core.nav.UpcomingManeuver
import io.github.jeelnadaa.waypoint.core.nav.upNext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The root car screen: the map with Search and saved places while browsing, turn-by-turn while
 * navigating (NavigationTemplate in both cases, so the map never leaves the screen).
 */
class CarHomeScreen(carContext: CarContext, private val host: CarHost, private val map: CarMapController) : Screen(carContext) {

    /** Where a trip that was cut short was going. */
    private var openTrip: String? = null
    private var continuing = false

    init {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // Rebuild the template only when what it shows changes (the host limits template updates).
                combine(host.trip, host.world, host.units, host.muted, map.follow) { trip, world, units, muted, follow ->
                    listOf(trip?.let { shown(it) }, world.id, world.colors, units, muted, trip != null && follow != FollowMode.NONE)
                }.distinctUntilChanged().drop(1).collect { invalidate() }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                host.trip.map { it == null }.distinctUntilChanged().collect { browsing ->
                    val open = if (browsing) host.openTrip() else null
                    if (open != openTrip) { openTrip = open; invalidate() }
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                host.trip.map { it?.wrongSide == true }.distinctUntilChanged().collect { if (it) CarTemplates.toast(carContext, carContext.getString(R.string.car_wrong_side)) }
            }
        }
        lifecycleScope.launch {
            var navigating = false
            host.trip.collect { t ->
                // Trip start: follow heading-up; trip end: back to a north-up follow.
                if ((t != null) != navigating) {
                    navigating = t != null
                    map.recenter(headingUp = navigating)
                }
            }
        }
    }

    /** The parts of a trip the template shows, rounded so GPS noise does not rebuild it every second. */
    private fun shown(t: CarTrip): List<Any?> {
        val g = t.guidance
        return listOf(
            g?.next?.maneuver?.beginShapeIndex, g?.next?.distanceMeters?.let { (it / 10).roundToInt() },
            g?.distanceRemaining?.let { (it / 100).roundToInt() }, g?.secondsRemaining?.let { (it / 60).roundToInt() },
            g?.nextStopDistanceRemaining?.let { (it / 100).roundToInt() }, g?.currentLegIndex,
            g?.then?.beginShapeIndex, g?.lanes, t.rerouting, t.arrived, t.destinationName, t.stops.map { it.name }, t.alternatives.isNotEmpty(),
        )
    }

    override fun onGetTemplate(): Template {
        if (!host.locationAllowed()) {
            return MessageTemplate.Builder(carContext.getString(R.string.car_location_needed))
                .setHeader(Header.Builder().setTitle(carContext.applicationInfo.loadLabel(carContext.packageManager)).setStartHeaderAction(Action.APP_ICON).build()).build()
        }
        val world = host.world.value
        val lex = world.lexicon
        val trip = host.trip.value
        val builder = NavigationTemplate.Builder()
            .setMapActionStrip(mapActions(world, trip))
            .setPanModeListener { }
        if (trip == null) {
            builder.setActionStrip(
                ActionStrip.Builder()
                    .apply { if (openTrip != null) addAction(CarTemplates.action(carContext, world, carContext.getString(R.string.car_continue)) { continueTrip() }) }
                    .addAction(CarTemplates.action(carContext, world, carContext.getString(R.string.car_search), R.drawable.ic_car_search, main = true) {
                        screenManager.push(CarSearchScreen(carContext, host, map))
                    })
                    .addAction(CarTemplates.action(carContext, world, lex.other("saved_places"), R.drawable.ic_car_saved) {
                        screenManager.push(CarSavedScreen(carContext, host, map))
                    })
                    .addAction(menu())
                    .build(),
            )
            return builder.build()
        }
        val units = host.units.value
        val g = trip.guidance
        builder.setActionStrip(
            ActionStrip.Builder()
                .addAction(
                    CarTemplates.iconAction(carContext, world, R.drawable.ic_car_search) {
                        screenManager.push(CarSearchScreen(carContext, host, map, forStop = true))
                    },
                )
                .addAction(
                    CarTemplates.iconAction(carContext, world, if (host.muted.value) R.drawable.ic_car_volume_off else R.drawable.ic_car_volume) {
                        host.toggleMute()
                    },
                )
                .addAction(menu())
                .addAction(
                    CarTemplates.action(carContext, world, carContext.getString(if (trip.arrived) R.string.car_done else R.string.car_end_trip), main = true) {
                        host.endTrip()
                    },
                )
                .build(),
        )
        when {
            trip.arrived -> builder.setNavigationInfo(
                MessageInfo.Builder(lex.one("arrived")).setText(trip.destinationName)
                    .setImage(CarTemplates.icon(carContext, R.drawable.ic_mnv_arrive)).build(),
            )
            trip.rerouting -> builder.setNavigationInfo(MessageInfo.Builder(lex.one("rerouting")).build())
            g == null -> builder.setNavigationInfo(RoutingInfo.Builder().setLoading(true).build())
            else -> {
                // On the last stretch the stop itself is what comes next.
                val next = g.upNext(trip.nextStopName ?: trip.destinationName)
                builder.setNavigationInfo(
                    RoutingInfo.Builder()
                        .setCurrentStep(CarTemplates.step(carContext, next, g.lanes, host.drivesOnLeft), CarFormat.distance(next.distanceMeters, units))
                        .apply { g.then?.let { setNextStep(CarTemplates.step(carContext, UpcomingManeuver(it, 0.0), drivesOnLeft = host.drivesOnLeft)) } }
                        .build(),
                )
            }
        }
        if (g != null && !trip.arrived && !trip.rerouting) {
            builder.setDestinationTravelEstimate(
                if (trip.hasNextStop) CarTemplates.estimate(g.nextStopDistanceRemaining, g.nextStopSecondsRemaining, units, trip.nextStopName)
                else CarTemplates.estimate(g.distanceRemaining, g.secondsRemaining, units, trip.destinationName),
            )
        }
        CarTemplates.cardColor(world.colors)?.let(builder::setBackgroundColor)
        return builder.build()
    }

    private fun menu() = CarTemplates.iconAction(carContext, host.world.value, R.drawable.ic_car_menu) { screenManager.push(CarMenuScreen(carContext, host, map)) }

    private fun continueTrip() {
        val to = openTrip ?: return
        if (continuing) return
        continuing = true
        CarTemplates.toast(carContext, carContext.getString(R.string.car_continuing, to))
        lifecycleScope.launch {
            val going = try { host.continueTrip() } catch (e: CancellationException) { throw e } catch (_: Exception) { false }
            continuing = false
            if (!going) CarTemplates.toast(carContext, carContext.getString(R.string.car_continue_failed))
        }
    }

    /** While the map follows there is nothing to recentre: the same button then shows every way at once. */
    private fun mapActions(world: CarWorld, trip: CarTrip?): ActionStrip = ActionStrip.Builder()
        .addAction(Action.PAN)
        .addAction(
            if (trip != null && !trip.arrived && trip.alternatives.isNotEmpty() && map.follow.value != FollowMode.NONE) {
                CarTemplates.iconAction(carContext, world, R.drawable.ic_car_ways) { screenManager.push(CarWaysScreen(carContext, host, map)) }
            } else CarTemplates.iconAction(carContext, world, R.drawable.ic_car_recenter) { map.recenter(headingUp = host.trip.value != null) },
        )
        .addAction(CarTemplates.iconAction(carContext, world, R.drawable.ic_car_zoom_in) { map.zoomBy(1.0) })
        .addAction(CarTemplates.iconAction(carContext, world, R.drawable.ic_car_zoom_out) { map.zoomBy(-1.0) })
        .build()
}
