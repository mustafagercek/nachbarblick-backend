package de.nicetoapp.nachbarblickbackend.domain.usecases.imports

import de.nicetoapp.nachbarblickbackend.domain.model.ImportResult
import de.nicetoapp.nachbarblickbackend.domain.model.PopulationCount
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.domain.model.SuspiciousImport
import de.nicetoapp.nachbarblickbackend.domain.ports.Importer
import de.nicetoapp.nachbarblickbackend.domain.ports.PopulationSource
import de.nicetoapp.nachbarblickbackend.domain.ports.PopulationStore

/** Residents per municipality and year. Municipalities that no longer exist are left out */
class ImportPopulation(
    override val source: Source,
    private val populationSource: PopulationSource,
    private val store: PopulationStore,
) : Importer {
    override val name = "population"

    override fun run(fresh: Boolean): ImportResult {
        val today = store.municipalityKeys()
        if (today.isEmpty()) throw SuspiciousImport("No municipalities yet, import areas first")
        val years = populationSource.years()
        if (years.isEmpty()) throw SuspiciousImport("The source lists no years")

        val gone = mutableSetOf<String>()
        val counts = years.flatMap { year ->
            val fetched = populationSource.fetch(year)
            if (fetched.totals.size < today.size * MIN_SHARE) {
                throw SuspiciousImport("$year: only ${fetched.totals.size} municipalities, today there are ${today.size}")
            }
            fetched.totals.mapNotNull { (key, total) ->
                if (key !in today) gone += key.value
                if (key in today && total != null) PopulationCount(key, fetched.date, total) else null
            }
        }
        val result = store.save(counts, source, fresh)
        return result.copy(notes = result.notes + "${gone.size} former municipalities left out")
    }

    private companion object {
        const val MIN_SHARE = 0.98
    }
}
