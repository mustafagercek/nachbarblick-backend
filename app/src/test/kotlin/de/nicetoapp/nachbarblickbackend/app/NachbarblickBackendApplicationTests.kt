package de.nicetoapp.nachbarblickbackend.app

import de.nicetoapp.nachbarblickbackend.app.pipelines.Pipeline
import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.AreaKey
import de.nicetoapp.nachbarblickbackend.domain.model.QualityChange
import de.nicetoapp.nachbarblickbackend.domain.model.QualityKey
import de.nicetoapp.nachbarblickbackend.domain.model.QualityValue
import de.nicetoapp.nachbarblickbackend.domain.model.RefineScope
import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField
import de.nicetoapp.nachbarblickbackend.domain.model.Stage
import de.nicetoapp.nachbarblickbackend.domain.usecases.imports.BuildTables
import de.nicetoapp.nachbarblickbackend.domain.usecases.imports.RunImports
import de.nicetoapp.nachbarblickbackend.domain.usecases.imports.TablePipeline
import de.nicetoapp.nachbarblickbackend.domain.usecases.places.LineOverview
import de.nicetoapp.nachbarblickbackend.domain.usecases.places.StationOverview
import de.nicetoapp.nachbarblickbackend.domain.usecases.places.measurement.Agreement
import de.nicetoapp.nachbarblickbackend.domain.usecases.places.measurement.PlaceCount
import de.nicetoapp.nachbarblickbackend.domain.usecases.places.measurement.StepCheck
import de.nicetoapp.nachbarblickbackend.domain.usecases.places.measurement.TableResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.simple.JdbcClient
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName

@SpringBootTest
@Import(NachbarblickBackendApplicationTests.Database::class)
class NachbarblickBackendApplicationTests {

    @Autowired
    lateinit var jdbc: JdbcClient

    @Autowired
    lateinit var runImports: RunImports

    @Autowired
    lateinit var buildTables: BuildTables

    @Autowired
    lateinit var pipelines: List<Pipeline>

    @Test
    fun `starts, creates all tables and knows the importers`() {
        val tables = jdbc.sql("SELECT count(*) FROM pg_tables WHERE schemaname IN ('public', 'raw') AND tablename NOT IN ('spatial_ref_sys', 'flyway_schema_history')")
            .query(Int::class.java).single()
        assertEquals(29, tables)
        val error = assertThrows<IllegalArgumentException> { runImports.run(setOf("typo")) }
        assertEquals("Unknown: typo. There are: areas, population, wind_turbines, solar_parks, battery_storages, amenities, charging_stations, hospitals", error.message)
        assertEquals(BUILT_TABLES, buildTables.names)
    }

    @Test
    fun `pipelines name real tables, and what they need is downloaded`() {
        val real = jdbc.sql("SELECT tablename FROM pg_tables WHERE schemaname = 'public'").query(String::class.java).set()
        val steps = pipelines.flatMap { it.tables }
        assertEquals(emptySet<String>(), steps.map { it.table }.toSet() - pipelines.flatMap { it.downloads }.map { it.table }.toSet())
        assertEquals(emptySet<String>(), steps.map { it.importer }.filterIsInstance<TablePipeline<*>>().flatMap { it.to }.toSet() - real)
    }

    @Test
    fun `reads what to refine`() {
        fun scope(vararg args: String) = parseRefineTarget(args.toList()).scope
        assertEquals(RefineTarget(), parseRefineTarget(emptyList()))
        assertEquals(RefineScope(areas = setOf(AreaKey("08136065"), AreaKey("08"))), scope("08136065", "08"))
        assertEquals(RefineScope(setOf(AreaKey("08136")), setOf(AmenityKind.SCHOOL, AmenityKind.BAKERY)), scope("schools", "08136", "bakery"))
        assertEquals(RefineTarget(RefineScope(kinds = setOf(AmenityKind.SCHOOL)), RefinedField.SCHOOL_TYPES), parseRefineTarget(listOf("schools.school_types")))
        assertEquals(RefineTarget(tables = setOf("areas", "population")), parseRefineTarget(listOf("areas", "population")))
        assertEquals(listOf(true to true, false to false, false to true), listOf(emptyList(), listOf("areas"), listOf("schools")).map { parseRefineTarget(it) }.map { it.isAll to it.hasPlaces })
        for (wrong in listOf(listOf("areas", "08"), listOf("8136065"), listOf("Aalen"), listOf("schools.typo"), listOf("schools.name", "bakery"), listOf("--area", "08136"))) {
            assertThrows<IllegalArgumentException> { parseRefineTarget(wrong) }
        }
    }

