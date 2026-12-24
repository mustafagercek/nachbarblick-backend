package de.nicetoapp.nachbarblickbackend.domain.usecases.imports

import de.nicetoapp.nachbarblickbackend.domain.model.DistrictKey
import de.nicetoapp.nachbarblickbackend.domain.model.DistrictStatus
import de.nicetoapp.nachbarblickbackend.domain.model.ImportResult
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.domain.model.SuspiciousImport
import de.nicetoapp.nachbarblickbackend.domain.ports.AreaSource
import de.nicetoapp.nachbarblickbackend.domain.ports.AreaStore
import de.nicetoapp.nachbarblickbackend.domain.ports.Importer

/** Districts and municipalities with their boundaries */
class ImportAreas(
    override val source: Source,
    private val areaSource: AreaSource,
    private val store: AreaStore,
) : Importer {
    override val name = NAME

    override val canStartFresh = false

    override fun run(fresh: Boolean): ImportResult {
        val areas = areaSource.fetch()
        val fetched = areas.municipalities.size
        val known = store.countMunicipalities()
        if (fetched == 0 || areas.districts.isEmpty() || fetched < known * MIN_SHARE) {
            throw SuspiciousImport("Only $fetched municipalities and ${areas.districts.size} districts, we have $known municipalities")
        }
        return store.save(areas, source) { if (it == PILOT) DistrictStatus.ACTIVE else DistrictStatus.NONE }
    }

    companion object {
        const val NAME = "areas"
        private const val MIN_SHARE = 0.9
        private val PILOT = DistrictKey("08136") // Ostalbkreis
    }
}
