package io.github.jeelnadaa.waypoint.car

import android.content.Intent
import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.ScreenManager
import androidx.car.app.Session
import androidx.car.app.navigation.NavigationManager
import androidx.car.app.navigation.NavigationManagerCallback
import androidx.car.app.navigation.model.Destination
import androidx.car.app.navigation.model.Trip
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import io.github.jeelnadaa.waypoint.core.model.GeoTarget
import io.github.jeelnadaa.waypoint.core.model.GeoUriParser
import io.github.jeelnadaa.waypoint.core.model.Place
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.core.nav.GuidanceState
import io.github.jeelnadaa.waypoint.core.nav.streetNow
import io.github.jeelnadaa.waypoint.core.nav.upNext
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** One connection to the car: the map surface, the screen stack and the car's navigation state. */
class WaypointCarSession(private val host: CarHost) : Session() {
    private val map = CarMapController()
    private var surface: CarMapSurface? = null

    override fun onCreateScreen(intent: Intent): Screen {
        val s = CarMapSurface(carContext, host, map)
        surface = s
        carContext.getCarService(AppManager::class.java).setSurfaceCallback(s)
        reportTrips()
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) {
                surface?.release()
                surface = null
            }
        })
        val home = CarHomeScreen(carContext, host, map)
        navigateScreenFor(intent)?.let { target ->
            carContext.getCarService(ScreenManager::class.java).push(target)
        }
        return home
    }

    override fun onNewIntent(intent: Intent) {
        navigateScreenFor(intent)?.let { target ->
            carContext.getCarService(ScreenManager::class.java).push(target)
        }
    }

    /** Handles `ACTION_NAVIGATE` from Google Assistant or other apps (`geo:` / `google.navigation:`). */
    internal fun navigateScreenFor(intent: Intent?): Screen? {
        if (intent == null) return null
        val action = intent.action
        if (action != CarContext.ACTION_NAVIGATE && action != Intent.ACTION_VIEW) return null
        return when (val target = GeoUriParser.parse(intent.dataString)) {
            is GeoTarget.Point -> CarRoutePreviewScreen(
                carContext, host, map,
                Place("nav:${target.point.lat},${target.point.lon}", target.label ?: host.world.value.lexicon.one("destination"), target.point),
            )
            is GeoTarget.Query -> CarSearchScreen(carContext, host, map, initialQuery = target.query)
            null -> null
        }
    }

    internal fun tripFor(t: CarTrip, g: GuidanceState, units: Units): Trip = Trip.Builder().apply {
        fun to(name: String) = Destination.Builder().setName(name).build()
        if (t.hasNextStop) addDestination(to(t.nextStopName ?: host.world.value.lexicon.one("stop")), CarTemplates.estimate(g.nextStopDistanceRemaining, g.nextStopSecondsRemaining, units))
        addDestination(to(t.destinationName), CarTemplates.estimate(g.distanceRemaining, g.secondsRemaining, units))
        setLoading(t.rerouting)
        if (!t.rerouting) {
            val next = g.upNext(t.nextStopName ?: t.destinationName)
            val pace = if (g.distanceRemaining > 0) g.secondsRemaining / g.distanceRemaining else 0.0
            addStep(CarTemplates.step(carContext, next, g.lanes, host.drivesOnLeft), CarTemplates.estimate(next.distanceMeters, next.distanceMeters * pace, units))
        }
        t.route.streetNow(g)?.let { setCurrentRoad(it) }
    }.build()

    /** Tells Android Auto when we navigate (so other navigation apps stop) and what comes next (cluster displays). */
    private fun reportTrips() {
        val nav = carContext.getCarService(NavigationManager::class.java)
        nav.setNavigationManagerCallback(object : NavigationManagerCallback {
            override fun onStopNavigation() = host.endTrip()
        })
        var started = false
        lifecycleScope.launch {
            combine(host.trip, host.units) { t, u -> t to u }.collect { (t, units) ->
                if (t != null && !t.arrived) {
                    if (!started) { nav.navigationStarted(); started = true }
                    val g = t.guidance ?: return@collect
                    val trip = tripFor(t, g, units)
                    try { nav.updateTrip(trip) } catch (_: Exception) { }
                } else if (started) {
                    nav.navigationEnded()
                    started = false
                }
            }
        }
    }
}