    @Test
    fun `sums up what refining did`() {
        fun count(total: Int, types: Int, private: Int) = PlaceCount(total, mapOf(RefinedField.SCHOOL_TYPES to types, RefinedField.IS_PRIVATE to private))
        fun step(name: String, column: RefinedField?, before: PlaceCount, after: PlaceCount, new: Int, right: Agreement?) = StepCheck(
            AmenityKind.SCHOOL, if (column == null) Stage.CLEANING else Stage.ENRICHMENT, name, column, true, mapOf(RefinedField.HIDDEN to 1), before, after,
            if (new > 0) mapOf(RefinedField.SCHOOL_TYPES to new) else emptyMap(), emptyMap(), if (right == null) emptyMap() else mapOf(RefinedField.SCHOOL_TYPES to right), emptyList(),
        )
        val (start, filtered, filled) = listOf(count(100, 10, 5), count(80, 10, 5), count(80, 40, 5))
        val table = TableResult(
            AmenityKind.SCHOOL, start,
            listOf(
                step("no_real_school", null, start, filtered, 0, null),
                step("school_types_from_name", RefinedField.SCHOOL_TYPES, filtered, filled, 30, Agreement(19, emptyList(), listOf("a"))),
            ),
        )
        /** What the logger prints for this line, without the spaces for the columns */
        fun log(table: TableResult, vararg stations: StationOverview): List<String> = buildList {
            val line = LineOverview(table.kind, stations.toList())
            with(RefiningLogger(examples = false) { add(it.trim().replace(Regex(" +"), " ")) }) {
                configured(listOf(line, LineOverview(AmenityKind.BAKERY, emptyList())))
                lineStarted(line, 1, 12, mapOf("osm" to table.before.total))
                table.steps.groupBy { it.stage }.forEach { (stage, steps) -> stageFinished(stage, steps) }
                lineFinished(table)
            }
        }
        val cleaning = StationOverview(Stage.CLEANING, null, listOf("no_real_school"))
        val types = StationOverview(Stage.ENRICHMENT, RefinedField.SCHOOL_TYPES, listOf("source", "from_name"))
        assertEquals(
            listOf(
                "Assembly lines: raw rows -> cleaning -> enrichment -> finished rows",
                "school", "2 cleaning no_real_school", "3 enrichment school_types: source > from_name", "bakery", "nothing to do", "a > b: b is only asked if a has no answer",
                "[ 1/12] school", "1 intake 100 rows osm 100", "2 cleaning 100 -> 80 no_real_school -20", "3 enrichment 12.5 % -> 50.0 % school_types: from_name +30 (95.0 % right)",
                "= result 100 -> 80 rows", "10.0 % -> 50.0 % school_types", "done in 0 s",
            ),
            log(table, cleaning, types),
        )
        // One station needs only one line
        assertEquals("[ 1/12] school 100 -> 80 cleaning: no_real_school -20", log(table.copy(steps = table.steps.take(1)), cleaning).last())
        assertEquals("[ 1/12] school 100 -> 100 nothing to change", log(table.copy(steps = emptyList()), cleaning).last())
        assertEquals(listOf("No warnings"), advice(listOf(table), all = true))
    }

    @Test
    fun `describes the data quality`() {
        fun value(total: Int, filled: Int) = QualityValue(QualityKey("amenities", "bakery", "name"), total, filled)
        assertEquals("amenities bakery name: 25.0 % -> 50.0 % (2 of 4, before 1 of 4)", describe(QualityChange(value(4, 2), value(4, 1))))
        assertEquals("amenities bakery name: 50.0 % (2 of 4)", describe(QualityChange(value(4, 2), null)))
        assertEquals("amenities bakery name: no data (0 of 0)", describe(QualityChange(value(0, 0), null)))
    }

    @Test
    fun `reads the import options`() {
        assertEquals(ImportOptions(), parseImportOptions(emptyList()))
        assertEquals(ImportOptions(setOf("areas", "population")), parseImportOptions(listOf("--only", "areas,population")))
        assertEquals(ImportOptions(setOf("areas"), fresh = true), parseImportOptions(listOf("--fresh", "--only=areas")))
        assertEquals(ImportOptions(setOf("areas"), rawOnly = true), parseImportOptions(listOf("--raw-only", "--only", "areas")))
        for (wrong in listOf(listOf("--onyl", "areas"), listOf("--only"), listOf("--only="), listOf("areas"))) {
            assertThrows<IllegalArgumentException> { parseImportOptions(wrong) }
        }
    }

    @TestConfiguration
    class Database {
        @Bean
        @ServiceConnection
        fun postgres() = PostgreSQLContainer(DockerImageName.parse("postgis/postgis:16-3.4").asCompatibleSubstituteFor("postgres"))
    }
}
