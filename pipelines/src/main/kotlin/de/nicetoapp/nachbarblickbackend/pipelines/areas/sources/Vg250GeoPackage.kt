package de.nicetoapp.nachbarblickbackend.pipelines.areas.sources

import de.nicetoapp.nachbarblickbackend.pipelines.shared.LAND
import de.nicetoapp.nachbarblickbackend.pipelines.shared.RawRecord
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Shape
import org.locationtech.jts.geom.Geometry
import org.locationtech.jts.io.WKBReader
import org.locationtech.jts.io.WKBWriter
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager
import java.time.LocalDate

internal const val STATES = "vg250_lan"
internal const val DISTRICTS = "vg250_krs"
internal const val MUNICIPALITIES = "vg250_gem"
internal const val CENTERS = "vg250_pk"

/** Coordinates of the file, in meters */
internal const val UTM_32 = 25832

/** Reads states, districts, municipalities and their centers from a GeoPackage, which is an SQLite file */
class Vg250GeoPackage(private val file: Path) {

    /** All columns under their own names, and the layer they are from */
    fun read(dataDate: LocalDate): List<RawRecord> = DriverManager.getConnection("jdbc:sqlite:file:$file?mode=ro").use { db ->
        listOf(STATES, DISTRICTS, MUNICIPALITIES).flatMap { db.rows(it, "WHERE GF = $LAND", dataDate) } +
            db.rows(CENTERS, "", dataDate).associateBy { it.externalId }.values
    }

    private fun Connection.rows(layer: String, condition: String, dataDate: LocalDate): List<RawRecord> = createStatement().use { statement ->
        statement.executeQuery("SELECT * FROM $layer $condition").use { row ->
            val columns = (1..row.metaData.columnCount).map(row.metaData::getColumnName).filter { it.lowercase() !in NO_VALUES }
            buildList {
                while (row.next()) {
                    val values = columns.mapNotNull { column -> row.getString(column)?.let { column to it } }.toMap() + ("layer" to layer)
                    val shape = Shape(WKBWriter().write(parse(row.getBytes("geom"))), UTM_32)
                    add(RawRecord("$layer:${values.getValue("AGS")}", values, location = null, area = shape, lastEdited = dataDate))
                }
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

    private companion object {
        /** The row number says nothing and can change with each file */
        val NO_VALUES = setOf("geom", "id", "fid")
    }
}
