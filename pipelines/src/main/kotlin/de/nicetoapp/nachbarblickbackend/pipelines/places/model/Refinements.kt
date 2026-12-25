package de.nicetoapp.nachbarblickbackend.pipelines.places.model

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.AreaKey
import de.nicetoapp.nachbarblickbackend.domain.model.DoctorSpecialty
import de.nicetoapp.nachbarblickbackend.domain.model.GeoPoint
import de.nicetoapp.nachbarblickbackend.domain.model.SchoolType

/** The stations of the assembly line, in their order. Each has its own interface in Refining.kt and its own folder here */
enum class Stage {
    /** Data integration: which sources deliver this kind? Brings their rows into one form */
    INTAKE,

    /** Data cleaning: which rows are no place of their kind? */
    CLEANING,

    /** Data enrichment: which value is missing, and who knows it best? */
    ENRICHMENT,

    /** Entity resolution, also called deduplication: which rows are the same place? */
    RESOLUTION,

    /** What a person has checked. Always wins */
    CORRECTION,
}

/** LIST: only for fixed words like `primary`, no free text */
enum class ValueType { TEXT, YES_NO, NUMBER, LIST }

/**
 * What a step can say about a place. HIDDEN and DUPLICATE_OF are about the whole row, the others about one column.
 * [allowed]: the only valid values in their order, empty = any.
 *
 * For a new column: add it here and in [details], and let the view in R__refined.sql use the finding, and to the table in R__places.sql. A test checks the view.
 */
enum class RefinedField(val type: ValueType, val allowed: List<String> = emptyList()) {
    HIDDEN(ValueType.YES_NO), DUPLICATE_OF(ValueType.TEXT),
    NAME(ValueType.TEXT), ADDRESS(ValueType.TEXT), WEBSITE(ValueType.TEXT),
    SCHOOL_TYPES(ValueType.LIST, SchoolType.entries.map { it.name.lowercase() }), IS_PRIVATE(ValueType.YES_NO),
    SPECIALTIES(ValueType.LIST, DoctorSpecialty.entries.map { it.name.lowercase() }),
    BEDS(ValueType.NUMBER), EMERGENCY_LEVEL(ValueType.NUMBER, listOf("0", "1", "2", "3")), CHILDREN_EMERGENCY_LEVEL(ValueType.NUMBER, listOf("0", "1", "2", "3"));

    /** The text of a list as PostgreSQL writes it, always in the same order: {primary,realschule} */
    fun list(items: Collection<String>): String {
        val unknown = items - allowed.toSet()
        require(unknown.isEmpty()) { "Unknown ${name.lowercase()}: ${unknown.joinToString()}. There are: ${allowed.joinToString()}" }
        return allowed.filter { it in items }.joinToString(",", "{", "}")
    }

    /** Checks a value written by hand, several with ;. Null = nothing */
    fun parse(text: String): String? = when (type) {
        ValueType.TEXT -> text.ifEmpty { null }
        ValueType.YES_NO -> text.lowercase().toBooleanStrict().toString()
        ValueType.LIST -> list(text.split(';').map { it.trim().lowercase() }.filter { it.isNotEmpty() })
        ValueType.NUMBER -> text.ifEmpty { null }?.let { number ->
            require(number.toIntOrNull()?.let { it >= 0 } == true && (allowed.isEmpty() || number in allowed)) { "$number is no valid ${name.lowercase()}" }
            number.toInt().toString()
        }
    }
}

/** The columns only this kind has and that can be refined. The first one tells the most. Empty = the kind has no table of its own or nothing to refine there */
val AmenityKind.details: List<RefinedField> get() = when (this) {
    AmenityKind.SCHOOL -> listOf(RefinedField.SCHOOL_TYPES, RefinedField.IS_PRIVATE)
    AmenityKind.DOCTOR -> listOf(RefinedField.SPECIALTIES)
    AmenityKind.HOSPITAL -> listOf(RefinedField.BEDS, RefinedField.EMERGENCY_LEVEL, RefinedField.CHILDREN_EMERGENCY_LEVEL)
    else -> emptyList()
}

/** All columns of this kind that can be refined */
val AmenityKind.columns: List<RefinedField> get() =
    (if (personalNames) listOf(RefinedField.ADDRESS) else listOf(RefinedField.NAME, RefinedField.ADDRESS, RefinedField.WEBSITE)) + details

/** A place with everything the earlier steps found out. The raw data never changes. [values]: as text, see [RefinedField] */
data class RefinableAmenity(
    val id: Int,
    val kind: AmenityKind,
    private val values: Map<RefinedField, String>,
    /** Name of the town, because many places have it in their name */
    val municipality: String = "",
    val location: GeoPoint? = null,
) {
    /** Null = unknown */
    operator fun get(field: RefinedField): String? = values[field]?.takeIf { it != "{}" }

    fun items(field: RefinedField): Set<String> = itemsOf(this[field])

    fun with(field: RefinedField, value: String?) = copy(values = if (value == null) values - field else values + (field to value))

    val name get() = this[RefinedField.NAME]
    val address get() = this[RefinedField.ADDRESS]
    val website get() = this[RefinedField.WEBSITE]
}

/** "{primary,realschule}" to its words */
fun itemsOf(list: String?): Set<String> = list.orEmpty().trim('{', '}').split(',').filter { it.isNotEmpty() }.toSet()

/** What to refine. Empty = all [areas], all [kinds]. Everything else keeps its findings */
data class RefineScope(val areas: Set<AreaKey> = emptySet(), val kinds: Set<AmenityKind> = emptySet()) {
    val isAll get() = areas.isEmpty() && kinds.isEmpty()
}

/**
 * One finding about one place. [value]: as text, null = explicitly nothing, e.g. "is no duplicate".
 * [reason]: so that a person understands it. [confidence]: 0 to 1 for steps that guess, null for fixed rules.
 * [evidence]: where it comes from, e.g. a web address
 */
data class Refinement(
    val amenityId: Int,
    val field: RefinedField,
    val value: String?,
    val reason: String,
    val confidence: Double? = null,
    val evidence: String? = null,
) {
    init {
        require(confidence == null || confidence in 0.0..1.0) { "Confidence $confidence is not between 0 and 1" }
    }

    companion object {
        fun hidden(id: Int, reason: String) = Refinement(id, RefinedField.HIDDEN, "true", reason)
        fun duplicate(id: Int, of: Int, reason: String) = Refinement(id, RefinedField.DUPLICATE_OF, of.toString(), reason)
        fun schoolTypes(id: Int, types: Set<SchoolType>, reason: String) =
            Refinement(id, RefinedField.SCHOOL_TYPES, RefinedField.SCHOOL_TYPES.list(types.map { it.name.lowercase() }), reason)
        fun isPrivate(id: Int, value: Boolean, reason: String) = Refinement(id, RefinedField.IS_PRIVATE, value.toString(), reason)
    }
}
