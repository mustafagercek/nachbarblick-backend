package de.nicetoapp.nachbarblickbackend.pipelines.places.assembly

import de.nicetoapp.nachbarblickbackend.pipelines.places.measurement.TableResult
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefineScope

/** Improves the places after an import, one kind after the other as the [plan] says. Needs no download and can run at any time */
class RefineAmenities(private val plan: RefinementPlan, private val store: RefinementStore) {
    /** Each step is also checked. A warning stops nothing, it is for a person */
    fun run(scope: RefineScope = RefineScope(), listener: RefiningListener = RefiningListener.NONE): List<TableResult> =
        runLines(plan, scope, null, listener) { store.rebuild(scope, it) }
}
