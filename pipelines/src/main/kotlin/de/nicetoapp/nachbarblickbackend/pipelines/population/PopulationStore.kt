package de.nicetoapp.nachbarblickbackend.pipelines.population

import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityKey
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.pipelines.shared.ImportResult

interface PopulationStore {
    fun municipalityKeys(): Set<MunicipalityKey>

    /** All or nothing */
    fun save(counts: List<PopulationCount>, source: Source, fresh: Boolean = false): ImportResult
}
