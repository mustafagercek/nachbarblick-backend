package de.nicetoapp.nachbarblickbackend.domain.usecases.refining

import de.nicetoapp.nachbarblickbackend.domain.model.AreaKey
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinementStep
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinementStore

/** Improves the places after an import, one step after the other. Needs no download and can run at any time */
class RefineAmenities(private val steps: List<RefinementStep>, private val store: RefinementStore) {
    init {
        require(steps.map { it.name }.toSet().size == steps.size) { "Two steps have the same name" }
    }

    /**
     * [areas]: only the places there, the others keep their findings. Empty = all.
     * Each step is also checked. A warning stops nothing, it is for a person. [done]: called after each step
     */
    fun run(areas: Set<AreaKey> = emptySet(), done: (StepCheck) -> Unit = {}): List<StepCheck> =
        store.rebuild(areas) { places, save -> refineAndCheck(steps, places, save, {}, done) }
}
