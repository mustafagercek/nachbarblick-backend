package de.nicetoapp.nachbarblickbackend.domain.usecases.refining

import de.nicetoapp.nachbarblickbackend.domain.model.RefineScope
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinementStore
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.measurement.TableResult

/** Improves the places after an import, one kind after the other as the [plan] says. Needs no download and can run at any time */
class RefineAmenities(private val plan: RefinementPlan, private val store: RefinementStore) {
    /** Each step is also checked. A warning stops nothing, it is for a person. [done]: called after each kind */
    fun run(scope: RefineScope = RefineScope(), done: (TableResult) -> Unit = {}): List<TableResult> = store.rebuild(scope) { run ->
        plan.kinds(scope).map { kind -> refineAndCheck(plan.steps(kind), kind, run).also(done) }
    }
}
