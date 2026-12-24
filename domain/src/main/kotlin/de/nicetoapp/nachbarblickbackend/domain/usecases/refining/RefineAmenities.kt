package de.nicetoapp.nachbarblickbackend.domain.usecases.refining

import de.nicetoapp.nachbarblickbackend.domain.model.AreaKey
import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinementStep
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinementStore

data class StepResult(val step: String, val findings: Map<RefinedField, Int>)

/** Improves the places after an import, one step after the other. Needs no download and can run at any time */
class RefineAmenities(private val steps: List<RefinementStep>, private val store: RefinementStore) {
    init {
        require(steps.map { it.name }.toSet().size == steps.size) { "Two steps have the same name" }
    }

    /** [areas]: only the places there, the others keep their findings. Empty = all */
    fun run(areas: Set<AreaKey> = emptySet()): List<StepResult> = store.rebuild(areas) { places, save ->
        steps.mapIndexed { order, step ->
            val findings = step.refine(places)
            save(step, order, findings)
            StepResult(step.name, findings.groupingBy { it.field }.eachCount())
        }
    }
}
