package io.github.jeelnadaa.waypoint.car

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.Header
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.MapController
import androidx.car.app.navigation.model.MapWithContentTemplate
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import io.github.jeelnadaa.waypoint.core.model.Format
import io.github.jeelnadaa.waypoint.core.model.Place
import io.github.jeelnadaa.waypoint.core.model.Route
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** Routes to a place, drawn on the map. Tapping one, in the list or on the map, shows it; its button starts the trip. */
class CarRoutePreviewScreen(
    carContext: CarContext,
    private val host: CarHost,
    private val map: CarMapController,
    private val destination: Place,
) : Screen(carContext) {
    private var routes: List<Route>? = null
    private var failed = false

    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) = map.clearPreview()
        })
        lifecycleScope.launch {
            val result = runCatching { host.routesTo(destination) }
            routes = result.getOrNull().orEmpty()
            failed = result.isFailure || routes.isNullOrEmpty()
            routes?.takeIf { it.isNotEmpty() }?.let { map.showPreview(it, destination.point) }
            invalidate()
            map.selected.drop(1).collect { invalidate() }
        }
    }

    override fun onGetTemplate(): Template {
        val units = host.units.value
        val world = host.world.value
        val start = world.lexicon.one("start_navigation")
        val list = ListTemplate.Builder()
            .setHeader(Header.Builder().setTitle(destination.name).setStartHeaderAction(Action.BACK).build())
        val r = routes
        if (r == null) {
            list.setLoading(true)
        } else {
            list.setSingleList(
                ItemList.Builder().setNoItemsMessage(carContext.getString(R.string.car_route_failed)).apply {
                    if (!failed) r.take(3).forEachIndexed { i, route ->
                        val summary = carContext.getString(
                            R.string.car_route_summary,
                            Format.duration(route.durationSeconds), Format.distance(route.distanceMeters, units),
                        )
                        val delta = if (i == 0) "" else io.github.jeelnadaa.waypoint.core.nav.RouteAlternatives.deltaLabel(route, r.first())
                        val via = route.viaStreets.firstOrNull()?.let { carContext.getString(R.string.car_via, it) }
                        val traffic = route.traffic?.delaySeconds?.takeIf { it >= 60 }?.let { carContext.getString(R.string.car_traffic_delay, Format.duration(it)) }
                        val sub = listOfNotNull(via, delta.takeIf { it.isNotEmpty() }, traffic).joinToString(" · ")
                        addItem(
                            Row.Builder().setTitle(summary).setImage(CarIcons.way(carContext, world, chosen = i == map.selected.value)).apply {
                                if (sub.isNotEmpty()) addText(sub)
                            }.addAction(CarTemplates.action(carContext, world, start, main = i == map.selected.value) { start(i) })
                                .setOnClickListener { map.select(i) }.build(),
                        )
                    }
                }.build(),
            )
        }
        return MapWithContentTemplate.Builder()
            .setContentTemplate(list.build())
            .setMapController(MapController.Builder().setMapActionStrip(zoomStrip(carContext, world, map)).build())
            .build()
    }

    internal fun start(index: Int) {
        val list = routes ?: return
        val route = list.getOrNull(index) ?: return
        val alts = list.filterIndexed { i, _ -> i != index }
        host.startTrip(route, destination, alts)
        map.clearPreview()
        screenManager.popToRoot()
    }

    companion object {
        fun zoomStrip(ctx: CarContext, world: CarWorld, map: CarMapController): ActionStrip = ActionStrip.Builder()
            .addAction(Action.PAN)
            .addAction(CarTemplates.iconAction(ctx, world, R.drawable.ic_car_zoom_in) { map.zoomBy(1.0) })
            .addAction(CarTemplates.iconAction(ctx, world, R.drawable.ic_car_zoom_out) { map.zoomBy(-1.0) })
            .build()
    }
}
