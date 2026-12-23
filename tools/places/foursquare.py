"""Foursquare's kinds of places in the words of Overture (SPEC.md §7.3).

Foursquare's open release has about a million Indian places the other sources lack, but most were last looked at before
2018. What stands for decades (temples, schools, hospitals, stations) is taken from any year, a shop only when it was
seen since [FRESH].
"""
from __future__ import annotations

import re

FRESH = "2018"

# The first match wins. (what the category path contains, Overture category or None = leave out, stands for decades)
RULES = [(re.compile(p, re.I), c, lasting) for p, c, lasting in (
    # No places at all, parts of one, or things the map itself knows better.
    (r"Transportation > (?:Road|Train|Platform|Boat|Moving)|Structure$|> Plane|Airport (?:Gate|Terminal|Lounge|Food|Service)|States and Municipalities|Bus Line|Other Great Outdoors|\(private\)|Home$|College (?:Classroom|Lab|Cafeteria|"
     r"Residence|Admin|Academic|Auditorium|Quad|Bookstore|Engineer\w*|Science|Arts|History|Math|Technology|Communications|Theater)|Student Center|Meeting Room|Campaign Office|^Event|Field$|Farm$|Bathing Area|Intersection", None, False),
    (r"Apartment or Condo", "apartment", True),
    (r"Housing Development|Residential Building", "housing_or_property_service", True),
    (r"Hindu Temple|Spiritual Center > Temple", "hindu_place_of_worship", True), (r"Mosque", "muslim_place_of_worship", True), (r"Church|Cathedral", "christian_place_of_worship", True),
    (r"Sikh", "sikh_place_of_worship", True), (r"Buddhist|Monastery", "buddhist_place_of_worship", True), (r"Spiritual Center", "place_of_worship", True),
    (r"Hospital", "hospital", True), (r"Dentist", "dental_clinic", False), (r"Eyecare|Optometrist", "vision_or_eye_care_clinic", False), (r"Pharmacy|Drugstore", "pharmacy_and_drug_store", False), (r"^Health and Medicine", "health_care", False),
    (r"High School", "high_school", True), (r"Primary and Secondary|Elementary", "elementary_school", True), (r"Preschool|Nursery|Child Care|Daycare", "preschool", False), (r"College and University|Medical School|Law School", "college_university", True),
    (r"Education", "place_of_learning", False), (r"Library", "library", True),
    (r"Fuel Station", "gas_station", True), (r"Electric Vehicle", "electric_vehicle_charging_station", False), (r"Airport", "airport", True), (r"Rail Station|Metro Station|Light Rail", "train_station", True), (r"Bus (?:Station|Stop)", "public_transit_facility_or_service", True),
    (r"Parking", "parking", False), (r"Taxi|Rental Car", "taxi_or_ride_share_service", False), (r"Hotel$", "hotel", False), (r"Resort", "resort", False), (r"Bed and Breakfast", "bed_and_breakfast", False), (r"Lodging", "lodging", False),
    (r"ATM", "atm", False), (r"Bank$|Credit Union", "bank_or_credit_union", False),
    (r"Police", "police_station", True), (r"Fire Station", "fire_station", True), (r"Post Office", "post_office", True), (r"Embassy|Consulate", "embassy", True), (r"Government Building|Courthouse|City Hall", "government_office", True),
    (r"Movie Theater", "movie_theater", False), (r"Museum", "museum", True), (r"Art Gallery", "art_gallery", False), (r"Performing Arts|Theater", "performing_arts_venue", False), (r"Night ?Club", "dance_club", False), (r"Stadium", "stadium_arena", True),
    (r"Amusement Park|Water Park|Theme Park", "amusement_park", False), (r"Zoo", "zoo", True), (r"Playground|> Park|Garden", "park", True), (r"Monument|Memorial", "monument", True), (r"Historic", "historic_site", True),
    (r"Gym", "gym", False), (r"^Sports and Recreation", "sport_or_fitness_facility", False),
    (r"Bakery|Sweet Shop|Dessert|Ice Cream", "bakery", False), (r"Cafe|Café|Coffee|Tea House", "cafe", False), (r"Juice", "smoothie_juice_bar", False), (r"Bar(?:$| >)|Pub|Brewery", "bar", False),
    (r"Fast Food|Snack|Burger|Pizz|Fried Chicken|Sandwich|Food Court|Food Truck", "fast_food_restaurant", False), (r"^Dining and Drinking", "restaurant", False),
    (r"Shopping Mall", "shopping_mall", True), (r"Department Store", "department_store", False), (r"Grocery|Supermarket|Food and Beverage Retail", "food_and_beverage_store", False), (r"Convenience", "convenience_store", False),
    (r"Car Dealership", "auto_dealer", False), (r"Motorcycle Dealer|Automotive Retail", "vehicle_dealer", False), (r"Mobile Phone|Electronics", "electronics_store", False), (r"Fashion|Boutique|Textile", "fashion_and_apparel_store", False),
    (r"Hardware|Furniture|Construction Supplies|Home Appliance", "hardware_home_and_garden_store", False), (r"Bookstore|Stationery", "books_music_and_video_store", False), (r"Sporting Goods", "sporting_goods_store", False), (r"Toy", "toys_and_games_store", False),
    (r"Gift|Flower", "flowers_and_gifts_store", False), (r"Pet", "animal_and_pet_store", False), (r"Cosmetics", "personal_care_and_beauty_store", False), (r"^Retail", "shopping", False),
    (r"Automotive", "automotive_service", False), (r"Health and Beauty|Spa$|Salon", "personal_or_beauty_service", False), (r"Laundry", "laundry_service", False), (r"Travel Agency|Tour", "travel_service", False),
    (r"Wedding Hall|Event Space|Convention|Auditorium", "event_venue", False), (r"Factory|Manufacturer", "manufacturer", True),
    (r"Lake|Beach|Mountain|Waterfall|Scenic|Island|River|Dam|Cave|Hill|Fountain", "geographic_entities", True),
    (r"^(?:Business|Community|Arts|Travel)", "services_and_business", False),
)]


def leaf(label: str | None) -> str:
    """"Indian Restaurant" of "[Dining and Drinking > Restaurant > Indian Restaurant, Retail]"."""
    return path(label).split(" > ")[-1]


def path(label: str | None) -> str:
    first = re.split(r"['\"]?,\s*['\"]?(?=(?:Arts|Business|Community|Dining|Event|Health|Landmarks|Retail|Sports|Travel)\b)", (label or "").strip("[]'\" "))[0]
    return first.replace("\\'", "'").strip("'\" ")


def category(label: str | None, seen: str | None) -> str | None:
    """The Overture category of a place with this category path last looked at on [seen], or None to leave it out."""
    p = path(label)
    for rule, name, lasting in RULES:
        if p and rule.search(p):
            return name if name and (lasting or (seen or "") >= FRESH) else None
    return None
