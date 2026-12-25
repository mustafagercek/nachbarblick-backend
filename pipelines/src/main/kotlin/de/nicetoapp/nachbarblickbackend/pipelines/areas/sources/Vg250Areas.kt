package de.nicetoapp.nachbarblickbackend.pipelines.areas.sources

import de.nicetoapp.nachbarblickbackend.domain.model.DistrictKey
import de.nicetoapp.nachbarblickbackend.domain.model.DistrictType
import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityKey
import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityType
import de.nicetoapp.nachbarblickbackend.domain.model.StateKey
import de.nicetoapp.nachbarblickbackend.pipelines.areas.model.AreaShapes
import de.nicetoapp.nachbarblickbackend.pipelines.areas.model.Areas
import de.nicetoapp.nachbarblickbackend.pipelines.areas.model.DistrictData
import de.nicetoapp.nachbarblickbackend.pipelines.areas.model.MunicipalityData
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Interpreter
import de.nicetoapp.nachbarblickbackend.pipelines.shared.RawRecord
import java.math.BigDecimal

/** Makes districts and municipalities from the raw entries of [Vg250AreaSource]. Example: BEZ "Stadt" becomes [MunicipalityType.TOWN] */
object Vg250Areas : Interpreter<Areas> {

    override fun interpret(records: List<RawRecord>): Areas {
        // Sorted, so that the same entries always give the same result
        val layers = records.sortedBy { it.values.getValue("AGS") }.groupBy { it.values["layer"] }
        fun rows(layer: String) = layers[layer].orEmpty().map(::Row)
        val states = rows(STATES).associate { StateKey(it.key) to it.name }
        val centers = layers[CENTERS].orEmpty().associate { MunicipalityKey(it.values.getValue("AGS")) to it.area!! }

        return Areas(
            dataDate = requireNotNull(records.firstNotNullOfOrNull { it.lastEdited }) { "The areas have no date" },
            districts = rows(DISTRICTS).map {
                val key = DistrictKey(it.key)
                DistrictData(
                    key = key,
                    name = it.name,
                    state = requireNotNull(states[key.state]) { "Unknown state of district $key" },
                    type = districtType(it.kind),
                    areaKm2 = it.areaKm2,
                    shapes = AreaShapes(it.boundary),
                )
            },
            municipalities = rows(MUNICIPALITIES).map { row ->
                val key = MunicipalityKey(row.key)
                MunicipalityData(
                    key = key,
                    name = row.name,
                    type = municipalityType(row.kind),
                    areaKm2 = row.areaKm2,
                    shapes = AreaShapes(row.boundary),
                    centerPoint = requireNotNull(centers[key]) { "Municipality $key has no point" },
                )
            },
        )
    }

    private fun districtType(kind: String) = when (kind) {
        "Landkreis", "Kreis" -> DistrictType.RURAL
        "Stadtkreis", "Kreisfreie Stadt" -> DistrictType.URBAN
        else -> error("Unknown kind of district: $kind")
    }

    private fun municipalityType(kind: String) = when (kind) {
        "Stadt" -> MunicipalityType.TOWN
        "Gemeinde" -> MunicipalityType.MUNICIPALITY
        "Gemeindefreies Gebiet" -> MunicipalityType.UNINCORPORATED
        else -> error("Unknown kind of municipality: $kind")
    }

    private class Row(record: RawRecord) {
        val key = record.values.getValue("AGS")
        val name = record.values.getValue("GEN")
        val kind = record.values.getValue("BEZ")
        /** Negative = unknown */
        val areaKm2: BigDecimal? = record.values["KFL"]?.toBigDecimal()?.takeIf { it.signum() >= 0 }
        val boundary = record.area!!
    }
}
