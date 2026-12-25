package de.nicetoapp.nachbarblickbackend.pipelines.energy

import de.nicetoapp.nachbarblickbackend.domain.model.EnergyProjectStatus
import de.nicetoapp.nachbarblickbackend.domain.model.GeoPoint
import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityKey
import de.nicetoapp.nachbarblickbackend.domain.model.SolarKind
import de.nicetoapp.nachbarblickbackend.pipelines.places.details
import java.time.LocalDate

/** One wind turbine, one part of a solar park or one battery. [D]: what only this kind has */
data class Plant<D>(
    val externalId: String,
    /** As registered. One project can be in several municipalities */
    val municipality: MunicipalityKey,
    val location: GeoPoint?,
    val powerMw: Double,
    val details: D,
)

data class WindDetails(val hubHeightM: Double?, val rotorDiameterM: Double?)

data class SolarDetails(val kind: SolarKind, val areaHa: Double?)

data class StorageDetails(val capacityMwh: Double?)

/** A plant as the register delivers it. Contains no names of private persons */
data class RegisteredPlant<D>(
    val plant: Plant<D>,
    val phase: Phase,
    val approved: Boolean,
    /** What plants of the same project have in common: name of the wind park, id of the site */
    val group: String?,
    val municipalityName: String,
    val expectedStart: LocalDate?,
    val url: String,
) {
    enum class Phase { PLANNED, OPERATING, DECOMMISSIONED }
}

/** [withoutMunicipality]: how many were left out, at sea or abroad */
data class RegisterExtract<D>(val plants: List<RegisteredPlant<D>>, val withoutMunicipality: Int)

/** Plants that belong together, e.g. a wind park */
data class EnergyProject<D>(
    val externalId: String,
    val name: String,
    /** Where most of the plants stand */
    val municipality: MunicipalityKey,
    val status: EnergyProjectStatus,
    val expectedStart: LocalDate?,
    val url: String,
    val plants: List<Plant<D>>,
)
