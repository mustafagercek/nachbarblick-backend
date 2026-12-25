package de.nicetoapp.nachbarblickbackend.pipelines.population

import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityKey
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.pipelines.shared.ImportResult

/** Not a download, the numbers are made from the schema raw. The same for power plants */
fun interface PopulationSource {
    fun fetch(): List<PopulationYear>
}

interface PopulationStore {
    fun municipalityKeys(): Set<MunicipalityKey>

    /** All or nothing */
    fun save(counts: List<PopulationCount>, source: Source, fresh: Boolean = false): ImportResult
}
