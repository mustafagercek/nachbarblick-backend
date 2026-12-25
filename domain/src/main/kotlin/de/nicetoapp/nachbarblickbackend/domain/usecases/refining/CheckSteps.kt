package de.nicetoapp.nachbarblickbackend.domain.usecases.refining

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.RefineScope
import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinementStore
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.measurement.StepCheck
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.measurement.TableResult

/**
 * Measures each step like [RefineAmenities], but changes nothing: what it adds, and how often it is right.
 *
 * For some places the source states a value itself, e.g. the type of a school. Each step gets to see these places without it, and its
 * answer is compared. The source can be wrong too, and these places may be easier than the others. So this replaces no check by hand.
 */
class CheckSteps(private val plan: RefinementPlan, private val store: RefinementStore) {
    /**
     * [only]: just the methods for this column, then [scope] has one kind.
     * [started] and [done]: called for each step right away, because all together take a while
     */
    fun run(scope: RefineScope = RefineScope(), only: RefinedField? = null, started: (AmenityKind, String) -> Unit = { _, _ -> }, done: (StepCheck) -> Unit = {}): List<TableResult> {
        val steps = plan.kinds(scope).associateWith { plan.steps(it, only) }
        return store.tryOut(scope) { run -> steps.map { (kind, steps) -> refineAndCheck(steps, kind, run, { started(kind, it) }, done) } }
    }
}
