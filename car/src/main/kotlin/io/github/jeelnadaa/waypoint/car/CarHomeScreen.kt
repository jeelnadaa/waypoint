package io.github.jeelnadaa.waypoint.car

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.MessageInfo
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.navigation.model.RoutingInfo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The root car screen: the map with Search and saved places while browsing, turn-by-turn while
 * navigating (NavigationTemplate in both cases, so the map never leaves the screen).
 */
class CarHomeScreen(carContext: CarContext, private val host: CarHost, private val map: CarMapController) : Screen(carContext) {

    private var panning = false

    init {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // Rebuild the template only when what it shows changes (the host limits template updates).
                combine(host.trip, host.world, host.units, host.muted) { trip, world, units, muted ->
                    listOf(trip?.let { shown(it) }, world.id, units, muted)
                }.distinctUntilChanged().drop(1).collect { invalidate() }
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
            t.rerouting, t.arrived, t.destinationName, t.nextStopName, t.hasNextStop, t.alternatives.size,
        )
    }

    override fun onGetTemplate(): Template {
        if (!host.locationAllowed()) {
            return MessageTemplate.Builder(carContext.getString(R.string.car_location_needed))
                .setHeaderAction(Action.APP_ICON).build()
        }
        val lex = host.world.value.lexicon
        val trip = host.trip.value
        val builder = NavigationTemplate.Builder()
            .setMapActionStrip(mapActions())
            .setPanModeListener { panning = it }
        if (trip == null) {
            builder.setActionStrip(
                ActionStrip.Builder()
                    .addAction(CarTemplates.action(carContext, carContext.getString(R.string.car_search), R.drawable.ic_car_search) {
                        screenManager.push(CarSearchScreen(carContext, host, map))
                    })
                    .addAction(CarTemplates.action(carContext, lex.other("saved_places"), R.drawable.ic_car_saved) {
                        screenManager.push(CarSavedScreen(carContext, host, map))
                    })
                    .build(),
            )
            return builder.build()
        }
        val units = host.units.value
        val g = trip.guidance
        builder.setActionStrip(
            ActionStrip.Builder()
                .addAction(
                    CarTemplates.iconAction(carContext, R.drawable.ic_car_search) {
                        screenManager.push(CarSearchScreen(carContext, host, map, forStop = true))
                    },
                )
                .addAction(
                    CarTemplates.iconAction(carContext, if (host.muted.value) R.drawable.ic_car_volume_off else R.drawable.ic_car_volume) {
                        host.toggleMute()
                    },
                )
                .addAction(
                    CarTemplates.action(carContext, carContext.getString(if (trip.arrived) R.string.car_done else R.string.car_end_trip)) {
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
            trip.rerouting || g?.next == null -> builder.setNavigationInfo(
                if (trip.rerouting) MessageInfo.Builder(lex.one("rerouting")).build()
                else RoutingInfo.Builder().setLoading(true).build(),
            )
            else -> {
                val next = g.next!!
                builder.setNavigationInfo(
                    RoutingInfo.Builder()
                        .setCurrentStep(CarTemplates.step(carContext, next, g.lanes, host.drivesOnLeft), CarFormat.distance(next.distanceMeters, units))
                        .build(),
                )
                val dist = if (trip.hasNextStop) g.nextStopDistanceRemaining else g.distanceRemaining
                val secs = if (trip.hasNextStop) g.nextStopSecondsRemaining else g.secondsRemaining
                builder.setDestinationTravelEstimate(CarTemplates.estimate(dist, secs, units))
            }
        }
        return builder.build()
    }

    private fun mapActions(): ActionStrip = ActionStrip.Builder()
        .addAction(Action.PAN)
        .addAction(CarTemplates.iconAction(carContext, R.drawable.ic_car_recenter) { map.recenter(headingUp = host.trip.value != null) })
        .addAction(CarTemplates.iconAction(carContext, R.drawable.ic_car_zoom_in) { map.zoomBy(1.0) })
        .addAction(CarTemplates.iconAction(carContext, R.drawable.ic_car_zoom_out) { map.zoomBy(-1.0) })
        .build()
}
