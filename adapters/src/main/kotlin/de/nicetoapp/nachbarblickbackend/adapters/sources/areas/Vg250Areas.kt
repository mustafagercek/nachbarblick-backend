package de.nicetoapp.nachbarblickbackend.adapters.sources.areas

import de.nicetoapp.nachbarblickbackend.adapters.util.importLog
import de.nicetoapp.nachbarblickbackend.domain.model.AreaShapes
import de.nicetoapp.nachbarblickbackend.domain.model.Areas
import de.nicetoapp.nachbarblickbackend.domain.model.DistrictData
import de.nicetoapp.nachbarblickbackend.domain.model.DistrictKey
import de.nicetoapp.nachbarblickbackend.domain.model.DistrictType
import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityData
import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityKey
import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityType
import de.nicetoapp.nachbarblickbackend.domain.model.RawRecord
import de.nicetoapp.nachbarblickbackend.domain.model.Shape
import de.nicetoapp.nachbarblickbackend.domain.model.StateKey
import org.locationtech.jts.coverage.CoverageSimplifier
import org.locationtech.jts.coverage.CoverageUnion
import org.locationtech.jts.geom.Geometry
import org.locationtech.jts.io.WKBReader
import org.locationtech.jts.io.WKBWriter
import java.math.BigDecimal

/** Makes districts and municipalities from the raw entries of [Vg250AreaSource]. Example: BEZ "Stadt" becomes [MunicipalityType.TOWN] */
internal object Vg250Areas {

    fun interpret(records: List<RawRecord>): Areas {
        // Sorted, so that the same entries always give the same result
        val layers = records.sortedBy { it.values.getValue("AGS") }.groupBy { it.values["layer"] }
        fun rows(layer: String) = layers[layer].orEmpty().map(::Row)
        val states = rows(STATES).associate { StateKey(it.key) to it.name }
        val municipalities = rows(MUNICIPALITIES)
        val centers = layers[CENTERS].orEmpty().associate { MunicipalityKey(it.values.getValue("AGS")) to it.area!! }

        importLog.info("  simplifying the boundaries of {} municipalities", municipalities.size)
        // All together, otherwise gaps appear between neighbours
        val simplified = municipalities.map { MunicipalityKey(it.key) }
            .zip(CoverageSimplifier.simplify(municipalities.map { it.boundary }.toTypedArray(), TOLERANCE_M))
        val simplifiedByDistrict = simplified.groupBy({ it.first.district }, { it.second })

        return Areas(
            dataDate = requireNotNull(records.firstNotNullOfOrNull { it.lastEdited }) { "The areas have no date" },
            districts = rows(DISTRICTS).map {
                val key = DistrictKey(it.key)
                val parts = requireNotNull(simplifiedByDistrict[key]) { "District $key has no municipalities" }
                DistrictData(
                    key = key,
                    name = it.name,
                    state = requireNotNull(states[key.state]) { "Unknown state of district $key" },
                    type = districtType(it.kind),
                    areaKm2 = it.areaKm2,
                    shapes = shapes(it.boundary, CoverageUnion.union(parts.toTypedArray())),
                )
            },
            municipalities = municipalities.zip(simplified) { row, (key, shape) ->
                MunicipalityData(
                    key = key,
                    name = row.name,
                    type = municipalityType(row.kind),
                    areaKm2 = row.areaKm2,
                    shapes = shapes(row.boundary, shape),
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

    private fun shapes(boundary: Geometry, simplified: Geometry) = AreaShapes(
        boundary = boundary.toShape(),
        simplified = simplified.toShape(),
        labelPoint = boundary.interiorPoint.toShape(),
    )

    private fun Geometry.toShape(): Shape {
        check(!isEmpty) { "Empty geometry" }
        return Shape(WKBWriter().write(this), UTM_32)
    }

    private class Row(record: RawRecord) {
        val key = record.values.getValue("AGS")
        val name = record.values.getValue("GEN")
        val kind = record.values.getValue("BEZ")
        /** Negative = unknown */
        val areaKm2: BigDecimal? = record.values["KFL"]?.toBigDecimal()?.takeIf { it.signum() >= 0 }
        val boundary: Geometry = WKBReader().read(record.area!!.wkb)
    }

    private const val TOLERANCE_M = 20.0
}
