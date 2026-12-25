package de.nicetoapp.nachbarblickbackend.domain.model

import java.time.LocalDate

/**
 * All kinds of places, the same for every source. Each source has its own parser that translates into these.
 *
 * For a new one: add it here and in the parser of the source, then run `scripts/raw/reimport.sh amenities`.
 * [personalNames]: the name is usually the name of a person, so we never keep it.
 */
enum class AmenityKind(val personalNames: Boolean = false) {
    // Shopping
    SUPERMARKET, BAKERY, BUTCHER, DRUGSTORE, DIY_STORE,

    // Children
    CHILDCARE, SCHOOL, PLAYGROUND,

    // Health
    DOCTOR(personalNames = true), DENTIST(personalNames = true), PHARMACY, HOSPITAL,
    PHYSIOTHERAPIST(personalNames = true), VETERINARIAN(personalNames = true), SENIOR_HOME,

    // Leisure
    RESTAURANT, CAFE, PARK, GYM, LIBRARY, SWIMMING_POOL, SPORTS_FACILITY,

    // Everyday
    PETROL_STATION, CHARGING_STATION, BANK, ATM, POST_OFFICE, PARCEL_LOCKER, RECYCLING_CENTRE,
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
    /** What only this kind has. Null for most */
    val details: AmenityDetails? = null,
    /** Its outline, null if the source only has a point */
    val area: Shape? = null,
    /** Null if unknown or if [AmenityKind.personalNames], because the address often has the name in it */
    val website: String? = null,
) {
    init {
        require(name == null || !kind.personalNames) { "$kind must not have a name" }
        require(website == null || !kind.personalNames) { "$kind must not have a website" }
    }
}

/**
 * One entry as the source delivers it. [values]: its fields and values under the names of the source, nothing is interpreted.
 * Personal data we never want must already be out.
 */
class RawRecord(
    /** Must stay the same with every import. If the source has no id: build one from name and address */
    val externalId: String,
    val values: Map<String, String>,
    val location: GeoPoint?,
    val area: Shape? = null,
    val lastEdited: LocalDate? = null,
)

class RawExtract(val dataDate: LocalDate?, val records: List<RawRecord>, val withoutPosition: Int = 0)
