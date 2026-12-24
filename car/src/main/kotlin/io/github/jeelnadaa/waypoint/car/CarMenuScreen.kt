package io.github.jeelnadaa.waypoint.car

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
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
import io.github.jeelnadaa.waypoint.core.model.RoadLine
import io.github.jeelnadaa.waypoint.core.model.RouteStop
import io.github.jeelnadaa.waypoint.core.nav.RouteAlternatives
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** A list beside the map: saved places, the trip menu and everything it opens look like this. */
abstract class CarListScreen(carContext: CarContext, protected val host: CarHost, protected val map: CarMapController) : Screen(carContext) {
    protected abstract val title: String
    /** Null while they are being fetched. */
    protected abstract fun rows(): List<Row>?
    private var page = 0

    override fun onGetTemplate(): Template {
        val list = ListTemplate.Builder().setHeader(Header.Builder().setTitle(title).setStartHeaderAction(Action.BACK).build())
        val rows = rows()
        if (rows == null) {
            list.setLoading(true)
        } else {
            list.setSingleList(
                ItemList.Builder().setNoItemsMessage(emptyText()).apply {
                    CarTemplates.page(carContext, rows, page, more = { page = it; invalidate() }) { it }.forEach(::addItem)
                }.build(),
            )
        }
        return MapWithContentTemplate.Builder()
            .setContentTemplate(list.build())
            .setMapController(MapController.Builder().setMapActionStrip(CarRoutePreviewScreen.zoomStrip(carContext, host.world.value, map)).build())
            .build()
    }

    protected open fun emptyText(): String = carContext.getString(R.string.car_nothing_to_choose)

    /** [opens]: the row leads to another list (the car draws an arrow), instead of doing something at once. */
    protected fun row(title: String, text: String? = null, icon: Int? = null, opens: Boolean = false, onClick: () -> Unit): Row =
        Row.Builder().setTitle(title).apply {
            if (!text.isNullOrBlank()) addText(text)
            icon?.let { setImage(CarIcons.panel(carContext, host.world.value, it)) }
        }.setBrowsable(opens).setOnClickListener(onClick).build()
}

/** What the phone's trip menu has: stops ahead, other ways, world, voice, day and night, traffic and satellite. */
class CarMenuScreen(carContext: CarContext, host: CarHost, map: CarMapController) : CarListScreen(carContext, host, map) {
    private var world: String? = null
    private var voice: String? = null
    override val title: String = carContext.getString(R.string.car_menu)

    init {
        lifecycleScope.launch {
            world = host.worlds().firstOrNull { it.inUse }?.name
            voice = host.voices().firstOrNull { it.inUse }?.name
            invalidate()
        }
        lifecycleScope.launch { host.layers.drop(1).collect { invalidate() } }
    }

    override fun rows(): List<Row> = buildList {
        val trip = host.trip.value?.takeIf { !it.arrived }
        if (trip != null && trip.stops.size > 1) {
            add(row(carContext.getString(R.string.car_stops_ahead), trip.stops.joinToString(", ") { stopName(it) }, R.drawable.ic_car_place, opens = true) {
                screenManager.push(CarStopsScreen(carContext, host, map))
            })
        }
        if (trip != null && trip.alternatives.isNotEmpty()) {
            add(row(carContext.getString(R.string.car_other_ways), trip.alternativeDeltas.joinToString(", ") { RouteAlternatives.deltaLabel(it) }, R.drawable.ic_car_ways, opens = true) {
                screenManager.push(CarWaysScreen(carContext, host, map))
            })
        }
        add(row(carContext.getString(R.string.car_world), world, R.drawable.ic_car_world, opens = true) {
            screenManager.push(CarChoiceScreen(carContext, host, map, carContext.getString(R.string.car_world), host::worlds) { host.chooseWorld(it.id) })
        })
        add(row(carContext.getString(R.string.car_voice), voice, R.drawable.ic_car_volume, opens = true) {
            screenManager.push(CarChoiceScreen(carContext, host, map, carContext.getString(R.string.car_voice), host::voices) { host.chooseVoice(it.id) })
        })
        add(row(carContext.getString(R.string.car_map), carContext.getString(label(host.appearance.value)), R.drawable.ic_car_day, opens = true) {
            screenManager.push(
                CarChoiceScreen(carContext, host, map, carContext.getString(R.string.car_map), {
                    CarAppearance.entries.map { CarChoice(it.name, carContext.getString(label(it)), it == host.appearance.value) }
                }) { host.setAppearance(CarAppearance.valueOf(it.id)) },
            )
        })
        host.layers.value?.let { l ->
            add(layer(R.string.car_traffic, R.drawable.ic_car_traffic, l.traffic) { host.setTraffic(!l.traffic) })
            add(layer(R.string.car_satellite, R.drawable.ic_car_satellite, l.satellite) { host.setSatellite(!l.satellite) })
        }
    }

    /** A tap switches it, and the map beside the list shows it at once. */
    private fun layer(name: Int, icon: Int, on: Boolean, switch: suspend () -> Unit) =
        row(carContext.getString(name), carContext.getString(if (on) R.string.car_on else R.string.car_off), icon) { lifecycleScope.launch { switch() } }

    private fun stopName(s: RouteStop) = s.name.ifBlank { host.world.value.lexicon.one("stop") }

    private fun label(a: CarAppearance) = when (a) {
        CarAppearance.AUTO -> R.string.car_map_auto
        CarAppearance.DAY -> R.string.car_map_day
        CarAppearance.NIGHT -> R.string.car_map_night
    }
}

