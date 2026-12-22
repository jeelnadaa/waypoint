package io.github.jeelnadaa.waypoint.car

import androidx.car.app.CarContext
import androidx.car.app.model.Row
import io.github.jeelnadaa.waypoint.core.model.Place
import io.github.jeelnadaa.waypoint.core.model.SavedPlace
import io.github.jeelnadaa.waypoint.core.model.SavedPlaceKind

/** The owner's saved places (named by the world: Waypoints, Hideouts...). Tapping one previews the route. */
class CarSavedScreen(carContext: CarContext, host: CarHost, map: CarMapController) : CarListScreen(carContext, host, map) {
    override val title: String get() = host.world.value.lexicon.other("saved_places")
    override fun emptyText(): String = carContext.getString(R.string.car_no_saved)

    override fun rows(): List<Row> {
        val lex = host.world.value.lexicon
        return host.saved.value.sortedWith(compareBy<SavedPlace> { it.kind.ordinal }.thenBy { it.name.lowercase() }).map { s ->
            val name = when (s.kind) {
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
            row(name, if (s.kind == SavedPlaceKind.CUSTOM) s.address else s.name, icon, opens = true) {
                screenManager.push(CarRoutePreviewScreen(carContext, host, map, Place(s.id, name, s.point, s.address)))
            }
        }
    }
}
