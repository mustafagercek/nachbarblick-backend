package de.nicetoapp.nachbarblickbackend.adapters.sources

import de.nicetoapp.nachbarblickbackend.adapters.util.importLog
import de.nicetoapp.nachbarblickbackend.domain.model.AreaShapes
import de.nicetoapp.nachbarblickbackend.domain.model.Areas
import de.nicetoapp.nachbarblickbackend.domain.model.DistrictData
import de.nicetoapp.nachbarblickbackend.domain.model.DistrictKey
import de.nicetoapp.nachbarblickbackend.domain.model.DistrictType
import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityData
import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityKey
import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityType
import de.nicetoapp.nachbarblickbackend.domain.model.Shape
import de.nicetoapp.nachbarblickbackend.domain.model.StateKey
import org.locationtech.jts.coverage.CoverageSimplifier
import org.locationtech.jts.coverage.CoverageUnion
import org.locationtech.jts.geom.Geometry
import org.locationtech.jts.io.WKBReader
import org.locationtech.jts.io.WKBWriter
import java.math.BigDecimal
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager
import java.time.LocalDate

/** Reads districts and municipalities from a GeoPackage, which is an SQLite file */
class Vg250GeoPackage(private val file: Path) {

    fun read(dataDate: LocalDate): Areas = DriverManager.getConnection("jdbc:sqlite:file:$file?mode=ro").use { db ->
        val states = db.rows("vg250_lan").associate { StateKey(it.key) to it.name }
        val municipalities = db.rows("vg250_gem")
        val centers = db.centerPoints()

        importLog.info("  simplifying the boundaries of {} municipalities", municipalities.size)
        // All together, otherwise gaps appear between neighbours
        val simplified = municipalities.map { MunicipalityKey(it.key) }
            .zip(CoverageSimplifier.simplify(municipalities.map { it.boundary }.toTypedArray(), TOLERANCE_M))
        val simplifiedByDistrict = simplified.groupBy({ it.first.district }, { it.second })

        Areas(
            dataDate = dataDate,
            districts = db.rows("vg250_krs").map {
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
                    centerPoint = requireNotNull(centers[key]) { "Municipality $key has no point" }.toShape(),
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
        return Shape(WKBWriter().write(this), SRID)
    }

    private fun Connection.rows(table: String): List<Row> = createStatement().use { statement ->
        // Sorted, so that the same file always gives the same result
        statement.executeQuery("SELECT AGS, GEN, BEZ, KFL, geom FROM $table WHERE GF = $LAND ORDER BY AGS").use {
            buildList {
                while (it.next()) {
                    val area = it.getBigDecimal("KFL")
                    add(Row(it.getString("AGS"), it.getString("GEN"), it.getString("BEZ"),
                        area?.takeIf { km2 -> km2.signum() >= 0 }, parse(it.getBytes("geom"))))
                }
            }
        }
    }

    private fun Connection.centerPoints(): Map<MunicipalityKey, Geometry> = createStatement().use { statement ->
        statement.executeQuery("SELECT AGS, geom FROM vg250_pk").use {
            buildMap {
                while (it.next()) put(MunicipalityKey(it.getString("AGS")), parse(it.getBytes("geom")))
            }
        }
    }

    /** A header of its own comes before the WKB. Its size depends on the bounding box in it */
    private fun parse(blob: ByteArray): Geometry {
        require(blob[0] == 'G'.code.toByte() && blob[1] == 'P'.code.toByte()) { "Not a GeoPackage geometry" }
        val boxSize = when (val kind = blob[3].toInt() shr 1 and 7) {
            0 -> 0
            1 -> 32
            2, 3 -> 48
            4 -> 64
            else -> error("Unknown bounding box $kind")
        }
        return WKBReader().read(blob.copyOfRange(8 + boxSize, blob.size))
    }

    private class Row(val key: String, val name: String, val kind: String, val areaKm2: BigDecimal?, val boundary: Geometry)

    private companion object {
        const val SRID = 25832
        const val TOLERANCE_M = 20.0
    }
}
