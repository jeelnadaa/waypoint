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
    "hinduism", "religious-muslim", "sikhism", "religious-christian", "religious-buddhist", "religious-jewish", "place-of-worship" -> WpIcons.Temple
    "police" -> WpIcons.Shield
    "gym" -> WpIcons.Dumbbell
    "beauty-salon" -> WpIcons.Scissors
    "cinema" -> WpIcons.Film
    "post" -> WpIcons.Mail
    "museum", "attraction", "monument", "historic", "theatre", "art-gallery", "stadium", "zoo", "viewpoint", "amusement-park" -> WpIcons.Camera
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
    PlaceCategory.WORSHIP -> R.string.cat_worship
    PlaceCategory.POLICE -> R.string.cat_police
    PlaceCategory.SCHOOL -> R.string.cat_school
    PlaceCategory.CINEMA -> R.string.cat_cinema
    PlaceCategory.GYM -> R.string.cat_gym
    PlaceCategory.SALON -> R.string.cat_salon
    PlaceCategory.POST -> R.string.cat_post
}

fun PlaceCategory.icon(): ImageVector = if (this == PlaceCategory.GARAGE) WpIcons.Wrench else placeIcon(badges.first())
