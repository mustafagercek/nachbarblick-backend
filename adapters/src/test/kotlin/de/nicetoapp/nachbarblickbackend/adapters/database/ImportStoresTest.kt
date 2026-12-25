package de.nicetoapp.nachbarblickbackend.adapters.database

import de.nicetoapp.nachbarblickbackend.adapters.refining.CorrectionsFromFile
import de.nicetoapp.nachbarblickbackend.domain.model.*
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.AssemblyLine
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.CheckSteps
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.cleaning.HideNoRealSchools
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.resolution.MergeNested
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.resolution.MergeNearby
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.RefineAmenities
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.RefinementPlan
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.RefiningListener
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.enrichment.SchoolTypeFromName
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.enrichment.WhatTheSourceSays
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.measurement.TableResult
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.locationtech.jts.io.WKBWriter
import org.locationtech.jts.io.WKTReader
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.jdbc.support.JdbcTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ImportStoresTest {
    private val source = Source("s", "S", "https://example.org", "free", "S")
    private val date = LocalDate.of(2025, 12, 31)
    private val jdbc = JdbcTemplate(dataSource)
    private val transaction = TransactionTemplate(JdbcTransactionManager(dataSource))
    private val areaStore = JdbcAreaStore(jdbc, transaction)
    private val populationStore = JdbcPopulationStore(jdbc, transaction)

    @BeforeEach
    fun clean() {
        jdbc.execute("TRUNCATE sources CASCADE")
        JdbcSourceStore(JdbcClient.create(jdbc)).save(source)
    }

    private fun shapes(x: Int): AreaShapes {
        fun shape(wkt: String) = Shape(WKBWriter().write(WKTReader().read(wkt)), 25832)
        val square = shape("POLYGON(($x 5400000, ${x + 1000} 5400000, ${x + 1000} 5401000, $x 5401000, $x 5400000))")
        return AreaShapes(square, square, shape("POINT(${x + 500} 5400500)"))
    }

    private fun areas(vararg names: String, district: String = "Ostalbkreis", type: MunicipalityType = MunicipalityType.TOWN) = Areas(
        date,
        listOf(DistrictData(DistrictKey("08136"), district, "Baden-Württemberg", DistrictType.RURAL, "1511.39".toBigDecimal(), shapes(580_000))),
        names.mapIndexed { i, name -> MunicipalityData(MunicipalityKey("0813600$i"), name, type, "5.123".toBigDecimal(), shapes(580_000 + i * 1000), shapes(580_000 + i * 1000).labelPoint) },
    )

    private fun save(areas: Areas) = areaStore.save(areas, source) { DistrictStatus.ACTIVE }.let { Triple(it.new, it.changed, it.missing) }

    @Test
    fun `areas write only what changed, delete nothing and keep the status`() {
        assertEquals(Triple(3, 0, 0), save(areas("A", "B")))
        assertEquals(Triple(0, 0, 0), save(areas("A", "B")))
        assertEquals(Triple(0, 2, 0), save(areas("A", "B", type = MunicipalityType.UNINCORPORATED)))
        assertEquals(true, jdbc.queryForObject("SELECT bool_and(municipality_type = 'unincorporated' AND center_point = label_point) FROM municipalities", Boolean::class.java))
        jdbc.update("UPDATE districts SET status = 'planned'")
        assertEquals(Triple(0, 2, 1), save(areas("A2", district = "Neu")))
        assertEquals("planned", jdbc.queryForObject("SELECT status FROM districts", String::class.java))
        assertEquals(2, areaStore.countMunicipalities())
        assertEquals(true, jdbc.queryForObject("SELECT bool_and(ST_Covers(boundary, label_point) AND ST_X(label_point) BETWEEN 5 AND 16) FROM municipalities", Boolean::class.java))
    }

    @Test
    fun `an error leaves the old data as it was`() {
        save(areas("A"))
        val broken = areas("Changed").let {
            Areas(it.dataDate, it.districts, it.municipalities + MunicipalityData(MunicipalityKey("09999001"), "No district", MunicipalityType.TOWN, null, shapes(1000), shapes(1000).labelPoint))
        }
        assertThrows<DataAccessException> { save(broken) }
        assertEquals("A", jdbc.queryForObject("SELECT name FROM municipalities", String::class.java))
    }

    @Test
    fun `population counts new, changed and missing`() {
        save(areas("A", "B"))
        val (a, b) = listOf("08136000", "08136001").map(::MunicipalityKey)
        assertEquals(setOf(a, b), populationStore.municipalityKeys())
        fun save(vararg counts: Pair<MunicipalityKey, Int>) =
            populationStore.save(counts.map { PopulationCount(it.first, date, it.second) }, source).let { Triple(it.new, it.changed, it.missing) }
        assertEquals(Triple(2, 0, 0), save(a to 10, b to 20))
        assertEquals(Triple(0, 0, 0), save(a to 10, b to 20))
        assertEquals(Triple(0, 1, 1), save(a to 11))
    }

    private val windStore = windProjectStore(jdbc, transaction)
    private val inside = GeoPoint(48.745, 10.095) // roughly in the first test municipality

    private fun turbine(id: String, power: Double = 3.0, location: GeoPoint? = inside) = Plant(id, MunicipalityKey("08136001"), location, power, WindDetails(149.0, null))

    private fun project(id: String, vararg turbines: Plant<WindDetails>) = EnergyProject(
        id, "Park", MunicipalityKey("08136000"), EnergyProjectStatus.PLANNED, date, "https://example.org", turbines.toList(),
    )

    private fun save(vararg projects: EnergyProject<WindDetails>) =
        windStore.save(projects.toList(), source).let { Triple(it.new, it.changed, it.missing) }

    @Test
    fun `wind projects change with their turbines and are marked when gone`() {
        save(areas("A", "B"))
        fun updated() = jdbc.queryForObject("SELECT updated_at FROM energy_projects WHERE external_id = 'p'", java.time.OffsetDateTime::class.java)
        assertEquals(Triple(2, 0, 0), save(project("p", turbine("1"), turbine("2", location = null)), project("q", turbine("3"))))
        val before = updated()
        assertEquals(Triple(0, 0, 0), save(project("p", turbine("1"), turbine("2", location = null)), project("q", turbine("3"))))
        assertEquals(before, updated())
        assertEquals(Triple(0, 1, 0), save(project("p", turbine("1", power = 4.0), turbine("2", location = null)), project("q", turbine("3"))))
        // Turbine 2 is gone, 3 has moved from q to p
        assertEquals(Triple(0, 1, 1), save(project("p", turbine("1", power = 4.0), turbine("3"))))
        assertEquals(1, windStore.count())
        assertEquals(listOf("1 p 08136001 t", "2 p 08136001 f", "3 p 08136001 t"), jdbc.queryForList("SELECT concat_ws(' ', t.external_id, p.external_id, t.municipality_key, t.missing_since IS NULL) FROM wind_turbines t JOIN energy_projects p ON p.id = energy_project_id ORDER BY 1", String::class.java))
        assertEquals(Triple(0, 1, 0), save(project("p", turbine("1", power = 4.0), turbine("3")), project("q")))
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM source_coverage WHERE status = 'available'", Int::class.java))
    }

    @Test
    fun `solar and storage do not touch each other or the wind projects`() {
        save(areas("A", "B"))
        save(project("w", turbine("1")))
        val key = MunicipalityKey("08136000")
        fun <D> single(id: String, details: D) =
            listOf(EnergyProject(id, "P", key, EnergyProjectStatus.OPERATING, null, "u", listOf(Plant("$id-1", key, null, 2.5, details))))
        val solar = solarProjectStore(jdbc, transaction)
        val storage = storageProjectStore(jdbc, transaction)
        repeat(2) { round ->
            val expected = ImportResult(if (round == 0) 1 else 0, 0, 0)
            assertEquals(expected, solar.save(single("s", SolarDetails(SolarKind.OPEN_LAND, 3.5)), source))
            assertEquals(expected, storage.save(single("b", StorageDetails(5.0)), source))
        }
        solar.save(single("s2", SolarDetails(SolarKind.ROOF, null)), source, fresh = true)
        assertEquals(listOf(1, 1, 1), listOf(windStore, solar, storage).map { it.count() })
        assertEquals(listOf("s2 solar roof 2.5"), jdbc.queryForList("SELECT concat_ws(' ', p.external_id, type, kind, power_mw) FROM solar_parks s JOIN energy_projects p ON p.id = s.energy_project_id", String::class.java))
        assertEquals(5.0, jdbc.queryForObject("SELECT capacity_mwh FROM battery_storages WHERE missing_since IS NULL", Double::class.java))
    }

    @Test
    fun `fresh replaces everything, but an error keeps the old data`() {
        save(areas("A", "B"))
        val a = MunicipalityKey("08136000")
        populationStore.save(listOf(PopulationCount(a, date, 1)), source)
        save(project("old", turbine("1")))

        val unknown = MunicipalityKey("09999001")
        assertThrows<DataAccessException> { populationStore.save(listOf(PopulationCount(unknown, date, 1)), source, fresh = true) }
        assertThrows<DataAccessException> { windStore.save(listOf(project("x").copy(municipality = unknown)), source, fresh = true) }
        assertEquals(1, windStore.count())
        assertEquals(1, jdbc.queryForObject("SELECT total FROM population", Int::class.java))

        assertEquals(ImportResult(1, 0, 0), populationStore.save(listOf(PopulationCount(a, date.minusYears(1), 2)), source, fresh = true))
        assertEquals(ImportResult(1, 0, 0), windStore.save(listOf(project("new", turbine("1"))), source, fresh = true))
        assertEquals(listOf("new"), jdbc.queryForList("SELECT external_id FROM energy_projects", String::class.java))
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM population", Int::class.java))
    }

    @Test
    fun `amenities get their municipality and keep what is gone`() {
        save(areas("A", "B"))
        val store = JdbcAmenityStore(jdbc, transaction)
        val (a, b) = jdbc.query("SELECT ST_Y(label_point), ST_X(label_point) FROM municipalities ORDER BY key") { row, _ -> GeoPoint(row.getDouble(1), row.getDouble(2)) }
        fun place(id: String, kind: AmenityKind, at: GeoPoint, name: String? = "\"Zum, Löwen\"") = Amenity(id, kind, name, "Weg 1", at, date)
        fun save(vararg places: Amenity, state: String? = null, fresh: Boolean = false) =
            store.save(AmenityExtract(date, state?.let(::StateKey), places.toList(), 0), source, fresh)

        val outside = place("n9", AmenityKind.CAFE, GeoPoint(0.0, 0.0))
        val first = save(place("n1", AmenityKind.BAKERY, a), place("n1", AmenityKind.CAFE, a), place("w1", AmenityKind.DOCTOR, b, name = null), outside)
        assertEquals(ImportResult(3, 0, 0, listOf("1 outside our municipalities left out")), first)
        assertEquals(
            listOf("n1 bakery 08136000 \"Zum, Löwen\" Weg 1 2025-12-31", "n1 cafe 08136000 \"Zum, Löwen\" Weg 1 2025-12-31", "w1 doctor 08136001 Weg 1 2025-12-31"),
            jdbc.queryForList("SELECT concat_ws(' ', external_id, kind, municipality_key, name, address, last_edited) FROM raw_amenities ORDER BY 1", String::class.java),
        )
        val second = save(place("n1", AmenityKind.BAKERY, a, name = "Neu"), place("w1", AmenityKind.DOCTOR, b, name = null), state = "08")
        assertEquals(Triple(0, 1, 1), Triple(second.new, second.changed, second.missing))
        assertEquals(2, store.count(source))
        val back = save(place("n1", AmenityKind.BAKERY, a, name = "Neu"), place("n1", AmenityKind.CAFE, a), place("w1", AmenityKind.DOCTOR, b, name = null))
        assertEquals(Triple(0, 1, 0), Triple(back.new, back.changed, back.missing))

        // Another source neither counts nor touches these
        val other = source.copy(id = "other")
        JdbcSourceStore(JdbcClient.create(jdbc)).save(other)
        assertEquals(1, store.save(AmenityExtract(date, null, listOf(place("n1", AmenityKind.BAKERY, a)), 0), other).new)
        assertEquals(listOf(3, 1), listOf(store.count(source), store.count(other)))

        // Nothing in the state: refused, old data stays. The database refuses names of doctors as well
        assertThrows<SuspiciousImport> { save(place("n1", AmenityKind.BAKERY, a), state = "09", fresh = true) }
        assertThrows<DataAccessException> { jdbc.update("UPDATE raw_amenities SET name = 'Dr. Erika Beispiel' WHERE kind = 'doctor'") }
        assertEquals(3, store.count(source))
        assertEquals(1, save(place("n5", AmenityKind.PARK, a), fresh = true).new)
        assertEquals(1, store.count(source))
    }

    @Test
    fun `charging stations keep their details`() {
        save(areas("A", "B"))
        val store = JdbcAmenityStore(jdbc, transaction)
        val at = jdbc.queryForObject("SELECT ST_Y(label_point), ST_X(label_point) FROM municipalities ORDER BY key LIMIT 1") { row, _ -> GeoPoint(row.getDouble(1), row.getDouble(2)) }
        fun save(details: ChargingDetails, name: String = "A", fresh: Boolean = false) =
            store.save(AmenityExtract(date, null, listOf(Amenity("1", AmenityKind.CHARGING_STATION, name, null, at, null, details)), 0), source, fresh)
                .let { Triple(it.new, it.changed, it.missing) }
        fun saved() = jdbc.queryForList("SELECT concat_ws(' ', max_power_kw, charging_points, fast_charging, plug_types, operating_since) FROM raw_charging_stations", String::class.java)

        val slow = ChargingDetails(22.0, 2, setOf(PlugType.TYPE_2), null)
        val fast = ChargingDetails(150.0, 4, setOf(PlugType.TYPE_2, PlugType.CCS), date)
        assertEquals(Triple(1, 0, 0), save(slow))
        assertEquals(listOf("22 2 f {type_2}"), saved())
        assertEquals(Triple(0, 0, 0), save(slow))
        assertEquals(Triple(0, 1, 0), save(fast))
        assertEquals(Triple(0, 1, 0), save(slow, name = "B")) // both changed, counts once
        assertEquals(Triple(1, 0, 0), save(fast, fresh = true))
        assertEquals(listOf("150 4 t {type_2,ccs} 2025-12-31"), saved())
    }

    @Test
    fun `schools, doctors and hospitals keep their details`() {
        save(areas("A", "B"))
        val at = jdbc.queryForObject("SELECT ST_Y(label_point), ST_X(label_point) FROM municipalities ORDER BY key LIMIT 1") { row, _ -> GeoPoint(row.getDouble(1), row.getDouble(2)) }
        fun save(isPrivate: Boolean?) = JdbcAmenityStore(jdbc, transaction).save(
            AmenityExtract(
                date, null,
                listOf(
                    Amenity("1", AmenityKind.SCHOOL, "A", null, at, null, SchoolDetails(setOf(SchoolType.GYMNASIUM, SchoolType.PRIMARY), isPrivate)),
                    Amenity("2", AmenityKind.DOCTOR, null, null, at, null, DoctorDetails(emptySet())),
                    Amenity("3", AmenityKind.HOSPITAL, "C", null, at, null, HospitalDetails(300, 2, null, setOf("Hals-, \"Nasen\"", "Augen"))),
                    Amenity("4", AmenityKind.BAKERY, "D", null, at, null),
                ),
                0,
            ),
            source,
        ).let { Triple(it.new, it.changed, it.missing) }
        fun row(sql: String) = jdbc.queryForObject(sql, String::class.java)

        assertEquals(Triple(4, 0, 0), save(isPrivate = null))
        assertEquals(Triple(0, 0, 0), save(isPrivate = null))
        assertEquals("{primary,gymnasium}", row("SELECT concat_ws(' ', school_types, is_private) FROM raw_schools"))
        assertEquals(Triple(0, 1, 0), save(isPrivate = true))
        assertEquals("{primary,gymnasium} t", row("SELECT concat_ws(' ', school_types, is_private) FROM raw_schools"))
        assertEquals("{}", row("SELECT specialties::text FROM raw_doctors"))
        for ((view, id) in listOf("schools" to "1", "doctors" to "2", "hospitals" to "3")) {
            assertEquals(id, row("SELECT external_id FROM $view"))
        }
        assertEquals("300 2 2 Hals-, \"Nasen\"", row("SELECT concat_ws(' ', beds, emergency_level, children_emergency_level, cardinality(departments), departments[2]) FROM raw_hospitals"))
    }

    @Test
    fun `refines places and keeps the raw data`(@TempDir folder: Path) {
        save(areas("A"))
        val at = jdbc.queryForObject("SELECT ST_Y(label_point), ST_X(label_point) FROM municipalities LIMIT 1") { row, _ -> GeoPoint(row.getDouble(1), row.getDouble(2)) }
        // An outline that crosses itself, OpenStreetMap has such
        fun outline(size: Double) = with(at) {
            val points = listOf(-1 to -1, 1 to -1, 1 to 1, -1 to 1, -2 to 0, -2 to 1, -1 to -1).joinToString { (x, y) -> "${lon + x * size} ${lat + y * size}" }
            Shape(WKBWriter().write(WKTReader().read("POLYGON(($points))")), 4326)
        }
        fun school(id: String, name: String?, address: String? = null, area: Shape? = null) =
            Amenity(id, AmenityKind.SCHOOL, name, address, at, null, SchoolDetails(emptySet(), null), area, "https://$id.de")
        val store = JdbcAmenityStore(jdbc, transaction)
        fun import() = store.save(
            AmenityExtract(
                date, null,
                listOf(
                    school("grounds", "Klösterleschule Grundschule", area = outline(0.001)), school("building", "Klösterleschule", "Weg 1"),
                    school("nameless", null), school("other", "Rauchbeinschule"),
                ),
                0,
            ),
            source,
        ).let { Triple(it.new, it.changed, it.missing) }
        assertEquals(Triple(4, 0, 0), import())

        val file = folder.resolve("corrections.csv")
        fun refine(vararg corrections: String) {
            Files.write(file, listOf("# comment", "source_id,external_id,kind,field,value,reason") + corrections)
            val schools = AssemblyLine(AmenityKind.SCHOOL).clean(HideNoRealSchools())
                .enrich(RefinedField.SCHOOL_TYPES, WhatTheSourceSays, SchoolTypeFromName()).resolve(MergeNested())
            RefineAmenities(RefinementPlan(listOf(schools), listOf(CorrectionsFromFile(file))), JdbcRefinementStore(jdbc, transaction)).run()
        }
        fun schools() = jdbc.queryForList("SELECT concat_ws(' ', external_id, name, address, school_types, is_private) FROM schools ORDER BY 1", String::class.java)

        refine()
        val refined = listOf("building Klösterleschule Weg 1 {primary}")
        // "Rauchbeinschule" lies in the same grounds with another name, so the shared entry goes
        assertEquals(listOf("building Klösterleschule Weg 1 {}", "other Rauchbeinschule {}"), schools())

        jdbc.update("UPDATE raw_amenities SET location = ST_Translate(location, 0.004, 0) WHERE external_id = 'other'")
        refine()
        assertEquals(refined + "other Rauchbeinschule {}", schools())

        // The last word has the file. A second run gives the same
        val corrections = arrayOf("s,other,school,school_types,primary;hauptschule,website", "s,other,school,is_private,false,", "s,nameless,school,hidden,false,exists", "s,nameless,school,name,Neue Schule,sign")
        repeat(2) { refine(*corrections) }
        assertEquals(refined + "nameless Neue Schule {}" + "other Rauchbeinschule {primary,hauptschule} f", schools())

        assertEquals("https://other.de", jdbc.queryForObject("SELECT website FROM schools WHERE external_id = 'other'", String::class.java))

        // A mistake in the file changes nothing
        val error = assertThrows<IllegalArgumentException> { refine("s,other,school,school_types,primry,") }
        assertEquals(true, error.message!!.contains("entry 1"))
        assertEquals(3, schools().size)
        assertEquals(4, jdbc.queryForObject("SELECT count(*) FROM raw_amenities", Int::class.java))
    }

    private val typesFromName = RefinementPlan(listOf(AssemblyLine(AmenityKind.SCHOOL).enrich(RefinedField.SCHOOL_TYPES, WhatTheSourceSays, SchoolTypeFromName())))

    @Test
    fun `every column that can be refined is in its view`(@TempDir folder: Path) {
        save(areas("A"))
        val at = jdbc.queryForObject("SELECT ST_Y(label_point), ST_X(label_point) FROM municipalities") { row, _ -> GeoPoint(row.getDouble(1), row.getDouble(2)) }
        val details = mapOf(AmenityKind.SCHOOL to SchoolDetails(emptySet(), null), AmenityKind.DOCTOR to DoctorDetails(emptySet()), AmenityKind.HOSPITAL to HospitalDetails(null, null, null, emptySet()))
        assertEquals(AmenityKind.entries.filter { it.details.isNotEmpty() }.toSet(), details.keys)
        val places = details.map { (kind, detail) -> Amenity("1", kind, null, null, at, null, detail) }
        JdbcAmenityStore(jdbc, transaction).save(AmenityExtract(date, null, places, 0), source)

        fun value(field: RefinedField) = field.allowed.lastOrNull() ?: if (field.type == ValueType.YES_NO) "true" else "7"
        val file = folder.resolve("corrections.csv")
        val lines = details.keys.flatMap { kind -> kind.columns.map { "s,1,${kind.name.lowercase()},${it.name.lowercase()},${value(it)}," } }
        Files.write(file, listOf("source_id,external_id,kind,field,value,reason") + lines)
        val store = JdbcRefinementStore(jdbc, transaction)
        RefineAmenities(RefinementPlan(details.keys.map { AssemblyLine(it) }, listOf(CorrectionsFromFile(file))), store).run()
        for (kind in details.keys) {
            val place = store.tryOut(RefineScope(kinds = setOf(AmenityKind.BAKERY))) { it.places(kind).all().single() }
            assertEquals(kind.columns.map { if (it.type == ValueType.LIST) "{${value(it)}}" else value(it) }, kind.columns.map { place[it] }, "$kind")
        }
        // A doctor must stay without a name, and a school has no beds
        for (wrong in listOf("s,1,doctor,name,Dr. A,", "s,1,school,beds,5,")) {
            Files.write(file, listOf("source_id,external_id,kind,field,value,reason", wrong))
            assertThrows<IllegalArgumentException> { RefineAmenities(RefinementPlan(details.keys.map { AssemblyLine(it) }, listOf(CorrectionsFromFile(file))), store).run() }
        }
    }

    @Test
    fun `every table has a quality metric`() {
        val tables = jdbc.queryForList("SELECT table_name FROM information_schema.tables WHERE table_schema = 'public'", String::class.java).toSet() -
            NOT_MEASURED - setOf("geography_columns", "geometry_columns") // views of PostGIS
        assertEquals(tables, QUALITY_CHECKS.map { it.table }.toSet())
        // All conditions are valid SQL, and an empty table is no error
        assertEquals(setOf<Double?>(null), JdbcQualityMeter(jdbc).measure().map { it.percent }.toSet())
    }

    @Test
    fun `measures how complete the data is`() {
        save(areas("A", "B"))
        val at = jdbc.queryForObject("SELECT ST_Y(label_point), ST_X(label_point) FROM municipalities LIMIT 1") { row, _ -> GeoPoint(row.getDouble(1), row.getDouble(2)) }
        val places = listOf(
            Amenity("1", AmenityKind.SCHOOL, "Grundschule", null, at, null, SchoolDetails(emptySet(), false)),
            Amenity("2", AmenityKind.SCHOOL, "Schillerschule", "Weg 1", at, null, SchoolDetails(emptySet(), null)),
            Amenity("3", AmenityKind.PLAYGROUND, null, null, at, null),
        )
        JdbcAmenityStore(jdbc, transaction).save(AmenityExtract(date, null, places, 0), source)
        RefineAmenities(typesFromName, JdbcRefinementStore(jdbc, transaction)).run()
        val values = JdbcQualityMeter(jdbc).measure().associate { listOf(it.key.table, it.key.group, it.key.field).joinToString(" ") to (it.filled to it.total) }
        assertEquals(listOf(0 to 2, 1 to 2), listOf("raw_schools  school_types", "schools  school_types").map(values::get))
        assertEquals(listOf(0 to 2, 1 to 2), listOf("raw_schools  complete", "schools  complete").map(values::get))
        assertEquals(listOf(1 to 2, 2 to 2), listOf("amenities school address", "amenities school complete").map(values::get))
        // A playground needs no name
        assertEquals(listOf(null, 1 to 1), listOf("amenities playground name", "amenities playground complete").map(values::get))
        assertEquals(0 to 2, values["municipalities  population"])
    }

    @Test
    fun `merges the same name within 50 m`() {
        save(areas("A"))
        val at = jdbc.queryForObject("SELECT ST_Y(label_point), ST_X(label_point) FROM municipalities", { row, _ -> GeoPoint(row.getDouble(1), row.getDouble(2)) })
        // 0.0001 degrees to the north are 11 m
        fun shop(id: String, name: String, north: Int, address: String? = null, kind: AmenityKind = AmenityKind.BAKERY) =
            Amenity(id, kind, name, address, GeoPoint(at.lat + north * 0.0001, at.lon), null, null)
        val shops = listOf(
            shop("point", "Berroth", 0), shop("building", "BERROTH", 3, "Weg 1"), shop("branch", "Berroth", 9), shop("other", "Ecker", 1),
            shop("cafe", "Berroth", 0, kind = AmenityKind.CAFE),
        )
        JdbcAmenityStore(jdbc, transaction).save(AmenityExtract(date, null, shops, 0), source)
        RefineAmenities(RefinementPlan(listOf(AmenityKind.BAKERY, AmenityKind.CAFE).map { AssemblyLine(it).resolve(MergeNearby()) }), JdbcRefinementStore(jdbc, transaction)).run()
        assertEquals(listOf("branch", "building", "cafe", "other"), jdbc.queryForList("SELECT external_id FROM amenities ORDER BY external_id", String::class.java))
        assertEquals(5, jdbc.queryForObject("SELECT count(*) FROM raw_amenities", Int::class.java))

        // Trying out steps leaves the findings as they are
        CheckSteps(typesFromName, JdbcRefinementStore(jdbc, transaction)).run()
        assertEquals(listOf("resolution merge_nearby"), jdbc.queryForList("SELECT stage || ' ' || step FROM amenity_refinements", String::class.java))
    }

    @Test
    fun `a second run waits for the first one`() {
        save(areas("A"))
        val at = jdbc.queryForObject("SELECT ST_Y(label_point), ST_X(label_point) FROM municipalities") { row, _ -> GeoPoint(row.getDouble(1), row.getDouble(2)) }
        val school = Amenity("1", AmenityKind.SCHOOL, "Grundschule", null, at, null, SchoolDetails(emptySet(), null))
        JdbcAmenityStore(jdbc, transaction).save(AmenityExtract(date, null, listOf(school), 0), source)
        val firstIsRunning = CountDownLatch(1)
        fun run() = RefineAmenities(typesFromName, JdbcRefinementStore(jdbc, transaction)).run(listener = object : RefiningListener {
            override fun lineFinished(result: TableResult) {
                firstIsRunning.countDown()
                Thread.sleep(500) // time for the second one to start
            }
        }).single().steps.single().findings
        val first = CompletableFuture.supplyAsync(::run)
        firstIsRunning.await(20, TimeUnit.SECONDS)
        val second = CompletableFuture.supplyAsync(::run)
        assertEquals(List(2) { mapOf(RefinedField.SCHOOL_TYPES to 1) }, listOf(first, second).map { it.get(20, TimeUnit.SECONDS) })
    }

    @Test
    fun `refines only one area`(@TempDir folder: Path) {
        save(areas("A", "B"))
        val points = jdbc.query("SELECT ST_Y(label_point), ST_X(label_point) FROM municipalities ORDER BY key") { row, _ -> GeoPoint(row.getDouble(1), row.getDouble(2)) }
        val places = points.mapIndexed { i, at -> Amenity("$i", AmenityKind.SCHOOL, "Schule $i", null, at, null, SchoolDetails(emptySet(), null)) }
        JdbcAmenityStore(jdbc, transaction).save(AmenityExtract(date, null, places, 0), source)
        val file = folder.resolve("corrections.csv")
        fun refine(name: String, vararg areas: String, kinds: Set<AmenityKind> = emptySet()) {
            Files.write(file, listOf("source_id,external_id,kind,field,value,reason", "s,0,school,name,$name,", "s,1,school,name,$name,"))
            RefineAmenities(RefinementPlan(listOf(AmenityKind.SCHOOL, AmenityKind.BAKERY).map { AssemblyLine(it) }, listOf(CorrectionsFromFile(file))), JdbcRefinementStore(jdbc, transaction)).run(RefineScope(areas.map(::AreaKey).toSet(), kinds))
        }
        fun names() = jdbc.queryForList("SELECT name FROM schools ORDER BY external_id", String::class.java)

        refine("first")
        assertEquals(listOf("first", "first"), names())
        refine("second", "08136001")
        assertEquals(listOf("first", "second"), names())
        refine("third", "08136000", "08136001")
        assertEquals(listOf("third", "third"), names())
        refine("fourth", "08136")
        assertEquals(listOf("fourth", "fourth"), names())
        refine("no school", kinds = setOf(AmenityKind.BAKERY))
        assertEquals(listOf("fourth", "fourth"), names())
        assertThrows<IllegalArgumentException> { refine("fifth", "08136001", "09") } // nothing there
        assertEquals(listOf("fourth", "fourth"), names())
    }

    @Test
    fun `distances are measured to the boundaries`() {
        save(areas("A", "B"))
        val distances = JdbcAreaDistances(JdbcClient.create(jdbc))
        val a = MunicipalityKey("08136000")
        val label = jdbc.queryForObject("SELECT ST_Y(label_point), ST_X(label_point) FROM municipalities WHERE key = '08136000'",
            { row, _ -> GeoPoint(row.getDouble(1), row.getDouble(2)) })
        val far = GeoPoint(label.lat + 1, label.lon) // about 111 km north
        assertEquals(listOf(0L, null, 111L), distances.toMunicipalityKm(listOf(a to label, MunicipalityKey("09999001") to label, a to far)).map { it?.let(Math::round) })
        assertEquals(setOf(a), distances.knownMunicipalities(setOf(a, MunicipalityKey("09999001"))))
        assertEquals(emptyList<Double?>(), distances.toMunicipalityKm(emptyList()))
    }

    @Test
    fun `runs are recorded`() {
        val log = JdbcImportRunLog(JdbcClient.create(jdbc))
        log.finish(log.start("areas", source), ImportResult(1, 2, 3, issues = listOf(ImportIssue("x", "odd"))))
        assertEquals("odd", jdbc.queryForObject("SELECT reason FROM import_issues", String::class.java))
        log.fail(log.start("population", source), "broken")
        assertEquals(
            listOf("ok 1 2 3 -", "failed - - - broken"),
            jdbc.queryForList("SELECT concat_ws(' ', result, coalesce(new::text, '-'), coalesce(changed::text, '-'), coalesce(missing::text, '-'), coalesce(error, '-')) FROM import_runs WHERE finished IS NOT NULL ORDER BY id", String::class.java),
        )
    }

    companion object {
        private val postgres = PostgreSQLContainer(DockerImageName.parse("postgis/postgis:16-3.4").asCompatibleSubstituteFor("postgres"))
        private val dataSource by lazy { DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password) }

        @BeforeAll
        @JvmStatic
        fun start() {
            postgres.start()
            Flyway.configure().dataSource(dataSource).load().migrate()
        }

        @AfterAll
        @JvmStatic
        fun stop() = postgres.stop()
    }
}
