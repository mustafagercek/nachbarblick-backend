package de.nicetoapp.nachbarblickbackend.pipelines.shared

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.AreaKey
import de.nicetoapp.nachbarblickbackend.domain.model.ChargingDetails
import de.nicetoapp.nachbarblickbackend.domain.model.DistrictKey
import de.nicetoapp.nachbarblickbackend.domain.model.DistrictStatus
import de.nicetoapp.nachbarblickbackend.domain.model.DistrictType
import de.nicetoapp.nachbarblickbackend.domain.model.DoctorDetails
import de.nicetoapp.nachbarblickbackend.domain.model.EnergyProjectStatus
import de.nicetoapp.nachbarblickbackend.domain.model.GeoPoint
import de.nicetoapp.nachbarblickbackend.domain.model.HospitalDetails
import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityKey
import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityType
import de.nicetoapp.nachbarblickbackend.domain.model.PlugType
import de.nicetoapp.nachbarblickbackend.domain.model.SchoolDetails
import de.nicetoapp.nachbarblickbackend.domain.model.SchoolType
import de.nicetoapp.nachbarblickbackend.domain.model.SolarKind
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.domain.model.StateKey
import de.nicetoapp.nachbarblickbackend.pipelines.areas.database.JdbcAreaDistances
import de.nicetoapp.nachbarblickbackend.pipelines.areas.database.JdbcAreaStore
import de.nicetoapp.nachbarblickbackend.pipelines.areas.model.AreaShapes
import de.nicetoapp.nachbarblickbackend.pipelines.areas.model.Areas
import de.nicetoapp.nachbarblickbackend.pipelines.areas.model.DistrictData
import de.nicetoapp.nachbarblickbackend.pipelines.areas.model.MunicipalityData
import de.nicetoapp.nachbarblickbackend.pipelines.energy.database.solarProjectStore
import de.nicetoapp.nachbarblickbackend.pipelines.energy.database.storageProjectStore
import de.nicetoapp.nachbarblickbackend.pipelines.energy.database.windProjectStore
import de.nicetoapp.nachbarblickbackend.pipelines.energy.model.EnergyProject
import de.nicetoapp.nachbarblickbackend.pipelines.energy.model.Plant
import de.nicetoapp.nachbarblickbackend.pipelines.energy.model.SolarDetails
import de.nicetoapp.nachbarblickbackend.pipelines.energy.model.StorageDetails
import de.nicetoapp.nachbarblickbackend.pipelines.energy.model.WindDetails
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.AssemblyLine
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.CheckSteps
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.RefineAmenities
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.RefinementPlan
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.RefiningListener
import de.nicetoapp.nachbarblickbackend.pipelines.places.database.JdbcIntake
import de.nicetoapp.nachbarblickbackend.pipelines.places.database.JdbcIntakeStore
import de.nicetoapp.nachbarblickbackend.pipelines.places.database.JdbcRefinementStore
import de.nicetoapp.nachbarblickbackend.pipelines.places.measurement.TableResult
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.Amenity
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefineScope
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinedField
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.ValueType
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.columns
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.details
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.table
import de.nicetoapp.nachbarblickbackend.pipelines.places.sources.CorrectionsFromFile
import de.nicetoapp.nachbarblickbackend.pipelines.places.sources.OsmAmenitySource
import de.nicetoapp.nachbarblickbackend.pipelines.places.sources.OsmRegion
import de.nicetoapp.nachbarblickbackend.pipelines.schools.steps.HideNoRealSchools
import de.nicetoapp.nachbarblickbackend.pipelines.schools.steps.SchoolTypeFromName
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.enrichment.WhatTheSourceSays
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.resolution.MergeNearby
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.resolution.MergeNested
import de.nicetoapp.nachbarblickbackend.pipelines.population.database.JdbcPopulationStore
import de.nicetoapp.nachbarblickbackend.pipelines.population.model.PopulationCount
import de.nicetoapp.nachbarblickbackend.pipelines.quality.JdbcQualityMeter
import de.nicetoapp.nachbarblickbackend.pipelines.quality.NOT_MEASURED
import de.nicetoapp.nachbarblickbackend.pipelines.quality.QUALITY_CHECKS
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.locationtech.jts.io.WKBReader
import org.locationtech.jts.io.WKBWriter
import org.locationtech.jts.io.WKTReader
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.jdbc.support.JdbcTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.DefaultTransactionDefinition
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
    private val source = Source("osm", "S", "https://example.org", "free", "S")
    private val date = LocalDate.of(2025, 12, 31)
    private val jdbc = JdbcTemplate(dataSource)
    private val transaction = TransactionTemplate(JdbcTransactionManager(dataSource))
    private val areaStore = JdbcAreaStore(jdbc, transaction)
    private val populationStore = JdbcPopulationStore(jdbc, transaction)

    @BeforeEach
    fun clean() {
        jdbc.execute("TRUNCATE sources, districts, raw.bkg_areas, raw.osm_places, raw.bnetza_charging_units, raw.klinikatlas_hospitals, raw.kultus_schools CASCADE")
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
        names.mapIndexed { i, name -> MunicipalityData(MunicipalityKey("0813600$i"), name, type, "5.123".toBigDecimal(), shapes(580_000 + i * 1000), shapes(580_000 + i * 1000).labelPoint!!) },
    )

    private fun save(areas: Areas) = areaStore.save(areas) { DistrictStatus.ACTIVE }.let { Triple(it.new, it.changed, it.missing) }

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
            Areas(it.dataDate, it.districts, it.municipalities + MunicipalityData(MunicipalityKey("09999001"), "No district", MunicipalityType.TOWN, null, shapes(1000), shapes(1000).labelPoint!!))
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
            populationStore.save(counts.map { PopulationCount(it.first, date, it.second) }).let { Triple(it.new, it.changed, it.missing) }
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
    fun `stores can save several times in one transaction, as in a dry run`() {
        val nested = TransactionTemplate(transaction.transactionManager!!, DefaultTransactionDefinition(TransactionDefinition.PROPAGATION_NESTED))
        fun rows() = listOf("municipalities", "population", "energy_projects").map { jdbc.queryForObject("SELECT count(*) FROM $it", Int::class.java) }
        val a = MunicipalityKey("08136000")
        transaction.execute { all ->
            repeat(2) {
                JdbcAreaStore(jdbc, nested).save(areas("A", "B")) { DistrictStatus.ACTIVE }
                JdbcPopulationStore(jdbc, nested).save(listOf(PopulationCount(a, date, 1)))
                assertThrows<DataAccessException> { JdbcPopulationStore(jdbc, nested).save(listOf(PopulationCount(MunicipalityKey("09999001"), date, 1))) }
                windProjectStore(jdbc, nested).save(listOf(project("w", turbine("1")).copy(municipality = a)), source)
                solarProjectStore(jdbc, nested).save(emptyList(), source)
            }
            assertEquals(listOf(2, 1, 1), rows())
            all.setRollbackOnly()
        }
        assertEquals(listOf(0, 0, 0), rows())
    }

    @Test
    fun `fresh replaces everything, but an error keeps the old data`() {
        save(areas("A", "B"))
        val a = MunicipalityKey("08136000")
        populationStore.save(listOf(PopulationCount(a, date, 1)))
        save(project("old", turbine("1")))

        val unknown = MunicipalityKey("09999001")
        assertThrows<DataAccessException> { populationStore.save(listOf(PopulationCount(unknown, date, 1)), fresh = true) }
        assertThrows<DataAccessException> { windStore.save(listOf(project("x").copy(municipality = unknown)), source, fresh = true) }
        assertEquals(1, windStore.count())
        assertEquals(1, jdbc.queryForObject("SELECT total FROM population", Int::class.java))

        assertEquals(ImportResult(1, 0, 0), populationStore.save(listOf(PopulationCount(a, date.minusYears(1), 2)), fresh = true))
        assertEquals(ImportResult(1, 0, 0), windStore.save(listOf(project("new", turbine("1"))), source, fresh = true))
        assertEquals(listOf("new"), jdbc.queryForList("SELECT external_id FROM energy_projects", String::class.java))
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM population", Int::class.java))
    }

    @Test
    fun `raw tables keep the original values and what is gone`() {
        save(areas("A", "B"))
        val store = JdbcRawStore(jdbc, transaction)
        fun record(id: String, name: String, at: GeoPoint? = GeoPoint(48.0, 10.0)) = RawRecord(id, mapOf("shop" to "bakery", "name" to name), at, null, date)
        fun save(vararg records: RawRecord, fresh: Boolean = false) =
            store.save(RawExtract(date, records.toList(), 0), "raw.osm_places", fresh).let { Triple(it.new, it.changed, it.missing) }
        val name = "\"Zum, {Löwen}\" \\ 'x'"
        assertEquals(Triple(2, 0, 0), save(record("n1", name), record("n2", "B", at = null)))
        assertEquals(Triple(0, 0, 0), save(record("n1", name), record("n2", "B", at = null)))
        assertEquals(listOf(name, "B"), jdbc.queryForList("SELECT data->>'name' FROM raw.osm_places ORDER BY external_id", String::class.java))
        assertEquals(Triple(0, 1, 1), save(record("n1", "Neu")))
        assertEquals(1, store.count("raw.osm_places"))
        assertEquals(Triple(0, 1, 0), save(record("n1", "Neu"), record("n2", "B", at = null)))
        assertEquals(Triple(1, 0, 0), save(record("n3", "C"), fresh = true))
    }

    @Test
    fun `raw shapes keep the coordinates of the source`() {
        val shape = shapes(580_000).boundary
        val store = JdbcRawStore(jdbc, transaction)
        store.save(RawExtract(date, listOf(RawRecord("vg250_gem:1", mapOf("GEN" to ""), null, shape, date))), "raw.bkg_areas")
        val read = store.read("raw.bkg_areas").single()
        fun wkt(shape: Shape) = WKBReader().read(shape.wkb).toText() // the order of the bytes can differ
        assertEquals(listOf(wkt(shape), 25832, null, mapOf("GEN" to ""), date), listOf(wkt(read.area!!), read.area!!.srid, read.location, read.values, read.lastEdited))
    }

    @Test
    fun `the intake makes places of raw entries without a download`() {
        save(areas("A", "B"))
        val (a, b) = jdbc.query("SELECT ST_Y(label_point), ST_X(label_point) FROM municipalities ORDER BY key") { row, _ -> GeoPoint(row.getDouble(1), row.getDouble(2)) }
        val raw = JdbcRawStore(jdbc, transaction)
        fun record(id: String, at: GeoPoint?, vararg tags: Pair<String, String>) = RawRecord(id, mapOf(*tags), at, null, date)
        fun import(vararg records: RawRecord) = raw.save(RawExtract(date, records.toList(), 0), "raw.osm_places")
        val school = record("w1", a, "amenity" to "school", "name" to "Grundschule", "school:de" to "Grundschule")
        val cafe = record("n1", b, "shop" to "bakery", "amenity" to "cafe", "name" to "Löwen")
        import(school, cafe, record("n8", null, "shop" to "bakery"), record("n9", GeoPoint(0.0, 0.0), "shop" to "bakery"))

        val store = JdbcRefinementStore(jdbc, transaction, JdbcIntake(jdbc, transaction, listOf(OsmAmenitySource(Downloads(), OsmRegion.BADEN_WUERTTEMBERG))))
        fun refine(vararg areas: String) = RefineAmenities(RefinementPlan(AmenityKind.entries.map { AssemblyLine(it).intake(source) }), store).run(RefineScope(areas.map(::AreaKey).toSet()))
        fun places() = jdbc.queryForList("SELECT concat_ws(' ', id, external_id, kind, municipality_key, name) FROM intake.refined_amenities ORDER BY id", String::class.java)
        assertEquals(emptyList<String>(), places())
        refine()
        val first = places()
        assertEquals(
            listOf("n1 bakery 08136001 Löwen", "n1 cafe 08136001 Löwen", "w1 school 08136000 Grundschule"), first.map { it!!.substringAfter(' ') }.sorted(),
        )
        assertEquals("{primary}", jdbc.queryForObject("SELECT school_types::text FROM schools", String::class.java))
        refine()
        assertEquals(first, places()) // also the same ids
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM source_coverage WHERE last_fetched IS NOT NULL", Int::class.java))

        // Trying out steps leaves everything as it is. One area leaves the others as they are
        import(record("w1", a, "amenity" to "school", "name" to "Neu"), record("n1", b, "shop" to "bakery", "name" to "Neu"))
        CheckSteps(typesFromName, store).run()
        assertEquals(first, places())
        refine("08136001")
        assertEquals(listOf("n1 bakery 08136001 Neu", "w1 school 08136000 Grundschule"), places().map { it!!.substringAfter(' ') }.sorted())
        refine()
        assertEquals(listOf("n1 bakery 08136001 Neu", "w1 school 08136000 Neu"), places().map { it!!.substringAfter(' ') }.sorted())

        // After scripts/public/clear.sh the raw data is enough, also for the source itself
        jdbc.execute("TRUNCATE sources, districts CASCADE")
        areaStore.save(areas("A", "B")) { DistrictStatus.ACTIVE }
        refine()
        assertEquals(listOf("n1 bakery 08136001 Neu", "w1 school 08136000 Neu"), places().map { it!!.substringAfter(' ') }.sorted())
        // Only tables that have places
        assertEquals(listOf("bakeries osm", "schools osm"), tableSources())
    }

    private fun tableSources() = jdbc.queryForList("SELECT table_name || ' ' || source_id FROM table_sources ORDER BY 1", String::class.java)

    @Test
    fun `a table can have several sources, old ones are forgotten`() {
        val store = JdbcSourceStore(JdbcClient.create(jdbc))
        val (a, b, c) = listOf("a", "b", "c").map { source.copy(id = it).also(store::save) }
        listOf(a, b, b).forEach { store.addToTable("population", it, setOf("a", "b")) }
        store.addToTable("districts", a, setOf("a"))
        assertEquals(listOf("districts a", "population a", "population b"), tableSources())
        store.addToTable("population", c, setOf("b", "c"))
        assertEquals(listOf("districts a", "population b", "population c"), tableSources())
        save(areas("A"))
        assertEquals(listOf("municipalities"), store.tablesWithoutSource())
        store.addToTable("municipalities", a, setOf("a"))
        assertEquals(emptyList<String>(), store.tablesWithoutSource())
        assertThrows<DataAccessException> { store.addToTable("population", source.copy(id = "unknown"), setOf("b", "c", "unknown")) }
    }

    @Test
    fun `places get their municipality, and each source has its own`() {
        save(areas("A", "B"))
        val (a, b) = jdbc.query("SELECT ST_Y(label_point), ST_X(label_point) FROM municipalities ORDER BY key") { row, _ -> GeoPoint(row.getDouble(1), row.getDouble(2)) }
        val store = JdbcIntakeStore(jdbc, transaction)
        fun place(id: String, kind: AmenityKind, at: GeoPoint, name: String? = "\"Zum, Löwen\"") = Amenity(id, kind, name, "Weg 1", at, date)
        val doctor = place("w1", AmenityKind.DOCTOR, b, name = null)
        fun saved() = jdbc.queryForList("SELECT concat_ws(' ', source_id, external_id, kind, municipality_key, name, address, last_edited) FROM intake.amenities ORDER BY 1", String::class.java)

        assertEquals(3, store.save(listOf(place("n1", AmenityKind.BAKERY, a), place("n1", AmenityKind.CAFE, a), doctor, place("n9", AmenityKind.CAFE, GeoPoint(0.0, 0.0))), source))
        assertEquals(
            listOf("osm n1 bakery 08136000 \"Zum, Löwen\" Weg 1 2025-12-31", "osm n1 cafe 08136000 \"Zum, Löwen\" Weg 1 2025-12-31", "osm w1 doctor 08136001 Weg 1 2025-12-31"), saved(),
        )
        val other = source.copy(id = "other").also(JdbcSourceStore(JdbcClient.create(jdbc))::save)
        store.save(listOf(place("n1", AmenityKind.BAKERY, a)), other)
        assertEquals(2, store.save(listOf(place("n1", AmenityKind.BAKERY, a, name = "Neu"), doctor), source, StateKey("08")))
        assertEquals(listOf("osm n1 bakery", "osm w1 doctor", "other n1 bakery"), saved().map { it!!.split(" ").take(3).joinToString(" ") })
        // Nothing in the state: refused, the old places stay. The database refuses names of doctors as well
        assertThrows<SuspiciousImport> { store.save(listOf(place("n1", AmenityKind.BAKERY, a)), source, StateKey("09")) }
        assertThrows<DataAccessException> { jdbc.update("UPDATE intake.amenities SET name = 'Dr. Erika Beispiel' WHERE kind = 'doctor'") }
        assertEquals(3, saved().size)
    }

    /** Fills the finished tables, without any step */
    private fun finish() = JdbcRefinementStore(jdbc, transaction).rebuild(RefineScope()) {}

    private fun takeIn(places: List<Amenity>) = JdbcIntakeStore(jdbc, transaction).save(places, source)

    @Test
    fun `charging stations keep their details`() {
        save(areas("A"))
        val at = jdbc.queryForObject("SELECT ST_Y(label_point), ST_X(label_point) FROM municipalities") { row, _ -> GeoPoint(row.getDouble(1), row.getDouble(2)) }
        fun save(details: ChargingDetails) = takeIn(listOf(Amenity("1", AmenityKind.CHARGING_STATION, "A", null, at, null, details))).also { finish() }
        fun saved() = jdbc.queryForList("SELECT concat_ws(' ', max_power_kw, charging_points, fast_charging, plug_types, operating_since) FROM charging_stations", String::class.java)
        save(ChargingDetails(22.0, 2, setOf(PlugType.TYPE_2), null))
        assertEquals(listOf("22 2 f {type_2}"), saved())
        save(ChargingDetails(150.0, 4, setOf(PlugType.TYPE_2, PlugType.CCS), date))
        assertEquals(listOf("150 4 t {type_2,ccs} 2025-12-31"), saved())
    }

    @Test
    fun `schools, doctors and hospitals keep their details`() {
        save(areas("A", "B"))
        val at = jdbc.queryForObject("SELECT ST_Y(label_point), ST_X(label_point) FROM municipalities ORDER BY key LIMIT 1") { row, _ -> GeoPoint(row.getDouble(1), row.getDouble(2)) }
        fun save(isPrivate: Boolean?) = takeIn(
                listOf(
                    Amenity("1", AmenityKind.SCHOOL, "A", null, at, null, SchoolDetails(setOf(SchoolType.GYMNASIUM, SchoolType.PRIMARY), isPrivate)),
                    Amenity("2", AmenityKind.DOCTOR, null, null, at, null, DoctorDetails(emptySet())),
                    Amenity("3", AmenityKind.HOSPITAL, "C", null, at, null, HospitalDetails(300, 2, null, setOf("Hals-, \"Nasen\"", "Augen"))),
                    Amenity("4", AmenityKind.BAKERY, "D", null, at, null),
                ),
        )
        fun row(sql: String) = jdbc.queryForObject(sql, String::class.java)

        assertEquals(4, save(isPrivate = null))
        assertEquals("{primary,gymnasium}", row("SELECT concat_ws(' ', school_types, is_private) FROM intake.schools"))
        save(isPrivate = true)
        assertEquals("{primary,gymnasium} t", row("SELECT concat_ws(' ', school_types, is_private) FROM intake.schools"))
        assertEquals("{}", row("SELECT specialties::text FROM intake.doctors"))
        finish()
        for ((table, id) in listOf("schools" to "1", "doctors" to "2", "hospitals" to "3", "bakeries" to "4")) {
            assertEquals(id, row("SELECT external_id FROM $table"))
        }
        assertEquals("300 2 2 Hals-, \"Nasen\"", row("SELECT concat_ws(' ', beds, emergency_level, children_emergency_level, cardinality(departments), departments[2]) FROM intake.hospitals"))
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
        fun import() = takeIn(
            listOf(
                school("grounds", "Klösterleschule Grundschule", area = outline(0.001)), school("building", "Klösterleschule", "Weg 1"),
                school("nameless", null), school("other", "Rauchbeinschule"),
            ),
        )
        assertEquals(4, import())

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

        jdbc.update("UPDATE intake.amenities SET location = ST_Translate(location, 0.004, 0) WHERE external_id = 'other'")
        refine()
        assertEquals(refined + "other Rauchbeinschule {}", schools())

        // The last word has the file. A second run gives the same
        val corrections = arrayOf("osm,other,school,school_types,primary;hauptschule,website", "osm,other,school,is_private,false,", "osm,nameless,school,hidden,false,exists", "osm,nameless,school,name,Neue Schule,sign")
        repeat(2) { refine(*corrections) }
        assertEquals(refined + "nameless Neue Schule {}" + "other Rauchbeinschule {primary,hauptschule} f", schools())

        assertEquals("https://other.de", jdbc.queryForObject("SELECT website FROM schools WHERE external_id = 'other'", String::class.java))

        // A mistake in the file changes nothing
        val error = assertThrows<IllegalArgumentException> { refine("osm,other,school,school_types,primry,") }
        assertEquals(true, error.message!!.contains("entry 1"))
        assertEquals(3, schools().size)
        assertEquals(4, jdbc.queryForObject("SELECT count(*) FROM intake.amenities", Int::class.java))
    }

    private val typesFromName = RefinementPlan(listOf(AssemblyLine(AmenityKind.SCHOOL).enrich(RefinedField.SCHOOL_TYPES, WhatTheSourceSays, SchoolTypeFromName())))

    @Test
    fun `every column that can be refined is in its view`(@TempDir folder: Path) {
        save(areas("A"))
        val at = jdbc.queryForObject("SELECT ST_Y(label_point), ST_X(label_point) FROM municipalities") { row, _ -> GeoPoint(row.getDouble(1), row.getDouble(2)) }
        val details = mapOf(AmenityKind.SCHOOL to SchoolDetails(emptySet(), null), AmenityKind.DOCTOR to DoctorDetails(emptySet()), AmenityKind.HOSPITAL to HospitalDetails(null, null, null, emptySet()))
        assertEquals(AmenityKind.entries.filter { it.details.isNotEmpty() }.toSet(), details.keys)
        val places = details.map { (kind, detail) -> Amenity("1", kind, null, null, at, null, detail) }
        takeIn(places)

        fun value(field: RefinedField) = field.allowed.lastOrNull() ?: if (field.type == ValueType.YES_NO) "true" else "7"
        val file = folder.resolve("corrections.csv")
        val lines = details.keys.flatMap { kind -> kind.columns.map { "osm,1,${kind.name.lowercase()},${it.name.lowercase()},${value(it)}," } }
        Files.write(file, listOf("source_id,external_id,kind,field,value,reason") + lines)
        val store = JdbcRefinementStore(jdbc, transaction)
        RefineAmenities(RefinementPlan(details.keys.map { AssemblyLine(it) }, listOf(CorrectionsFromFile(file))), store).run()
        for (kind in details.keys) {
            val place = store.tryOut(RefineScope(kinds = setOf(AmenityKind.BAKERY))) { it.places(kind).all().single() }
            assertEquals(kind.columns.map { if (it.type == ValueType.LIST) "{${value(it)}}" else value(it) }, kind.columns.map { place[it] }, "$kind")
        }
        // A doctor must stay without a name, and a school has no beds
        for (wrong in listOf("osm,1,doctor,name,Dr. A,", "osm,1,school,beds,5,")) {
            Files.write(file, listOf("source_id,external_id,kind,field,value,reason", wrong))
            assertThrows<IllegalArgumentException> { RefineAmenities(RefinementPlan(details.keys.map { AssemblyLine(it) }, listOf(CorrectionsFromFile(file))), store).run() }
        }
    }

    @Test
    fun `the refined part can be created again`() {
        save(areas("A"))
        val at = jdbc.queryForObject("SELECT ST_Y(label_point), ST_X(label_point) FROM municipalities") { row, _ -> GeoPoint(row.getDouble(1), row.getDouble(2)) }
        val school = Amenity("1", AmenityKind.SCHOOL, "Grundschule", null, at, null, SchoolDetails(emptySet(), null))
        takeIn(listOf(school))
        fun refine() = RefineAmenities(typesFromName, JdbcRefinementStore(jdbc, transaction)).run()
        fun types() = jdbc.queryForObject("SELECT school_types::text FROM schools", String::class.java)
        refine()
        assertEquals("{primary}", types())
        // Like Flyway after a change in the file
        for (file in listOf("R__places.sql", "R__refined.sql")) jdbc.execute(javaClass.getResource("/db/migration/$file")!!.readText())
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM schools", Int::class.java))
        takeIn(listOf(school))
        refine()
        assertEquals("{primary}", types())
    }

    @Test
    fun `every table has a quality metric`() {
        val tables = jdbc.queryForList("SELECT CASE table_schema WHEN 'public' THEN '' ELSE table_schema || '.' END || table_name FROM information_schema.tables WHERE table_schema IN ('public', 'raw', 'intake')", String::class.java).toSet() -
            NOT_MEASURED - setOf("geography_columns", "geometry_columns") // views of PostGIS
        assertEquals(emptySet<String>(), AmenityKind.entries.map { it.table }.toSet() - tables)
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
        takeIn(places)
        RefineAmenities(typesFromName, JdbcRefinementStore(jdbc, transaction)).run()
        val values = JdbcQualityMeter(jdbc).measure().associate { listOf(it.key.table, it.key.group, it.key.field).joinToString(" ") to (it.filled to it.total) }
        assertEquals(listOf(0 to 2, 1 to 2), listOf("intake.schools  school_types", "schools  school_types").map(values::get))
        assertEquals(listOf(0 to 2, 1 to 2), listOf("intake.schools  complete", "schools  complete").map(values::get))
        assertEquals(listOf(1 to 2, 2 to 2), listOf("schools  address", "schools  name").map(values::get))
        // A playground needs no name
        assertEquals(listOf(null, 1 to 1), listOf("playgrounds  name", "playgrounds  complete").map(values::get))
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
        takeIn(shops)
        RefineAmenities(RefinementPlan(listOf(AmenityKind.BAKERY, AmenityKind.CAFE).map { AssemblyLine(it).resolve(MergeNearby()) }), JdbcRefinementStore(jdbc, transaction)).run()
        assertEquals(listOf("branch", "building", "cafe", "other"), jdbc.queryForList("SELECT external_id FROM intake.refined_amenities ORDER BY external_id", String::class.java))
        assertEquals(5, jdbc.queryForObject("SELECT count(*) FROM intake.amenities", Int::class.java))
        // Each type has its own table. What is a duplicate now also leaves it
        fun bakeries() = jdbc.queryForList("SELECT external_id FROM bakeries ORDER BY 1", String::class.java)
        assertEquals(listOf("branch", "building", "other"), bakeries())
        assertEquals("cafe", jdbc.queryForObject("SELECT external_id FROM cafes", String::class.java))

        // Trying out steps leaves the findings as they are
        CheckSteps(typesFromName, JdbcRefinementStore(jdbc, transaction)).run()
        assertEquals(listOf("resolution merge_nearby"), jdbc.queryForList("SELECT stage || ' ' || step FROM intake.amenity_refinements", String::class.java))
    }

    @Test
    fun `a second run waits for the first one`() {
        save(areas("A"))
        val at = jdbc.queryForObject("SELECT ST_Y(label_point), ST_X(label_point) FROM municipalities") { row, _ -> GeoPoint(row.getDouble(1), row.getDouble(2)) }
        val school = Amenity("1", AmenityKind.SCHOOL, "Grundschule", null, at, null, SchoolDetails(emptySet(), null))
        takeIn(listOf(school))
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
        takeIn(places)
        val file = folder.resolve("corrections.csv")
        fun refine(name: String, vararg areas: String, kinds: Set<AmenityKind> = emptySet()) {
            Files.write(file, listOf("source_id,external_id,kind,field,value,reason", "osm,0,school,name,$name,", "osm,1,school,name,$name,"))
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
        val log = JdbcImportRunLog(JdbcClient.create(jdbc), "download")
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
