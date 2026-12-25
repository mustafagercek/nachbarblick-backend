package de.nicetoapp.nachbarblickbackend.pipelines.energy

import de.nicetoapp.nachbarblickbackend.pipelines.shared.PipelineReport
import de.nicetoapp.nachbarblickbackend.pipelines.shared.PipelineStep

/** Leaves out plants that are too small for the map. [minMw]: from how many MW on it stays */
class OnlyLargePlants<D>(private val minMw: (D) -> Double) : PipelineStep<RegisterExtract<D>> {
    override val name = "only_large_plants"

    override fun refine(data: RegisterExtract<D>, report: PipelineReport) =
        data.copy(plants = data.plants.filter { it.plant.powerMw >= minMw(it.plant.details) })
}
