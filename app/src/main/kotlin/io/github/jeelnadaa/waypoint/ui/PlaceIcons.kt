package io.github.jeelnadaa.waypoint.ui

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import io.github.jeelnadaa.waypoint.R
import io.github.jeelnadaa.waypoint.core.designsystem.WpIcons
import io.github.jeelnadaa.waypoint.core.search.PlaceCategory

/** The list icon for a map badge name (tools/themegen/categories.py). */
fun placeIcon(badge: String): ImageVector = when (badge) {
    "restaurant", "fast-food" -> WpIcons.Food
    "cafe", "bakery", "ice-cream", "bar" -> WpIcons.Cup
    "fuel" -> WpIcons.Fuel
    "charging-station" -> WpIcons.Plug
    "parking" -> WpIcons.Parking
    "car", "car-repair", "taxi" -> WpIcons.Car
    "bank", "atm" -> WpIcons.Cash
    "hospital", "doctor", "dentist", "veterinary" -> WpIcons.Medical
    "pharmacy" -> WpIcons.Pill
    "lodging" -> WpIcons.Bed
    "rail", "rail-metro", "bus", "ferry", "airport", "entrance" -> WpIcons.Train
    "grocery", "convenience" -> WpIcons.Cart
    "shop", "shopping-mall", "clothing-store", "jewelry-store", "mobile-phone", "furniture", "hardware", "optician", "florist", "gift" -> WpIcons.Bag
    "school", "college", "library" -> WpIcons.Book
    "park", "garden", "playground", "golf", "pitch", "campsite", "beach" -> WpIcons.Tree
    "museum", "attraction", "monument", "historic", "theatre", "cinema", "art-gallery", "stadium", "zoo", "viewpoint", "amusement-park" -> WpIcons.Camera
    "toilet" -> WpIcons.Toilet
    "city", "town", "village", "locality", "junction" -> WpIcons.Map
    "building" -> WpIcons.Home
    "road" -> WpIcons.Route
    "briefcase", "industry", "suitcase" -> WpIcons.Work
    else -> WpIcons.Pin
}

@StringRes
fun PlaceCategory.label(): Int = when (this) {
    PlaceCategory.FUEL -> R.string.cat_fuel
    PlaceCategory.FOOD -> R.string.cat_food
    PlaceCategory.CAFE -> R.string.cat_cafe
    PlaceCategory.ATM -> R.string.cat_atm
    PlaceCategory.PARKING -> R.string.cat_parking
    PlaceCategory.PHARMACY -> R.string.cat_pharmacy
    PlaceCategory.HOSPITAL -> R.string.cat_hospital
    PlaceCategory.GROCERY -> R.string.cat_grocery
    PlaceCategory.MALL -> R.string.cat_mall
    PlaceCategory.HOTEL -> R.string.cat_hotel
    PlaceCategory.TRANSIT -> R.string.cat_transit
    PlaceCategory.CHARGING -> R.string.cat_charging
    PlaceCategory.GARAGE -> R.string.cat_garage
    PlaceCategory.PARK -> R.string.cat_park
    PlaceCategory.SIGHTS -> R.string.cat_sights
    PlaceCategory.TOILET -> R.string.cat_toilet
}

fun PlaceCategory.icon(): ImageVector = if (this == PlaceCategory.GARAGE) WpIcons.Wrench else placeIcon(badges.first())
