package de.nicetoapp.nachbarblickbackend.pipelines.places.database

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityDetails
import de.nicetoapp.nachbarblickbackend.domain.model.ChargingDetails
import de.nicetoapp.nachbarblickbackend.domain.model.DoctorDetails
import de.nicetoapp.nachbarblickbackend.domain.model.HospitalDetails
import de.nicetoapp.nachbarblickbackend.domain.model.SchoolDetails

/** In the schema intake, and finished in public. [columns]: name and type, without amenity_id */
internal enum class DetailsTable(vararg val columns: Pair<String, String>) {
    CHARGING_STATIONS("max_power_kw" to "float8", "charging_points" to "integer", "plug_types" to "text[]", "operating_since" to "date"),
    SCHOOLS("school_types" to "text[]", "is_private" to "boolean"),
    DOCTORS("specialties" to "text[]"),
    HOSPITALS("beds" to "integer", "emergency_level" to "integer", "children_emergency_level" to "integer", "departments" to "text[]"),
}

internal val AmenityDetails.table
    get() = when (this) {
        is ChargingDetails -> DetailsTable.CHARGING_STATIONS
        is SchoolDetails -> DetailsTable.SCHOOLS
        is DoctorDetails -> DetailsTable.DOCTORS
        is HospitalDetails -> DetailsTable.HOSPITALS
    }

/** In the order of [DetailsTable.columns] */
internal val AmenityDetails.values: List<Any?>
    get() = when (this) {
        is ChargingDetails -> listOf(maxPowerKw, points, names(plugs), operatingSince)
        is SchoolDetails -> listOf(names(types), isPrivate)
        is DoctorDetails -> listOf(names(specialties))
        is HospitalDetails -> listOf(beds, emergencyLevel, childrenEmergencyLevel, textArray(departments.sorted()))
    }

private fun names(values: Set<Enum<*>>) = textArray(values.sortedBy { it.ordinal }.map { it.name.lowercase() })

internal fun textArray(values: List<String>) =
    values.joinToString(",", "{", "}") { "\"${it.replace("\\", "\\\\").replace("\"", "\\\"")}\"" }
