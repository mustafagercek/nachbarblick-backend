package de.nicetoapp.nachbarblickbackend.pipelines.energy

import de.nicetoapp.nachbarblickbackend.domain.model.EnergyProjectStatus
import de.nicetoapp.nachbarblickbackend.domain.model.GeoPoint
import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityKey
import de.nicetoapp.nachbarblickbackend.domain.model.SolarKind
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.pipelines.areas.AreaDistances
import de.nicetoapp.nachbarblickbackend.pipelines.energy.RegisteredPlant.Phase
import de.nicetoapp.nachbarblickbackend.pipelines.places.details
import de.nicetoapp.nachbarblickbackend.pipelines.shared.ImportResult
import de.nicetoapp.nachbarblickbackend.pipelines.shared.SuspiciousImport
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.LocalDate

class BuildEnergyProjectsTest {
    private var saved: List<EnergyProject<WindDetails>>? = null
    private var known = 0

    // In these tests the latitude simply is the distance in km
    private val distances = object : AreaDistances {
        override fun toMunicipalityKm(points: List<Pair<MunicipalityKey, GeoPoint>>) = points.map { it.second.lat }
        override fun knownMunicipalities(keys: Set<MunicipalityKey>) = keys.filter { it.value != "08136999" }.toSet()
    }
    private val store = object : EnergyProjectStore<WindDetails> {
        override fun count() = known
        override fun save(projects: List<EnergyProject<WindDetails>>, source: Source, fresh: Boolean) =
            ImportResult(projects.size, 0, 0).also { saved = projects }
    }

    private fun turbine(
        id: String, park: String? = "Park", phase: Phase = Phase.PLANNED, approved: Boolean = false,
        municipality: String = "08136001", km: Double = 0.0, power: Double = 3.0, start: String? = null,
    ) = RegisteredPlant(
        Plant(id, MunicipalityKey(municipality), GeoPoint(km, 10.0), power, WindDetails(149.0, 136.0)),
        phase, approved, park, "Ort", start?.let(LocalDate::parse), "url/$id",
    )

    private fun run(vararg turbines: RegisteredPlant<WindDetails>) = BuildWindTurbines(
        Source("s", "S", "u", "l", "a"),
        object : EnergyRegister<WindDetails> {
            override fun fetch() = RegisterExtract(turbines.toList(), withoutMunicipality = 7)
        },
        distances, store,
    ).run()

    @Test
    fun `one project per wind park and phase`() {
        run(
            turbine("2", park = "PARK", municipality = "08136002", start = "2027-01-01"),
            turbine("1", start = "2028-01-01"),
            turbine("3", municipality = "08136002"),
            turbine("4", phase = Phase.OPERATING, start = "2020-01-01"),
        )
        val (planned, operating) = saved!!
        assertEquals("08136:park:planned", planned.externalId)
        assertEquals("Park", planned.name)
        assertEquals("08136002", planned.municipality.value)
        assertEquals(LocalDate.parse("2027-01-01"), planned.expectedStart)
        assertEquals(listOf("1", "2", "3"), planned.plants.map { it.externalId })
        assertEquals(listOf("08136001", "08136002", "08136002"), planned.plants.map { it.municipality.value })
        assertEquals("08136:park:operating", operating.externalId)
        assertNull(operating.expectedStart)
    }

    @Test
    fun `approved only if all turbines are, and the id stays the same`() {
        run(turbine("1", approved = true), turbine("2"))
        assertEquals(EnergyProjectStatus.PLANNED, saved!!.single().status)
        val id = saved!!.single().externalId
        run(turbine("1", approved = true), turbine("2", approved = true))
        assertEquals(EnergyProjectStatus.APPROVED, saved!!.single().status)
        assertEquals(id, saved!!.single().externalId)
    }

    @Test
    fun `without a park name every turbine is its own project`() {
        run(turbine("1", park = null), turbine("2", park = null))
        assertEquals(listOf("08136:1:planned", "08136:2:planned"), saved!!.map { it.externalId })
        assertEquals("Windrad Ort", saved!![0].name)
    }

    @Test
    fun `the same name in another district is another project`() {
        run(turbine("1"), turbine("2", municipality = "09779001"))
        assertEquals(listOf("08136:park:planned", "09779:park:planned"), saved!!.map { it.externalId })
    }

    @Test
    fun `leaves out small and unknown ones and wrong locations`() {
        val result = run(
            turbine("small", power = 0.099),
            turbine("unknown", municipality = "08136999"),
            turbine("sea", km = 10.1),
            turbine("ok", km = 10.0),
        )
        assertEquals(mapOf("ok" to true, "sea" to false), saved!!.single().plants.associate { it.externalId to (it.location != null) })
        assertEquals(listOf("unknown", "sea"), result.issues.map { it.externalId })
        assertEquals(listOf("1 projects with 2 plants", "7 without municipality left out"), result.notes)
    }

    @Test
    fun `stops when half of the projects are gone`() {
        known = 3
        assertThrows<SuspiciousImport> { run(turbine("1")) }
        assertNull(saved)
        known = 2
        run(turbine("1"))
        assertThrows<SuspiciousImport> { known = 0; run() }
    }

    private fun <D> registered(id: String, details: D, group: String?, power: Double, phase: Phase = Phase.OPERATING) =
        RegisteredPlant(Plant(id, MunicipalityKey("08136001"), null, power, details), phase, false, group, "Ort", null, "url")

    private class Saved<D> : EnergyProjectStore<D> {
        var projects = listOf<EnergyProject<D>>()
        override fun count() = 0
        override fun save(projects: List<EnergyProject<D>>, source: Source, fresh: Boolean) =
            ImportResult(0, 0, 0).also { this.projects = projects }
    }

    private fun <D> register(vararg plants: RegisteredPlant<D>) = object : EnergyRegister<D> {
        override fun fetch() = RegisterExtract(plants.toList(), 0)
    }

    private val source = Source("s", "S", "u", "l", "a")

    @Test
    fun `solar is grouped by site and kind, roofs only from 1 MW`() {
        val land = SolarDetails(SolarKind.OPEN_LAND, null)
        val roof = SolarDetails(SolarKind.ROOF, null)
        val store = Saved<SolarDetails>()
        BuildSolarParks(source, register(
            registered("1", land, "SEL1", 0.1), registered("2", land, "SEL1", 5.0), registered("3", land, "SEL1", 0.09),
            registered("4", roof, "SEL1", 1.0), registered("5", roof, "SEL2", 0.9),
            registered("6", land, null, 2.0, Phase.PLANNED),
        ), distances, store).run()
        assertEquals(
            mapOf(
                "solar:open_land:SEL1:operating" to ("Solarpark Ort" to 2),
                "solar:roof:SEL1:operating" to ("Solardach Ort" to 1),
                "solar:open_land:6:planned" to ("Solarpark Ort" to 1),
            ),
            store.projects.associate { it.externalId to (it.name to it.plants.size) },
        )
    }

    @Test
    fun `batteries count from 1 MW`() {
        val store = Saved<StorageDetails>()
        BuildBatteryStorages(source, register(
            registered("1", StorageDetails(2.0), "SEL1", 1.0), registered("2", StorageDetails(null), "SEL2", 0.99),
        ), distances, store).run()
        assertEquals(listOf("storage:SEL1:operating" to "Batteriespeicher Ort"), store.projects.map { it.externalId to it.name })
    }
}
