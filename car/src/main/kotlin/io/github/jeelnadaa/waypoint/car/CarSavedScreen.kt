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
import io.github.jeelnadaa.waypoint.core.model.Place
import io.github.jeelnadaa.waypoint.core.model.SavedPlace
import io.github.jeelnadaa.waypoint.core.model.SavedPlaceKind

/** The owner's saved places (named by the world: Waypoints, Hideouts...). Tapping one previews the route. */
class CarSavedScreen(carContext: CarContext, private val host: CarHost, private val map: CarMapController) : Screen(carContext) {

    override fun onGetTemplate(): Template {
        val lex = host.world.value.lexicon
        val saved = host.saved.value.sortedWith(compareBy<SavedPlace> { it.kind.ordinal }.thenBy { it.name.lowercase() })
        val items = ItemList.Builder().setNoItemsMessage(carContext.getString(R.string.car_no_saved)).apply {
            saved.take(12).forEach { s ->
                val title = when (s.kind) {
                    SavedPlaceKind.HOME -> lex.one("home")
                    SavedPlaceKind.WORK -> lex.one("work")
                    SavedPlaceKind.PARKED -> carContext.getString(R.string.car_parked)
                    SavedPlaceKind.CUSTOM -> s.name
                }
                val icon = when (s.kind) {
                    SavedPlaceKind.HOME -> R.drawable.ic_car_home
                    SavedPlaceKind.WORK -> R.drawable.ic_car_work
                    SavedPlaceKind.CUSTOM, SavedPlaceKind.PARKED -> R.drawable.ic_car_place
                }
                addItem(
                    Row.Builder().setTitle(title).setImage(CarTemplates.icon(carContext, icon)).apply {
                        val detail = if (s.kind == SavedPlaceKind.CUSTOM) s.address else s.name
                        if (detail.isNotBlank()) addText(detail)
                    }.setOnClickListener {
                        screenManager.push(CarRoutePreviewScreen(carContext, host, map, Place(s.id, title, s.point, s.address)))
                    }.build(),
                )
            }
        }.build()
        val list = ListTemplate.Builder()
            .setHeader(Header.Builder().setTitle(lex.other("saved_places")).setStartHeaderAction(Action.BACK).build())
            .setSingleList(items)
            .build()
        return MapWithContentTemplate.Builder()
            .setContentTemplate(list)
            .setMapController(MapController.Builder().setMapActionStrip(CarRoutePreviewScreen.zoomStrip(carContext, map)).build())
            .build()
    }
}
