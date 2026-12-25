package de.nicetoapp.nachbarblickbackend.domain.model

/** A place with everything the earlier steps found out. The raw data never changes */
data class RefinableAmenity(
    val id: Int,
    val kind: AmenityKind,
    val name: String?,
    val address: String?,
    val schoolTypes: Set<SchoolType> = emptySet(),
    val isPrivate: Boolean? = null,
    /** Name of the town, because many places have it in their name */
    val municipality: String = "",
    val website: String? = null,
)

/** What to refine. Empty = all [areas], all [kinds]. Everything else keeps its findings */
data class RefineScope(val areas: Set<AreaKey> = emptySet(), val kinds: Set<AmenityKind> = emptySet()) {
    val isAll get() = areas.isEmpty() && kinds.isEmpty()
}

/** What a step can say about a place */
enum class RefinedField { HIDDEN, DUPLICATE_OF, NAME, ADDRESS, WEBSITE, SCHOOL_TYPES, IS_PRIVATE }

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
            Refinement(id, RefinedField.SCHOOL_TYPES, types.sorted().joinToString(",", "{", "}") { it.name.lowercase() }, reason)
        fun isPrivate(id: Int, value: Boolean, reason: String) = Refinement(id, RefinedField.IS_PRIVATE, value.toString(), reason)
    }
}
