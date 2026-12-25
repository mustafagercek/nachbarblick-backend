package de.nicetoapp.nachbarblickbackend.pipelines.population.model

import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityKey
import java.time.LocalDate

data class PopulationCount(val municipality: MunicipalityKey, val date: LocalDate, val total: Int)

/** All municipalities of one year. A total is null where the source does not know it */
data class PopulationYear(val date: LocalDate, val totals: Map<MunicipalityKey, Int?>) {
    val residents: Long get() = totals.values.sumOf { it?.toLong() ?: 0L }
}
