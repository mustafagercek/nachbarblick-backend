package de.nicetoapp.nachbarblickbackend.domain.usecases.refining

import de.nicetoapp.nachbarblickbackend.domain.model.RefineScope
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinementStep
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinementStore

/**
 * Measures each step like [RefineAmenities], but changes nothing: what it adds, and how often it is right.
 *
 * For some schools the source states the type itself. Each step gets to see these schools without it, and its answer is compared.
 * The source can be wrong too, and these schools may be easier than the others. So this replaces no check by hand.
 */
class CheckSteps(private val steps: List<RefinementStep>, private val store: RefinementStore) {
    /** [started] and [done]: called for each step right away, because all together take a while */
    fun run(scope: RefineScope = RefineScope(), started: (String) -> Unit = {}, done: (StepCheck) -> Unit = {}): List<StepCheck> =
        store.tryOut(scope) { places, save -> refineAndCheck(steps, places, save, started, done) }
}
