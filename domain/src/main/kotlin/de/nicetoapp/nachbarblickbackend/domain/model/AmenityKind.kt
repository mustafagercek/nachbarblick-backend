package de.nicetoapp.nachbarblickbackend.domain.model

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