/** One of several, the one in use first. Choosing goes straight back to the map, where it can be seen or heard. */
class CarChoiceScreen(
    carContext: CarContext,
    host: CarHost,
    map: CarMapController,
    override val title: String,
    private val load: suspend () -> List<CarChoice>,
    private val choose: suspend (CarChoice) -> Unit,
) : CarListScreen(carContext, host, map) {
    private var choices: List<CarChoice>? = null

    init {
        lifecycleScope.launch {
            choices = load().sortedByDescending { it.inUse }
            invalidate()
        }
    }

    override fun rows(): List<Row>? = choices?.map { c ->
        row(c.name, if (c.inUse) carContext.getString(R.string.car_in_use) else null) {
            lifecycleScope.launch {
                if (!c.inUse) choose(c)
                screenManager.popToRoot()
            }
        }
    }
}

/** The stops still ahead, in order; a tap opens what can be done with one. */
class CarStopsScreen(carContext: CarContext, host: CarHost, map: CarMapController) : CarListScreen(carContext, host, map) {
    override val title: String = carContext.getString(R.string.car_stops_ahead)

    init {
        // A stop was reached, or changed on the phone.
        lifecycleScope.launch { host.trip.map { it?.stops }.distinctUntilChanged().drop(1).collect { invalidate() } }
    }

    override fun rows(): List<Row> {
        val trip = host.trip.value ?: return emptyList()
        val lex = host.world.value.lexicon
        return trip.stops.mapIndexed { i, s ->
            val last = i == trip.stops.lastIndex
            val away = when {
                last -> trip.guidance?.distanceRemaining
                i == 0 -> trip.guidance?.nextStopDistanceRemaining
                else -> null
            }
            val name = s.name.ifBlank { lex.one(if (last) "destination" else "stop") }
            row(name, away?.let { Format.distance(it, host.units.value) }, if (last) R.drawable.ic_mnv_arrive else R.drawable.ic_car_place, opens = true) {
                screenManager.push(CarStopScreen(carContext, host, map, s, name))
            }
        }
    }
}

/** One stop: go there next, or leave it out. */
class CarStopScreen(
    carContext: CarContext,
    host: CarHost,
    map: CarMapController,
    private val stop: RouteStop,
    override val title: String,
) : CarListScreen(carContext, host, map) {

    override fun rows(): List<Row> = buildList {
        val stops = host.trip.value?.stops.orEmpty()
        if (stop !in stops || stops.size < 2) return@buildList
        if (stops.first() != stop) add(row(carContext.getString(R.string.car_go_first), icon = R.drawable.ic_car_up) { host.goFirstTo(stop, ::problem); screenManager.popToRoot() })
        add(row(carContext.getString(R.string.car_remove_stop), icon = R.drawable.ic_car_remove) { host.removeStop(stop, ::problem); screenManager.popToRoot() })
    }

    private fun problem(why: String) = CarTemplates.toast(carContext, carContext.getString(R.string.car_trip_problem, why))
}

/** Every way to get there, all of them on the map, with time and distance; a tap takes one. */
class CarWaysScreen(carContext: CarContext, host: CarHost, map: CarMapController) : CarListScreen(carContext, host, map) {
    override val title: String = carContext.getString(R.string.car_other_ways)

    init {
        lifecycleScope.launch {
            host.trip.map { t -> t?.alternativeDeltas?.map { RouteAlternatives.deltaLabel(it) } }.distinctUntilChanged().drop(1).collect { invalidate() }
        }
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) = map.hideWays()
        })
        host.trip.value?.let { t ->
            val here = host.player.value?.point
            map.showWays((listOf(t.route) + t.alternatives).filter { it.points.size >= 2 }.flatMap { r ->
                if (here == null) r.points else RoadLine(r.points).let { it.slice(it.match(here).progress.distanceAlong, it.length) }
            })
        }
    }

    override fun rows(): List<Row> {
        val trip = host.trip.value ?: return emptyList()
        fun way(seconds: Double, meters: Double, text: String, inUse: Boolean, onClick: () -> Unit) = Row.Builder()
            .setTitle(carContext.getString(R.string.car_route_summary, Format.duration(seconds), Format.distance(meters, host.units.value)))
            .addText(text).setImage(CarIcons.way(carContext, host.world.value, inUse)).setOnClickListener(onClick).build()
        val left = trip.guidance?.secondsRemaining ?: trip.route.durationSeconds
        val now = way(left, trip.guidance?.distanceRemaining ?: trip.route.distanceMeters, carContext.getString(R.string.car_in_use), inUse = true) { screenManager.popToRoot() }
        return listOf(now) + trip.alternatives.mapIndexed { i, route ->
            val delta = trip.alternativeDeltas.getOrNull(i) ?: (route.durationSeconds - left)
            val via = route.viaStreets.firstOrNull()?.let { carContext.getString(R.string.car_via, it) }
            val cost = RouteAlternatives.deltaLabel(delta)
            way((left + delta).coerceAtLeast(60.0), route.distanceMeters, if (via == null) cost else carContext.getString(R.string.car_way, cost, via), inUse = false) {
                // The lists may have changed since the row was drawn: this way, not this number.
                val at = host.trip.value?.alternatives?.indexOf(route) ?: -1
                if (at >= 0) host.switchRoute(at + 1)
                screenManager.popToRoot()
            }
        }
    }
}
