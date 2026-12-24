package de.nicetoapp.nachbarblickbackend.adapters.sources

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
    // Children
    OsmAmenityKind(CHILDCARE, "amenity" to "kindergarten", "amenity" to "childcare"),
    OsmAmenityKind(SCHOOL, "amenity" to "school"),
    OsmAmenityKind(PLAYGROUND, "leisure" to "playground", publicOnly = true),
    // Health
    OsmAmenityKind(DOCTOR, "amenity" to "doctors", "healthcare" to "doctor"),
    OsmAmenityKind(DENTIST, "amenity" to "dentist", "healthcare" to "dentist"),
    OsmAmenityKind(PHARMACY, "amenity" to "pharmacy", "healthcare" to "pharmacy"),
    OsmAmenityKind(HOSPITAL, "amenity" to "hospital", "healthcare" to "hospital"),
    // Leisure
    OsmAmenityKind(RESTAURANT, "amenity" to "restaurant"),
    OsmAmenityKind(CAFE, "amenity" to "cafe"),
    OsmAmenityKind(PARK, "leisure" to "park", publicOnly = true),
    OsmAmenityKind(GYM, "leisure" to "fitness_centre"),
    OsmAmenityKind(LIBRARY, "amenity" to "library"),
    // Everyday
    OsmAmenityKind(PETROL_STATION, "amenity" to "fuel"),
    OsmAmenityKind(CHARGING_STATION, "amenity" to "charging_station", publicOnly = true),
    OsmAmenityKind(BANK, "amenity" to "bank"),
    OsmAmenityKind(POST_OFFICE, "amenity" to "post_office"),
    OsmAmenityKind(PARCEL_LOCKER, "amenity" to "parcel_locker"),
)

/**
 * [tags]: one of them is enough.
 * [publicOnly]: leave out places marked as private or only for customers
 */
internal class OsmAmenityKind(
    val kind: AmenityKind,
    vararg val tags: Pair<String, String>,
    private val publicOnly: Boolean = false,
) {
    fun matches(place: Map<String, String>) =
        tags.any { (key, value) -> value in place[key].orEmpty().split(";").map(String::trim) } &&
            place["disused"] != "yes" && place["abandoned"] != "yes" &&
            !(publicOnly && place["access"] in NOT_PUBLIC)

    private companion object {
        val NOT_PUBLIC = setOf("private", "customers", "permit", "no")
    }
}
