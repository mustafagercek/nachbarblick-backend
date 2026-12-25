package de.nicetoapp.nachbarblickbackend.domain.usecases.refining

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.RefinableAmenity
import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField
import de.nicetoapp.nachbarblickbackend.domain.model.Refinement
import de.nicetoapp.nachbarblickbackend.domain.ports.ColumnMethod
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinablePlaces
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinementStep

/**
 * What happens in which order:
 * 1. [filter] hides entries that are no place of their kind
 * 2. [columns] finds missing values
 * 3. [merge] makes one place of several entries. Needs the values, two schools of different types are not the same,
 *    and passes them on to the entry that stays
 * 4. [corrections] always win
 */
class RefinementPlan(
    private val filter: List<RefinementStep>, private val columns: List<ColumnPlan>,
    merge: List<RefinementStep>, corrections: List<RefinementStep>,
) {
    init {
        require(columns.map { it.kind to it.field }.toSet().size == columns.size) { "A column has two plans" }
    }

    val steps: List<RefinementStep> = filter + columns.flatMap { it.steps } + merge + corrections

    /** Enough to see how good the methods for one column are */
    fun only(kind: AmenityKind, field: RefinedField): List<RefinementStep> {
        val column = requireNotNull(columns.find { it.kind == kind && it.field == field }) {
            "Nothing refines ${field.name.lowercase()} of $kind. There is: ${columns.joinToString { "${it.kind} ${it.field}".lowercase() }}"
        }
        return filter + column.steps
    }
}

/**
 * How to find the value of one column. [methods]: the strongest first, the first one with an answer wins.
 * Those before [WhatTheSourceSays] know better than the source and are asked about all places, those after it only about gaps.
 */
class ColumnPlan(val kind: AmenityKind, val field: RefinedField, methods: List<ColumnMethod>) {
    init {
        require(methods.count { it == WhatTheSourceSays } == 1) { "$kind $field: say where the source comes in the order" }
    }

    // Of several findings the last one counts, so of the methods that overwrite the source the strongest comes last
    val steps: List<RefinementStep> = methods.takeWhile { it != WhatTheSourceSays }.reversed().map { FillColumn(kind, field, it, onlyGaps = false) } +
        methods.dropWhile { it != WhatTheSourceSays }.drop(1).map { FillColumn(kind, field, it, onlyGaps = true) }
}

/** Marks the place of the imported value in the order of a [ColumnPlan] */
object WhatTheSourceSays : ColumnMethod {
    override val name = "source"
    override fun find(places: List<RefinableAmenity>) = emptyList<Refinement>()
}

/** Asks one method about one column */
class FillColumn(private val kind: AmenityKind, private val field: RefinedField, private val method: ColumnMethod, private val onlyGaps: Boolean) : RefinementStep {
    // "school_types_from_name", "school_address_from_name"
    override val name = "$kind $field".lowercase().split(' ').let { (kind, field) -> if (field.startsWith(kind)) field else "${kind}_$field" } + "_${method.name}"
    override val guesses get() = method.guesses

    override fun refine(places: RefinablePlaces) = method.find(places.of(kind).filter { !onlyGaps || !it.knows(field) }).onEach {
        check(it.field == field) { "$name says something about ${it.field}" }
    }
}
