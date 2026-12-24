package de.nicetoapp.nachbarblickbackend.domain.model

import java.time.LocalDate

/** What only one kind of place has. Each has its own table, linked to the place */
sealed interface AmenityDetails

/** All units at one location together. [maxPowerKw]: strongest single plug. [points]: cars that can charge at the same time */
data class ChargingDetails(val maxPowerKw: Double, val points: Int, val plugs: Set<PlugType>, val operatingSince: LocalDate?) :
    AmenityDetails

enum class PlugType { TYPE_2, CCS, CHADEMO, SCHUKO, TYPE_1, CEE, MCS }

/** [types]: empty = unknown, one school can have several. [isPrivate]: null = unknown */
data class SchoolDetails(val types: Set<SchoolType>, val isPrivate: Boolean?) : AmenityDetails

/** The German names where there is no English word. HAUPTSCHULE includes the Werkrealschule */
enum class SchoolType { PRIMARY, HAUPTSCHULE, REALSCHULE, GEMEINSCHAFTSSCHULE, GYMNASIUM, WALDORF, SPECIAL_NEEDS, VOCATIONAL }

/** [specialties]: empty = unknown */
data class DoctorDetails(val specialties: Set<DoctorSpecialty>) : AmenityDetails

/** GENERAL = Hausarzt */
enum class DoctorSpecialty {
    GENERAL, INTERNAL, PAEDIATRICS, GYNAECOLOGY, OPHTHALMOLOGY, ORTHOPAEDICS, DERMATOLOGY, OTOLARYNGOLOGY,
    PSYCHIATRY, CHILD_PSYCHIATRY, PSYCHOTHERAPY, NEUROLOGY, UROLOGY, CARDIOLOGY, GASTROENTEROLOGY, PULMONOLOGY,
    NEPHROLOGY, ONCOLOGY, RHEUMATOLOGY, DIABETOLOGY, ENDOCRINOLOGY, ALLERGOLOGY, RADIOLOGY, SURGERY, PLASTIC_SURGERY,
    ANAESTHETICS,
}

/**
 * [emergencyLevel]: 0 = no emergency care, 1 = basic, 2 = extended, 3 = comprehensive, null = unknown.
 * [childrenEmergencyLevel]: the same for children. [departments]: German names
 */
data class HospitalDetails(
    val beds: Int?,
    val emergencyLevel: Int?,
    val childrenEmergencyLevel: Int?,
    val departments: Set<String>,
) : AmenityDetails
