package de.nicetoapp.nachbarblickbackend.domain.usecases.refining

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.RefinableAmenity
import de.nicetoapp.nachbarblickbackend.domain.model.RefineScope
import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField
import de.nicetoapp.nachbarblickbackend.domain.model.Refinement
import de.nicetoapp.nachbarblickbackend.domain.model.columns
import de.nicetoapp.nachbarblickbackend.domain.ports.ColumnMethod
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinablePlaces
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinementStep

/** How to refine every kind of place, one [TablePlan] each. [corrections] come last for all of them and always win */
class RefinementPlan(private val tables: List<TablePlan>, private val corrections: List<RefinementStep>) {
    init {
        require(tables.map { it.kind }.toSet().size == tables.size) { "A kind has two plans" }
        for (kind in tables.map { it.kind }) {
            val names = steps(kind).map { it.name }
            require(names.toSet().size == names.size) { "$kind has two steps with the same name" }
        }
    }

    fun kinds(scope: RefineScope): List<AmenityKind> = tables.map { it.kind }.filter { scope.kinds.isEmpty() || it in scope.kinds }

    /** [only]: just what it takes to see how good the methods for this column are */
    fun steps(kind: AmenityKind, only: RefinedField? = null): List<RefinementStep> {
        val table = tables.first { it.kind == kind }
        if (only == null) return table.filter + table.columns.flatMap { it.steps(kind) } + table.merge + corrections
        val column = requireNotNull(table.columns.find { it.field == only }) {
            "Nothing refines ${only.name.lowercase()} of ${kind.name.lowercase()}. There is: ${table.columns.joinToString { it.field.name.lowercase() }.ifEmpty { "nothing" }}"
        }
        return table.filter + column.steps(kind)
    }
}

/**
 * What happens to one kind of place, in this order. Every part can be empty:
 * 1. [filter] hides rows that are no place of their kind
 * 2. [columns] finds missing values
 * 3. [merge] makes one row of several. Needs the values, two schools of different types are not the same,
 *    and passes them on to the row that stays
 */
class TablePlan(
    val kind: AmenityKind, val filter: List<RefinementStep> = emptyList(), val columns: List<ColumnPlan> = emptyList(), val merge: List<RefinementStep> = emptyList(),
) {
    init {
        require(columns.map { it.field }.toSet().size == columns.size) { "A column of $kind has two plans" }
        for (column in columns) require(column.field in kind.columns) { "$kind has no column ${column.field}" }
    }
}

/**
 * How to find the value of one column. [methods]: the strongest first, the first one with an answer wins.
 * Those before [WhatTheSourceSays] know better than the source and are asked about all places, those after it only about gaps.
 */
class ColumnPlan(val field: RefinedField, private vararg val methods: ColumnMethod) {
    init {
        require(methods.count { it == WhatTheSourceSays } == 1) { "$field: say where the source comes in the order" }
    }

    // Of several findings the last one counts, so of the methods that overwrite the source the strongest comes last
    fun steps(kind: AmenityKind): List<RefinementStep> = methods.takeWhile { it != WhatTheSourceSays }.reversed().map { FillColumn(kind, field, it, onlyGaps = false) } +
        methods.dropWhile { it != WhatTheSourceSays }.drop(1).map { FillColumn(kind, field, it, onlyGaps = true) }
}

/** Marks the place of the imported value in the order of a [ColumnPlan] */
object WhatTheSourceSays : ColumnMethod {
    override val name = "source"
    override fun find(places: List<RefinableAmenity>) = emptyList<Refinement>()
}

/** Asks one method about one column */
internal class FillColumn(private val kind: AmenityKind, val field: RefinedField, val method: ColumnMethod, private val onlyGaps: Boolean) : RefinementStep {
    override val name = "${field.name.lowercase()}_${method.name}"
    override val guesses get() = method.guesses

    override fun refine(places: RefinablePlaces) = method.find(places.all().filter { !onlyGaps || it[field] == null }).onEach {
        check(it.field == field) { "$name of $kind says something about ${it.field}" }
    }
}
