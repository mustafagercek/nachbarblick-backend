package de.nicetoapp.nachbarblickbackend.app

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.AreaKey
import de.nicetoapp.nachbarblickbackend.domain.model.QualityChange
import de.nicetoapp.nachbarblickbackend.domain.model.QualityKey
import de.nicetoapp.nachbarblickbackend.domain.model.QualityValue
import de.nicetoapp.nachbarblickbackend.domain.model.RefineScope
import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField
import de.nicetoapp.nachbarblickbackend.domain.usecases.imports.RunImports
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

    @Test
    fun `starts, creates all tables and knows the importers`() {
        val tables = jdbc.sql("SELECT count(*) FROM pg_tables WHERE schemaname = 'public' AND tablename NOT IN ('spatial_ref_sys', 'flyway_schema_history')")
            .query(Int::class.java).single()
        assertEquals(21, tables)
        val error = assertThrows<IllegalArgumentException> { runImports.run(setOf("typo")) }
        assertEquals("Unknown: typo. There are: areas, population, wind_turbines, solar_parks, battery_storages, amenities, charging_stations, hospitals", error.message)
    }

    @Test
    fun `reads what to refine`() {
        fun scope(vararg args: String) = parseRefineTarget(args.toList()).scope
        assertEquals(RefineTarget(), parseRefineTarget(emptyList()))
        assertEquals(RefineScope(areas = setOf(AreaKey("08136065"), AreaKey("08"))), scope("08136065", "08"))
        assertEquals(RefineScope(setOf(AreaKey("08136")), setOf(AmenityKind.SCHOOL, AmenityKind.BAKERY)), scope("schools", "08136", "bakery"))
        assertEquals(RefineTarget(RefineScope(kinds = setOf(AmenityKind.SCHOOL)), RefinedField.SCHOOL_TYPES), parseRefineTarget(listOf("schools.school_types")))
        for (wrong in listOf(listOf("8136065"), listOf("Aalen"), listOf("schools.typo"), listOf("schools.name", "bakery"), listOf("--area", "08136"))) {
            assertThrows<IllegalArgumentException> { parseRefineTarget(wrong) }
        }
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
