package de.nicetoapp.nachbarblickbackend.domain.model

import java.math.BigDecimal
import java.time.LocalDate

enum class DistrictType { RURAL, URBAN }

enum class MunicipalityType {
    TOWN,
    MUNICIPALITY,

    /** Belongs to no municipality, mostly forest. German: gemeindefreies Gebiet */
    UNINCORPORATED,
}

enum class DistrictStatus { ACTIVE, PLANNED, NONE }

/** Geometry in the binary format WKB, with the number of its coordinate system (EPSG) */
class Shape(val wkb: ByteArray, val srid: Int)

data class AreaShapes(
    val boundary: Shape,
    /** Fewer points, only for display. Empty until the pipeline has made it */
    val simplified: Shape? = null,
    /** Always inside the area. Empty until the pipeline has made it */
    val labelPoint: Shape? = null,
)

/** A district as the source delivers it */
data class DistrictData(
    val key: DistrictKey,
    val name: String,
    val state: String,
    val type: DistrictType,
    val areaKm2: BigDecimal?,
    val shapes: AreaShapes,
)

/** A municipality as the source delivers it */
data class MunicipalityData(
    val key: MunicipalityKey,
    val name: String,
    val type: MunicipalityType,
    val areaKm2: BigDecimal?,
    val shapes: AreaShapes,
    /** In the main place, chosen by the source */
    val centerPoint: Shape,
)

data class Areas(
    val dataDate: LocalDate,
    val districts: List<DistrictData>,
    val municipalities: List<MunicipalityData>,
)
