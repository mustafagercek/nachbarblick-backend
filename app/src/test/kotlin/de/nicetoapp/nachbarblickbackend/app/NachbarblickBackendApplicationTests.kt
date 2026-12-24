package de.nicetoapp.nachbarblickbackend.app

import de.nicetoapp.nachbarblickbackend.domain.model.AreaKey
import de.nicetoapp.nachbarblickbackend.domain.model.QualityChange
import de.nicetoapp.nachbarblickbackend.domain.model.QualityKey
import de.nicetoapp.nachbarblickbackend.domain.model.QualityValue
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
    fun `reads the areas to refine`() {
        assertEquals(emptySet<AreaKey>(), parseRefineAreas(emptyList()))
        assertEquals(setOf(AreaKey("08136065"), AreaKey("08111")), parseRefineAreas(listOf("--area", "08136065,08111")))
        assertEquals(setOf(AreaKey("08")), parseRefineAreas(listOf("--area=08")))
        for (wrong in listOf(listOf("--area"), listOf("--area", "8136065"), listOf("--area", "Aalen"), listOf("08136065"), listOf("--area", ""))) {
            assertThrows<IllegalArgumentException> { parseRefineAreas(wrong) }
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
