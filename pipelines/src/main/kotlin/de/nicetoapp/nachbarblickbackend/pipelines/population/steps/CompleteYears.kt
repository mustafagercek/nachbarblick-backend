package de.nicetoapp.nachbarblickbackend.pipelines.population.steps

import de.nicetoapp.nachbarblickbackend.pipelines.population.database.PopulationStore
import de.nicetoapp.nachbarblickbackend.pipelines.population.model.PopulationYear
import de.nicetoapp.nachbarblickbackend.pipelines.shared.PipelineCheck
import de.nicetoapp.nachbarblickbackend.pipelines.shared.SuspiciousImport

/** Stops if there are no years, or if one has clearly fewer municipalities than there are today. In former times there were more, never fewer */
class CompleteYears(private val store: PopulationStore) : PipelineCheck<List<PopulationYear>> {
    override fun check(data: List<PopulationYear>) {
        val today = store.municipalityKeys().size
        if (data.isEmpty()) throw SuspiciousImport("The source has no years")
        data.find { it.totals.size < today * MIN_SHARE }?.let {
            throw SuspiciousImport("${it.date.year}: only ${it.totals.size} municipalities, today there are $today")
        }
    }

    private companion object {
        const val MIN_SHARE = 0.98
    }
}
