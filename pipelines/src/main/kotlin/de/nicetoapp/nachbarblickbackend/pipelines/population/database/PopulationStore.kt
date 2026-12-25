package de.nicetoapp.nachbarblickbackend.pipelines.population.database

import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityKey
import de.nicetoapp.nachbarblickbackend.pipelines.population.model.PopulationCount
import de.nicetoapp.nachbarblickbackend.pipelines.shared.ImportResult

interface PopulationStore {
    fun municipalityKeys(): Set<MunicipalityKey>

    /** All or nothing */
    fun save(counts: List<PopulationCount>, fresh: Boolean = false): ImportResult
}
