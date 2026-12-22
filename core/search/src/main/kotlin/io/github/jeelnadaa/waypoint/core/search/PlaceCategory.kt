package io.github.jeelnadaa.waypoint.core.search

/**
 * Things people look for by kind rather than by name. [badges] select them in the offline database, [osmTags] ask
 * Photon for them online, [words] recognise them when typed (singular; plurals are understood).
 */
enum class PlaceCategory(val badges: Set<String>, val osmTags: List<String>, val words: Set<String>) {
    FUEL(
        setOf("fuel"), listOf("amenity:fuel"),
        setOf("fuel", "petrol", "petrol pump", "gas", "gas station", "petrol station", "fuel station", "fuel pump", "petrol bunk", "filling station", "cng", "diesel", "cng pump", "cng station", "diesel pump", "gas pump"),
    ),
    FOOD(
        setOf("restaurant", "fast-food"), listOf("amenity:restaurant", "amenity:fast_food"),
        setOf("restaurant", "food", "dinner", "lunch", "khana", "dhaba", "eat", "places to eat", "food place", "eatery", "fast food"),
    ),
    CAFE(setOf("cafe", "bakery"), listOf("amenity:cafe"), setOf("cafe", "coffee", "tea", "chai", "coffee shop", "tea stall", "tea shop", "bakery", "coffee place")),
    ATM(setOf("atm", "bank"), listOf("amenity:atm", "amenity:bank"), setOf("atm", "cash", "bank", "cash machine", "atm machine", "bank atm")),
    PARKING(setOf("parking"), listOf("amenity:parking"), setOf("parking", "car park", "parking lot", "car parking", "parking place", "bike parking")),
    PHARMACY(setOf("pharmacy"), listOf("amenity:pharmacy"), setOf("pharmacy", "pharmacies", "medical", "medical store", "medical shop", "chemist", "medicine", "drug store", "medicine shop")),
    HOSPITAL(setOf("hospital", "doctor"), listOf("amenity:hospital", "amenity:clinic"), setOf("hospital", "clinic", "emergency", "doctor", "nursing home", "health center", "health centre")),
    GROCERY(
        setOf("grocery", "convenience"), listOf("shop:supermarket", "shop:convenience"),
        setOf("grocery", "groceries", "grocery store", "grocery shop", "supermarket", "kirana", "kirana store", "kirana shop", "general store", "provision store"),
    ),
    MALL(setOf("shopping-mall"), listOf("shop:mall"), setOf("mall", "shopping", "shopping mall", "shopping center", "shopping centre")),
    HOTEL(setOf("lodging"), listOf("tourism:hotel", "tourism:guest_house"), setOf("hotel", "stay", "guest house", "lodge", "room", "oyo", "place to stay", "resort", "hostel")),
    TRANSIT(
        setOf("rail-metro", "rail", "bus"), listOf("railway:station", "highway:bus_stop"),
        setOf("metro", "metro station", "bus stop", "bus stand", "bus station", "train station", "railway station", "train", "bus"),
    ),
    CHARGING(
        setOf("charging-station"), listOf("amenity:charging_station"),
        setOf("ev", "ev charging", "charging", "charging station", "ev charger", "ev station", "ev charging station", "electric charging", "car charging", "charging point"),
    ),
    GARAGE(
        setOf("car-repair"), listOf("shop:car_repair", "shop:tyres"),
        setOf("garage", "mechanic", "puncture", "puncture shop", "car service", "car repair", "tyre", "tyre shop", "bike repair", "bike service", "service center", "service centre", "car wash"),
    ),
    PARK(setOf("park", "garden", "playground"), listOf("leisure:park"), setOf("park", "garden", "playground", "bagicha")),
    SIGHTS(
        setOf("attraction", "monument", "museum", "historic", "zoo", "viewpoint"), listOf("tourism:attraction", "tourism:museum"),
        setOf("sight", "tourist place", "attraction", "tourist attraction", "museum", "places to visit", "things to do", "monument", "sightseeing"),
    ),
    TOILET(setOf("toilet"), listOf("amenity:toilets"), setOf("toilet", "washroom", "restroom", "public toilet", "bathroom")),
    WORSHIP(
        setOf("hinduism", "religious-muslim", "sikhism", "religious-christian", "religious-buddhist", "religious-jewish", "place-of-worship"), listOf("amenity:place_of_worship"),
        setOf("temple", "mandir", "place of worship"),
    ),
    POLICE(setOf("police"), listOf("amenity:police"), setOf("police", "police station", "thana", "police chowki")),
    SCHOOL(setOf("school", "college"), listOf("amenity:school", "amenity:college"), setOf("school", "college", "university")),
    CINEMA(setOf("cinema"), listOf("amenity:cinema"), setOf("cinema", "movie", "movie theatre", "movie theater", "theatre", "theater", "multiplex", "cinema hall")),
    GYM(setOf("gym"), listOf("leisure:fitness_centre"), setOf("gym", "fitness", "fitness center", "fitness centre")),
    SALON(setOf("beauty-salon"), listOf("shop:hairdresser", "shop:beauty"), setOf("salon", "saloon", "parlour", "beauty parlour", "barber", "barber shop", "haircut", "spa", "hair salon")),
    POST(setOf("post"), listOf("amenity:post_office"), setOf("post office", "post", "courier"));

    companion object {
        private val AFTER = Regex(" (near ?by|near ?me|around ?me|close by|close to me|around here|near here|here|open now)$")
        private val BEFORE = Regex("^(find|show me|show|search for|search|nearest|closest|nearby|near by|best|good|any|all|the|a|an|where is|i need) ")
        private val WHERE = Regex("^(.+?) (?:in|near|at|around|close to|next to|nearby|by) (.+)$")

        /** "Petrol pumps near me" -> [FUEL]; null when it is a name. */
        fun fromQuery(query: String): PlaceCategory? = named(bare(query))

        /**
         * "atm in adajan" -> [ATM] and "adajan"; "fuel station" -> [FUEL] and null. [certain] is false for "atm adajan",
         * which only means that when Adajan is an area: "bank of baroda" and "park avenue" are names.
         */
        fun parse(query: String): Asked? {
            val q = bare(query)
            named(q)?.let { return Asked(it, null, certain = true) }
            WHERE.matchEntire(q)?.let { m -> named(m.groupValues[1])?.let { return Asked(it, m.groupValues[2], certain = true) } }
            val words = q.split(' ')
            for (n in minOf(3, words.size - 1) downTo 1) {
                named(words.take(n).joinToString(" "))?.let { return Asked(it, words.drop(n).joinToString(" "), certain = false) }
                named(words.takeLast(n).joinToString(" "))?.let { return Asked(it, words.dropLast(n).joinToString(" "), certain = false) }
            }
            return null
        }

        private fun bare(query: String): String {
            var q = PlacesDb.normalize(query)
            while (true) {
                val next = BEFORE.replace(AFTER.replace(q, ""), "").trim()
                if (next == q || next.isEmpty()) return q
                q = next
            }
        }

        private fun named(q: String): PlaceCategory? = entries.firstOrNull { q in it.words || (q.endsWith("s") && (q.dropLast(1) in it.words || q.dropLast(2) in it.words)) }
    }
}

data class Asked(val category: PlaceCategory, val area: String?, val certain: Boolean)
