package de.nicetoapp.nachbarblickbackend.pipelines.areas.database

import de.nicetoapp.nachbarblickbackend.domain.model.DistrictKey
import de.nicetoapp.nachbarblickbackend.domain.model.DistrictStatus
import de.nicetoapp.nachbarblickbackend.domain.model.GeoPoint
import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityKey
import de.nicetoapp.nachbarblickbackend.pipelines.areas.model.Areas
import de.nicetoapp.nachbarblickbackend.pipelines.shared.ImportResult

interface AreaStore {
    fun countMunicipalities(): Int

    /** All or nothing. [initialStatus] is only used for districts we do not have yet */
    fun save(areas: Areas, initialStatus: (DistrictKey) -> DistrictStatus): ImportResult
}

/** Distances to the real boundaries. 0 = inside */
interface AreaDistances {
    /** Null for municipalities we do not know */
    fun toMunicipalityKm(points: List<Pair<MunicipalityKey, GeoPoint>>): List<Double?>
    fun knownMunicipalities(keys: Set<MunicipalityKey>): Set<MunicipalityKey>
}
