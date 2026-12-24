package io.github.jeelnadaa.waypoint.car

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ItemList
import androidx.car.app.model.Row
import androidx.car.app.model.SearchTemplate
import androidx.car.app.model.Template
import androidx.lifecycle.lifecycleScope
import io.github.jeelnadaa.waypoint.core.model.Format
import io.github.jeelnadaa.waypoint.core.model.Place
import io.github.jeelnadaa.waypoint.core.model.Geo
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Type-to-search. The car blocks its keyboard while driving, so before anything is typed there are one-tap searches
 * (fuel, food, parking...) and the last places. Results open a route preview or add a stop.
 */
class CarSearchScreen(
    carContext: CarContext,
    private val host: CarHost,
    private val map: CarMapController,
    private val forStop: Boolean = false,
    private val initialQuery: String? = null,
) : Screen(carContext) {
    private var results: List<Place>? = null
    private var loading = false
    private var job: Job? = null
    private var page = 0

    init {
        initialQuery?.takeIf { it.isNotBlank() }?.let { search(it, debounceMs = 0) }
    }

    override fun onGetTemplate(): Template {
        val lex = host.world.value.lexicon
        return SearchTemplate.Builder(object : SearchTemplate.SearchCallback {
            override fun onSearchTextChanged(searchText: String) = search(searchText, debounceMs = 450)
            override fun onSearchSubmitted(searchText: String) = search(searchText, debounceMs = 0)
        })
            .setHeaderAction(Action.BACK)
            .setSearchHint(if (forStop) lex.one("stop") else lex.one("search_hint"))
            .setInitialSearchText(initialQuery.orEmpty())
            .setShowKeyboardByDefault(initialQuery.isNullOrBlank())
            .apply { if (loading) setLoading(true) else setItemList(list()) }
            .build()
    }

    private fun list(): ItemList {
        val found = results
        val rows = if (found == null) suggestions() else found.map { p -> { placeRow(p) } }
        return ItemList.Builder().setNoItemsMessage(if (found == null) "" else carContext.getString(R.string.car_no_results)).apply {
            CarTemplates.page(carContext, rows, page, more = { page = it; invalidate() }) { it() }.forEach(::addItem)
        }.build()
    }

    /** The first page mixes both: what is searched for most on the road, and where the car went lately. */
    private fun suggestions(): List<() -> Row> {
        val quick = host.quickSearches.map { q ->
            {
                Row.Builder().setTitle(q.label).setImage(CarIcons.panel(carContext, host.world.value, R.drawable.ic_car_search)).setBrowsable(true).setOnClickListener {
                    screenManager.push(CarSearchScreen(carContext, host, map, forStop, initialQuery = q.query))
                }.build()
            }
        }
        val recent = host.recents.value.map { p -> { placeRow(p, R.drawable.ic_car_recent) } }
        return quick.take(3) + recent.take(2) + quick.drop(3) + recent.drop(2).take(8)
    }

    private fun placeRow(p: Place, icon: Int? = null): Row {
        val here = host.player.value?.point
        val detail = listOfNotNull(
            here?.let { Format.distance(Geo.distance(it, p.point), host.units.value) },
            p.subtitle.takeIf { it.isNotBlank() },
        ).joinToString(" · ")
        return Row.Builder().setTitle(p.name).apply {
            if (detail.isNotEmpty()) addText(detail)
            icon?.let { setImage(CarIcons.panel(carContext, host.world.value, it)) }
        }.setOnClickListener {
            if (forStop) {
                host.addStop(p) { why -> CarTemplates.toast(carContext, carContext.getString(R.string.car_trip_problem, why)) }
                screenManager.popToRoot()
            } else {
                screenManager.push(CarRoutePreviewScreen(carContext, host, map, p))
            }
        }.build()
    }

    internal fun search(text: String, debounceMs: Long) {
        job?.cancel()
        page = 0
        val q = text.trim()
        if (q.length < 2) {
            results = null
            loading = false
            invalidate()
            return
        }
        job = lifecycleScope.launch {
            delay(debounceMs)
            loading = true
            invalidate()
            results = runCatching { host.search(q, host.player.value?.point) }.getOrDefault(emptyList())
            loading = false
            invalidate()
        }
    }
}
