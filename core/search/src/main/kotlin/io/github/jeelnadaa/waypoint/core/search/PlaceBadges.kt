package io.github.jeelnadaa.waypoint.core.search

/** OpenStreetMap kinds -> map badge names, for places that come from the tiles or from online search. */
object PlaceBadges {
    private val table: Map<String, String> = buildMap {
        fun badge(name: String, vararg kinds: String) = kinds.forEach { put(it, name) }
        badge("rail", "station", "halt")
        badge("rail-metro", "subway", "light_rail", "monorail")
        badge("airport", "aerodrome")
        badge("bus", "bus_stop", "bus_station", "bus")
        badge("ferry", "ferry_terminal")
        badge("entrance", "subway_entrance")
        badge("hospital", "hospital")
        badge("doctor", "clinic", "doctors", "doctor")
        badge("monument", "monument", "memorial", "castle", "fort")
        badge("historic", "archaeological_site", "ruins", "tomb")
        badge("stadium", "stadium")
        badge("amusement-park", "theme_park", "water_park")
        badge("art-gallery", "gallery", "art_gallery")
        badge("garden", "garden", "nature_reserve")
        badge("swimming", "swimming_pool")
        badge("pitch", "pitch", "sports_centre")
        badge("campsite", "camp_site")
        badge("college", "college", "university")
        badge("school", "school", "kindergarten")
        badge("place-of-worship", "place_of_worship", "temple", "mosque", "church")
        badge("shopping-mall", "mall", "department_store")
        badge("grocery", "supermarket", "greengrocer")
        badge("convenience", "convenience", "general", "kiosk")
        badge("clothing-store", "clothes", "shoes", "clothing_store")
        badge("jewelry-store", "jewelry", "watches")
        badge("mobile-phone", "mobile_phone", "electronics", "computer")
        badge("hardware", "doityourself", "hardware", "paint")
        badge("shop", "shop", "marketplace")
        badge("fast-food", "fast_food", "food_court")
        badge("bakery", "bakery", "confectionery")
        badge("ice-cream", "ice_cream")
        badge("bar", "bar", "pub", "beer")
        badge("lodging", "hotel", "guest_house", "hostel", "motel", "lodging")
        badge("charging-station", "charging_station")
        badge("car-repair", "car_repair", "tyres")
        badge("car", "car", "car_rental", "car_parts", "motorcycle")
        badge("fire-station", "fire_station")
        badge("post", "post_office", "post")
        badge("town-hall", "townhall", "town_hall", "courthouse", "government")
        badge("embassy", "embassy", "diplomatic")
        badge("toilet", "toilets")
        badge("drinking-water", "drinking_water")
        badge("beauty-salon", "beauty", "hairdresser")
        badge("gym", "fitness_centre")
        badge("suitcase", "travel_agency")
        badge("industry", "industrial")
        badge("briefcase", "office", "company")
        badge("city", "city")
        badge("town", "town")
        badge("village", "village", "hamlet")
        badge("locality", "suburb", "neighbourhood", "quarter", "locality", "district", "state")
        badge("road", "residential", "primary", "secondary", "tertiary", "trunk", "motorway", "unclassified", "living_street", "service")
        listOf(
            "fuel", "parking", "restaurant", "cafe", "pharmacy", "dentist", "veterinary", "attraction", "museum", "theatre", "cinema", "zoo",
            "viewpoint", "park", "playground", "beach", "library", "furniture", "optician", "florist", "gift", "bank", "atm", "police",
            "cemetery", "laundry", "taxi",
        ).forEach { put(it, it) }
    }

    /** [kind] as in the data ("fast_food") or as shown ("Fast food"); empty when there is no badge for it. */
    fun of(kind: String): String = table[kind.trim().lowercase().replace(' ', '_')].orEmpty()
}
