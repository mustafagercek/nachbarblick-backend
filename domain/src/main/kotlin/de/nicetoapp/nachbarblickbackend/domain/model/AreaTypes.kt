package de.nicetoapp.nachbarblickbackend.domain.model

enum class DistrictType { RURAL, URBAN }

enum class MunicipalityType {
    TOWN,
    MUNICIPALITY,

    /** Belongs to no municipality, mostly forest. German: gemeindefreies Gebiet */
    UNINCORPORATED,
}

enum class DistrictStatus { ACTIVE, PLANNED, NONE }
