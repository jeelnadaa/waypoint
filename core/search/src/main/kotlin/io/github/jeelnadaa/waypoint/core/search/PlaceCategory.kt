package io.github.jeelnadaa.waypoint.core.search

/**
 * Things people look for by kind rather than by name. [badges] select them in the offline database, [osmTags] ask
 * Photon for them online, [words] recognise them when typed.
 */
enum class PlaceCategory(val badges: Set<String>, val osmTags: List<String>, val words: Set<String>) {
    FUEL(setOf("fuel"), listOf("amenity:fuel"), setOf("fuel", "petrol", "petrol pump", "gas", "gas station", "petrol station", "cng", "diesel", "cng pump")),
    FOOD(setOf("restaurant", "fast-food"), listOf("amenity:restaurant", "amenity:fast_food"), setOf("restaurant", "restaurants", "food", "dinner", "lunch", "khana", "dhaba")),
    CAFE(setOf("cafe", "bakery"), listOf("amenity:cafe"), setOf("cafe", "cafes", "coffee", "tea", "chai", "coffee shop")),
    ATM(setOf("atm", "bank"), listOf("amenity:atm", "amenity:bank"), setOf("atm", "atms", "cash", "bank")),
    PARKING(setOf("parking"), listOf("amenity:parking"), setOf("parking", "car park")),
    PHARMACY(setOf("pharmacy"), listOf("amenity:pharmacy"), setOf("pharmacy", "medical", "medical store", "chemist", "medicine")),
    HOSPITAL(setOf("hospital", "doctor"), listOf("amenity:hospital", "amenity:clinic"), setOf("hospital", "hospitals", "clinic", "emergency", "doctor")),
    GROCERY(setOf("grocery", "convenience"), listOf("shop:supermarket", "shop:convenience"), setOf("grocery", "groceries", "supermarket", "kirana", "general store")),
    MALL(setOf("shopping-mall"), listOf("shop:mall"), setOf("mall", "malls", "shopping", "shopping mall")),
    HOTEL(setOf("lodging"), listOf("tourism:hotel", "tourism:guest_house"), setOf("hotel", "hotels", "stay", "guest house", "lodge")),
    TRANSIT(setOf("rail-metro", "rail", "bus"), listOf("railway:station", "highway:bus_stop"), setOf("metro", "metro station", "bus stop", "train station", "railway station")),
    CHARGING(setOf("charging-station"), listOf("amenity:charging_station"), setOf("ev", "ev charging", "charging", "charging station", "ev charger")),
    GARAGE(setOf("car-repair"), listOf("shop:car_repair", "shop:tyres"), setOf("garage", "mechanic", "puncture", "car service", "car repair", "tyre")),
    PARK(setOf("park", "garden", "playground"), listOf("leisure:park"), setOf("park", "parks", "garden")),
    SIGHTS(
        setOf("attraction", "monument", "museum", "historic", "zoo", "viewpoint"), listOf("tourism:attraction", "tourism:museum"),
        setOf("sights", "tourist places", "attractions", "museum", "places to visit"),
    ),
    TOILET(setOf("toilet"), listOf("amenity:toilets"), setOf("toilet", "toilets", "washroom", "restroom"));

    companion object {
        private val NEAR_ME = Regex(" (near ?by|near ?me|around me|close by)$")

        /** "Petrol pump near me" -> [FUEL]; null when it is a name. */
        fun fromQuery(query: String): PlaceCategory? {
            val q = NEAR_ME.replace(PlacesDb.normalize(query), "").trim()
            return entries.firstOrNull { q in it.words }
        }
    }
}
