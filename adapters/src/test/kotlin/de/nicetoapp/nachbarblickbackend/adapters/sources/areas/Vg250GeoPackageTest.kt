package de.nicetoapp.nachbarblickbackend.adapters.sources.areas

import de.nicetoapp.nachbarblickbackend.adapters.refining.areas.SetLabelPoints
import de.nicetoapp.nachbarblickbackend.adapters.refining.areas.SimplifyBoundaries
import de.nicetoapp.nachbarblickbackend.domain.model.DistrictType
import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.locationtech.jts.io.WKBReader
import org.locationtech.jts.io.WKBWriter
import org.locationtech.jts.io.WKTReader
import java.nio.file.Path
import java.sql.DriverManager
import java.time.LocalDate

class Vg250GeoPackageTest {
    @TempDir
    lateinit var folder: Path

    // Two neighbours. The bend in their shared border covers 250 m², the tolerance removes up to 20 m x 20 m
    private val left = "MULTIPOLYGON(((0 0, 1000 0, 1000.5 500, 1000 1000, 0 1000, 0 0)))"
    private val right = "MULTIPOLYGON(((1000 0, 2000 0, 2000 1000, 1000 1000, 1000.5 500, 1000 0)))"

    private fun geoPackage(): Path {
        val file = folder.resolve("test.gpkg")
        DriverManager.getConnection("jdbc:sqlite:$file").use { db ->
            fun table(name: String, vararg rows: List<Any>) {
                db.createStatement().use { it.execute("CREATE TABLE $name (AGS TEXT, GEN TEXT, BEZ TEXT, KFL REAL, GF INT, geom BLOB)") }
                rows.forEach { row ->
                    db.prepareStatement("INSERT INTO $name VALUES (?, ?, ?, ?, ?, ?)").use {
                        row.dropLast(1).forEachIndexed { i, value -> it.setObject(i + 1, value) }
                        val header = byteArrayOf('G'.code.toByte(), 'P'.code.toByte(), 0, 3) + ByteArray(4 + 32)
                        it.setBytes(6, header + WKBWriter().write(WKTReader().read(row.last() as String)))
                        it.execute()
                    }
                }
            }
            val both = "MULTIPOLYGON(((0 0, 2000 0, 2000 1000, 0 1000, 0 0)))"
            table("vg250_lan", listOf("08", "Baden-Württemberg", "Land", 1.0, 4, both))
            table("vg250_krs", listOf("08136", "Ostalbkreis", "Landkreis", 2.0, 4, both))
            table("vg250_gem",
                listOf("08136002", "Rechts", "Gemeinde", -1.0, 4, right),
                listOf("08136001", "Links", "Stadt", 1.0, 4, left),
                listOf("08136001", "Wasser", "Stadt", 1.0, 2, left))
            db.createStatement().use { it.execute("CREATE TABLE vg250_pk (AGS TEXT, geom BLOB)") }
            for ((key, wkt) in listOf("08136001" to "POINT(100 100)", "08136002" to "POINT(1900 100)")) {
                db.prepareStatement("INSERT INTO vg250_pk VALUES (?, ?)").use {
                    it.setString(1, key)
                    // Points have no bounding box in the header
                    it.setBytes(2, byteArrayOf('G'.code.toByte(), 'P'.code.toByte(), 0, 1) + ByteArray(4) + WKBWriter().write(WKTReader().read(wkt)))
                    it.execute()
                }
            }
        }
        return file
    }

    @Test
    fun `simplifies neighbours together so that no gap appears`() {
        val interpreted = Vg250Areas.interpret(Vg250GeoPackage(geoPackage()).read(LocalDate.of(2025, 12, 31)).shuffled())
        val areas = SetLabelPoints.refine(SimplifyBoundaries.refine(interpreted))
        assertEquals(listOf("Links", "Rechts"), areas.municipalities.map { it.name })
        assertNull(areas.municipalities[1].areaKm2)
        assertEquals(listOf(MunicipalityType.TOWN, MunicipalityType.MUNICIPALITY), areas.municipalities.map { it.type })
        assertEquals(listOf(100.0, 1900.0), areas.municipalities.map { WKBReader().read(it.centerPoint.wkb).coordinate.x })

        val (a, b) = areas.municipalities.map { WKBReader().read(it.shapes.simplified!!.wkb) }
        assertTrue(a.numPoints < WKTReader().read(left).numPoints)
        assertEquals(0.0, a.intersection(b).area)
        assertEquals(1000.0, a.intersection(b).length, 1e-6)

        val district = areas.districts.single()
        assertEquals(DistrictType.RURAL, district.type)
        assertEquals("Baden-Württemberg", district.state)
        assertTrue(WKBReader().read(district.shapes.simplified!!.wkb).equalsTopo(a.union(b)))
        assertTrue((areas.districts.map { it.shapes } + areas.municipalities.map { it.shapes }).all { WKBReader().read(it.boundary.wkb).contains(WKBReader().read(it.labelPoint!!.wkb)) })
    }
}
