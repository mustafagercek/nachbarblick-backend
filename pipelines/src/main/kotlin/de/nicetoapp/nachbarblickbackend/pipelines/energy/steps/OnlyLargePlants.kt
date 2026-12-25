package de.nicetoapp.nachbarblickbackend.pipelines.energy.steps

import de.nicetoapp.nachbarblickbackend.pipelines.energy.model.RegisterExtract
import de.nicetoapp.nachbarblickbackend.pipelines.shared.PipelineReport
import de.nicetoapp.nachbarblickbackend.pipelines.shared.PipelineStep
import de.nicetoapp.nachbarblickbackend.pipelines.shared.StepEffect

/** Leaves out plants that are too small for the map. [minMw]: from how many MW on it stays */
class OnlyLargePlants<D>(private val minMw: (D) -> Double) : PipelineStep<RegisterExtract<D>> {
    override val name = "only_large_plants"

    override fun refine(data: RegisterExtract<D>, report: PipelineReport): RegisterExtract<D> {
        val (large, small) = data.plants.partition { it.plant.powerMw >= minMw(it.plant.details) }
        if (small.isNotEmpty()) report.note("${small.size} too small, left out")
        return data.copy(plants = large)
    }

    override fun check(before: RegisterExtract<D>, after: RegisterExtract<D>, effect: StepEffect) = effect.leftOut(before, after, maxPercent = 10.0)
}
