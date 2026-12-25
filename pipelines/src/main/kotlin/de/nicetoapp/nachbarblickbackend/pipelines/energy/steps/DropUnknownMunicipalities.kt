package de.nicetoapp.nachbarblickbackend.pipelines.energy.steps

import de.nicetoapp.nachbarblickbackend.pipelines.areas.database.AreaDistances
import de.nicetoapp.nachbarblickbackend.pipelines.energy.model.RegisterExtract
import de.nicetoapp.nachbarblickbackend.pipelines.shared.PipelineReport
import de.nicetoapp.nachbarblickbackend.pipelines.shared.PipelineStep
import de.nicetoapp.nachbarblickbackend.pipelines.shared.StepEffect

/** Leaves out plants in municipalities we do not have, and that [MoveToTodaysMunicipality] could not move. Every project needs one that we have */
class DropUnknownMunicipalities<D>(private val distances: AreaDistances) : PipelineStep<RegisterExtract<D>> {
    override val name = "drop_unknown_municipalities"

    override fun refine(data: RegisterExtract<D>, report: PipelineReport): RegisterExtract<D> {
        val known = distances.knownMunicipalities(data.plants.map { it.plant.municipality }.toSet())
        val (keep, drop) = data.plants.partition { it.plant.municipality in known }
        drop.forEach { report.issue(it.plant.externalId, "Unknown municipality ${it.plant.municipality.value}, left out") }
        return data.copy(plants = keep)
    }

    override fun check(before: RegisterExtract<D>, after: RegisterExtract<D>, effect: StepEffect) = effect.leftOut(before, after, maxPercent = 0.1)
}
