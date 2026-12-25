package de.nicetoapp.nachbarblickbackend.pipelines.energy.steps

import de.nicetoapp.nachbarblickbackend.pipelines.energy.database.EnergyProjectStore
import de.nicetoapp.nachbarblickbackend.pipelines.energy.model.EnergyProject
import de.nicetoapp.nachbarblickbackend.pipelines.shared.PipelineCheck
import de.nicetoapp.nachbarblickbackend.pipelines.shared.SuspiciousImport

/** Stops if there are no projects, or fewer than half of those we have */
class EnoughProjects<D>(private val store: EnergyProjectStore<D>) : PipelineCheck<List<EnergyProject<D>>> {
    override fun check(data: List<EnergyProject<D>>) {
        val known = store.count()
        if (data.isEmpty() || data.size < known * MIN_SHARE) throw SuspiciousImport("Only ${data.size} projects, we have $known")
    }

    private companion object {
        const val MIN_SHARE = 0.5
    }
}
