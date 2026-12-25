package de.nicetoapp.nachbarblickbackend.pipelines.areas.model

import de.nicetoapp.nachbarblickbackend.domain.model.DistrictKey
import de.nicetoapp.nachbarblickbackend.domain.model.DistrictType
import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityKey
import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityType
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Shape
import java.math.BigDecimal
import java.time.LocalDate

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
