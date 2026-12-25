package de.nicetoapp.nachbarblickbackend.domain.usecases.refining

import de.nicetoapp.nachbarblickbackend.domain.model.RefineScope
import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinementStore
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.measurement.TableResult

/**
 * Measures each step like [RefineAmenities], but changes nothing: what it adds, and how often it is right.
 *
 * For some places the source states a value itself, e.g. the type of a school. Each step gets to see these places without it, and its
 * answer is compared. The source can be wrong too, and these places may be easier than the others. So this replaces no check by hand.
 */
class CheckSteps(private val plan: RefinementPlan, private val store: RefinementStore) {
    /** [only]: just the methods for this column, then [scope] has one kind */
    fun run(scope: RefineScope = RefineScope(), only: RefinedField? = null, listener: RefiningListener = RefiningListener.NONE): List<TableResult> =
        runLines(plan, scope, only, listener) { store.tryOut(scope, it) }
}
