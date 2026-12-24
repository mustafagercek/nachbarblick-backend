package de.nicetoapp.nachbarblickbackend.domain.model

import java.time.LocalDate

/**
 * All kinds of places, the same for every source. Each source has its own parser that translates into these.
 *
 * For a new one: add it here and in the parser of the source, then run `scripts/reimport.sh amenities`.
 * [personalNames]: the name is usually the name of a person, so we never keep it.
 */
enum class AmenityKind(val personalNames: Boolean = false) {
    // Shopping
    SUPERMARKET, BAKERY, BUTCHER, DRUGSTORE,

    // Children
    CHILDCARE, SCHOOL, PLAYGROUND,

    // Health
    DOCTOR(personalNames = true), DENTIST(personalNames = true), PHARMACY, HOSPITAL,

    // Leisure
    RESTAURANT, CAFE, PARK, GYM, LIBRARY,

    // Everyday
    PETROL_STATION, CHARGING_STATION, BANK, POST_OFFICE, PARCEL_LOCKER,
}

/** A place near a home, e.g. a bakery or a school. One place can be several: bakery and cafe */
data class Amenity(
    /** Must stay the same with every import. If the source has no id: build one from name and address */
    val externalId: String,
    val kind: AmenityKind,
    /** Null if unknown or if [AmenityKind.personalNames] */
    val name: String?,
    /** Street and house number, often unknown */
    val address: String?,
    val location: GeoPoint,
    /** An old date does not mean that it is wrong */
    val lastEdited: LocalDate?,
) {
    init {
        require(name == null || !kind.personalNames) { "$kind must not have a name" }
    }
}

/** [state]: the only state in it, null = all of Germany */
class AmenityExtract(
    val dataDate: LocalDate?,
    val state: StateKey?,
    val amenities: List<Amenity>,
    val withoutPosition: Int,
)
