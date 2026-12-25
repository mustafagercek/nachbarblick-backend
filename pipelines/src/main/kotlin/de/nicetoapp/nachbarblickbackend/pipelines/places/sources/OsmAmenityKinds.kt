package de.nicetoapp.nachbarblickbackend.pipelines.places.sources

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityDetails
import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind.*

/**
 * How OpenStreetMap names our kinds of places. A kind without a line here is not imported from it.
 * Which tags there are: https://wiki.openstreetmap.org/wiki/Map_features
 */
internal val OSM_AMENITY_KINDS = listOf(
    // Shopping
    OsmAmenityKind(SUPERMARKET, "shop" to "supermarket"),
    OsmAmenityKind(BAKERY, "shop" to "bakery"),
    OsmAmenityKind(BUTCHER, "shop" to "butcher"),
    OsmAmenityKind(DRUGSTORE, "shop" to "chemist"),
    OsmAmenityKind(DIY_STORE, "shop" to "doityourself"),
    // Children
    OsmAmenityKind(CHILDCARE, "amenity" to "kindergarten", "amenity" to "childcare"),
    OsmAmenityKind(SCHOOL, "amenity" to "school", details = ::schoolDetails),
    OsmAmenityKind(PLAYGROUND, "leisure" to "playground", publicOnly = true),
    // Health
    OsmAmenityKind(DOCTOR, "amenity" to "doctors", "healthcare" to "doctor", details = ::doctorDetails),
    OsmAmenityKind(DENTIST, "amenity" to "dentist", "healthcare" to "dentist"),
    OsmAmenityKind(PHARMACY, "amenity" to "pharmacy", "healthcare" to "pharmacy"),
    OsmAmenityKind(PHYSIOTHERAPIST, "healthcare" to "physiotherapist", "amenity" to "physiotherapist"),
    OsmAmenityKind(VETERINARIAN, "amenity" to "veterinary"),
    // Nursing homes and assisted living. Other social facilities, e.g. for refugees, have the same tags
    OsmAmenityKind(
        SENIOR_HOME, "amenity" to "nursing_home", "social_facility" to "nursing_home",
        "social_facility" to "assisted_living", "social_facility" to "group_home",
        condition = {
            it["amenity"] == "nursing_home" || it["social_facility"] == "nursing_home" || "senior" in it["social_facility:for"].orEmpty()
        },
    ),
    // HOSPITAL comes from HospitalSource, which knows beds, emergency care and departments
    // Leisure
    OsmAmenityKind(RESTAURANT, "amenity" to "restaurant"),
    OsmAmenityKind(CAFE, "amenity" to "cafe"),
    OsmAmenityKind(PARK, "leisure" to "park", publicOnly = true),
    OsmAmenityKind(GYM, "leisure" to "fitness_centre"),
    OsmAmenityKind(LIBRARY, "amenity" to "library"),
    // Not leisure=swimming_pool: these are private pools and the single basins of a public one
    OsmAmenityKind(
        SWIMMING_POOL, "leisure" to "water_park", "amenity" to "public_bath", "leisure" to "sports_centre",
        condition = { notPrivate(it) && (it["leisure"] != "sports_centre" || it.isForSwimming()) },
    ),
    // Not leisure=pitch: that would be every single football pitch and table tennis table
    OsmAmenityKind(
        SPORTS_FACILITY, "leisure" to "sports_centre", "leisure" to "sports_hall", "leisure" to "stadium",
        condition = { notPrivate(it) && !it.isForSwimming() },
    ),
    // Everyday
    OsmAmenityKind(PETROL_STATION, "amenity" to "fuel"),
    // CHARGING_STATION comes from ChargingStationSource. The official register has almost twice as many
    OsmAmenityKind(BANK, "amenity" to "bank"),
    OsmAmenityKind(ATM, "amenity" to "atm", "atm" to "yes"), // on its own or in a bank
    OsmAmenityKind(POST_OFFICE, "amenity" to "post_office"),
    OsmAmenityKind(PARCEL_LOCKER, "amenity" to "parcel_locker"),
    // Without the condition: every glass container
    OsmAmenityKind(RECYCLING_CENTRE, "amenity" to "recycling", condition = { notPrivate(it) && it["recycling_type"] == "centre" }),
)

/** Unlike publicOnly it keeps "customers": who pays may go in */
private fun notPrivate(place: Map<String, String>) = place["access"] !in setOf("private", "no")

private fun Map<String, String>.isForSwimming() = "swimming" in this["sport"].orEmpty()

/**
 * [tags]: one of them is enough, [condition] must be true as well.
 * [publicOnly]: leave out places marked as private or only for customers
 */
internal class OsmAmenityKind(
    val kind: AmenityKind,
    vararg val tags: Pair<String, String>,
    private val publicOnly: Boolean = false,
    private val condition: (Map<String, String>) -> Boolean = { true },
    val details: (Map<String, String>) -> AmenityDetails? = { null },
) {
    fun matches(place: Map<String, String>) =
        tags.any { (key, value) -> value in place[key].orEmpty().split(";").map(String::trim) } &&
            place["disused"] != "yes" && place["abandoned"] != "yes" &&
            !(publicOnly && place["access"] in NOT_PUBLIC) && condition(place)

    private companion object {
        val NOT_PUBLIC = setOf("private", "customers", "permit", "no")
    }
}
