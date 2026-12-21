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

/** Type-to-search (the car's keyboard only works parked; the host handles that). Results open a route preview or add a stop. */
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
        val here = host.player.value?.point
        val units = host.units.value
        return ItemList.Builder().setNoItemsMessage(if (results == null) "" else carContext.getString(R.string.car_no_results)).apply {
            results.orEmpty().take(6).forEach { p ->
                val detail = listOfNotNull(
                    here?.let { Format.distance(Geo.distance(it, p.point), units) },
                    p.subtitle.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
                addItem(
                    Row.Builder().setTitle(p.name).apply { if (detail.isNotEmpty()) addText(detail) }
                        .setOnClickListener {
                            if (forStop) {
                                host.addStop(p)
                                screenManager.popToRoot()
                            } else {
                                screenManager.push(CarRoutePreviewScreen(carContext, host, map, p))
                            }
                        }
                        .build(),
                )
            }
        }.build()
    }

    internal fun search(text: String, debounceMs: Long) {
        job?.cancel()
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
