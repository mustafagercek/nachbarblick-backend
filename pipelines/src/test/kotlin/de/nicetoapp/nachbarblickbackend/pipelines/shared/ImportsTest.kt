package de.nicetoapp.nachbarblickbackend.pipelines.shared

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.DistrictKey
import de.nicetoapp.nachbarblickbackend.domain.model.DistrictStatus
import de.nicetoapp.nachbarblickbackend.domain.model.DistrictType
import de.nicetoapp.nachbarblickbackend.domain.model.GeoPoint
import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityKey
import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityType
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.domain.model.StateKey
import de.nicetoapp.nachbarblickbackend.pipelines.areas.AreaShapes
import de.nicetoapp.nachbarblickbackend.pipelines.areas.AreaStore
import de.nicetoapp.nachbarblickbackend.pipelines.areas.Areas
import de.nicetoapp.nachbarblickbackend.pipelines.areas.DistrictData
import de.nicetoapp.nachbarblickbackend.pipelines.areas.EnoughMunicipalities
import de.nicetoapp.nachbarblickbackend.pipelines.areas.MunicipalityData
import de.nicetoapp.nachbarblickbackend.pipelines.areas.initialStatus
import de.nicetoapp.nachbarblickbackend.pipelines.places.Amenity
import de.nicetoapp.nachbarblickbackend.pipelines.population.BuildPopulation
import de.nicetoapp.nachbarblickbackend.pipelines.population.PopulationCount
import de.nicetoapp.nachbarblickbackend.pipelines.population.PopulationSource
import de.nicetoapp.nachbarblickbackend.pipelines.population.PopulationStore
import de.nicetoapp.nachbarblickbackend.pipelines.population.PopulationYear
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.LocalDate

class ImportsTest {
    private val source = Source("s", "S", "https://example.org", "free", "S")
    private val calls = mutableListOf<String>()
    private val sources = object : SourceStore {
        override fun save(source: Source) { calls += "source" }
    }
    private val log = object : ImportRunLog {
        override fun start(importer: String, source: Source) = 1.also { calls += "start $importer" }
        override fun finish(runId: Int, result: ImportResult) { calls += "ok" }
        override fun fail(runId: Int, error: String) { calls += "failed $error" }
    }

    private fun importer(name: String, run: () -> ImportResult = { ImportResult(1, 0, 0) }) = object : Importer {
        override val name = name
        override val source = this@ImportsTest.source
        override val canStartFresh = name != "areas"
        override fun run(fresh: Boolean) = run().also { if (fresh) calls += "fresh" }
    }

    @Test
    fun `fresh needs a name and leaves alone what others refer to`() {
        val run = RunImports(listOf(importer("population"), importer("areas")), sources, log)
        assertThrows<IllegalArgumentException> { run.run(fresh = true) }
        assertEquals(emptyList<String>(), calls)
        run.run(setOf("areas", "population"), fresh = true)
        assertEquals(listOf("source", "start areas", "ok", "source", "start population", "fresh", "ok"), calls)
    }

    @Test
    fun `areas run first and a failure does not stop the others`() {
        val run = RunImports(listOf(importer("population"), importer("areas") { error("broken") }), sources, log)
        val outcomes = run.run()
        assertEquals(listOf("source", "start areas", "failed broken", "source", "start population", "ok"), calls)
        assertEquals(listOf(true, false), outcomes.map { it is ImportOutcome.Failed })
    }

    @Test
    fun `tells when each importer starts and ends`() {
        val events = mutableListOf<String>()
        val listener = object : ImportListener {
            override fun started(importer: String, number: Int, total: Int) { events += "$number/$total $importer" }
            override fun finished(outcome: ImportOutcome, number: Int, total: Int) { events += "$number ${outcome is ImportOutcome.Ok}" }
        }
        RunImports(listOf(importer("areas") { error("broken") }, importer("population")), sources, log).run(listener = listener)
        assertEquals(listOf("1/2 areas", "1 false", "2/2 population", "2 true"), events)
    }

    @Test
    fun `only runs what was asked for and rejects unknown names`() {
        val run = RunImports(listOf(importer("population"), importer("areas")), sources, log)
        assertEquals(listOf("population"), run.run(setOf("population")).map { it.importer })
        calls.clear()
        assertThrows<IllegalArgumentException> { run.run(setOf("population", "typo")) }
        assertEquals(emptyList<String>(), calls)
    }

    private val shape = Shape(ByteArray(0), 25832)
    private val shapes = AreaShapes(shape, shape, shape)

    private class FakeAreaStore(val known: Int) : AreaStore {
        var statuses: List<DistrictStatus>? = null
        override fun countMunicipalities() = known
        override fun save(areas: Areas, source: Source, initialStatus: (DistrictKey) -> DistrictStatus) =
            ImportResult(0, 0, 0).also { statuses = areas.districts.map { initialStatus(it.key) } }
    }

    private fun areas(municipalities: Int) = Areas(
        LocalDate.of(2025, 12, 31),
        listOf("08136", "08111").map { DistrictData(DistrictKey(it), it, "BW", DistrictType.RURAL, null, shapes) },
        List(municipalities) { MunicipalityData(MunicipalityKey("08136%03d".format(it)), "M", MunicipalityType.TOWN, null, shapes, shape) },
    )

    private fun importAreas(fetched: Int, store: AreaStore) = TablePipeline.from("raw.a", AREAS, source, FakeRaw(emptyMap()))
        .interpret { areas(fetched) }
        .check(EnoughMunicipalities(store))
        .saveTo("districts") { store.save(it, source, ::initialStatus) }

    @Test
    fun `areas stop below 90 percent and activate only the pilot district`() {
        val tooFew = FakeAreaStore(known = 100)
        assertThrows<SuspiciousImport> { importAreas(89, tooFew).run() }
        assertNull(tooFew.statuses)

        val enough = FakeAreaStore(known = 100)
        importAreas(90, enough).run()
        assertEquals(listOf(DistrictStatus.ACTIVE, DistrictStatus.NONE), enough.statuses)
        assertThrows<SuspiciousImport> { importAreas(0, FakeAreaStore(known = 0)).run() }
    }

    @Test
    fun `a pipeline refines in order, checks the result and only then saves`() {
        fun step(text: String) = object : PipelineStep<String> {
            override val name = "add_$text"
            override fun refine(data: String) = data + text
        }
        val events = mutableListOf<String>()
        fun pipeline(tooLong: Int) = TablePipeline.from("raw.x", "x", source, FakeRaw(emptyMap())) { events += it.substringBefore(":") }
            .interpret { "a" }
            .refine(step("b"), step("c"))
            .check({ if (it.length >= tooLong) throw SuspiciousImport(it) })
            .saveTo("one", "two") { ImportResult(it.length, 0, 0).also { _ -> events += "saved $it" } }
        assertEquals("raw.x" to listOf("one", "two"), pipeline(4).from to pipeline(4).to)
        assertEquals(3, pipeline(4).run().new)
        assertEquals(listOf("raw.x -> interpret -> add_b -> add_c -> one, two", "interpret", "add_b", "add_c", "saved abc"), events)
        events.clear()
        assertThrows<SuspiciousImport> { pipeline(3).run() }
        assertEquals("add_c", events.last())
    }

    private class FakePopulationStore(val keys: Set<MunicipalityKey>) : PopulationStore {
        var saved: List<PopulationCount>? = null
        override fun municipalityKeys() = keys
        override fun save(counts: List<PopulationCount>, source: Source, fresh: Boolean) = ImportResult(counts.size, 0, 0).also { saved = counts }
    }

    private fun importPopulation(totals: Map<MunicipalityKey, Int?>, store: PopulationStore) = BuildPopulation(
        source,
        object : PopulationSource {
            override fun fetch() = listOf(PopulationYear(LocalDate.of(2025, 12, 31), totals))
        },
        store,
    )

    @Test
    fun `population leaves out unknown totals and former municipalities`() {
        val (a, b, former) = listOf("08136001", "08136002", "08136999").map(::MunicipalityKey)
        val store = FakePopulationStore(setOf(a, b))
        val result = importPopulation(mapOf(a to 0, b to null, former to 5), store).run()
        assertEquals(listOf(PopulationCount(a, LocalDate.of(2025, 12, 31), 0)), store.saved)
        assertEquals(listOf("1 former municipalities left out"), result.notes)
    }

    @Test
    fun `population stops when a year is too small or areas are missing`() {
        val keys = List(100) { MunicipalityKey("08136%03d".format(it)) }
        val store = FakePopulationStore(keys.toSet())
        assertThrows<SuspiciousImport> { importPopulation(keys.take(97).associateWith { 1 }, store).run() }
        assertNull(store.saved)
        assertThrows<SuspiciousImport> { importPopulation(mapOf(keys[0] to 1), FakePopulationStore(emptySet())).run() }
    }

    private class FakeRaw(val counts: Map<String, Int>) : RawStore {
        override fun count(table: String) = counts.getValue(table)
        override fun save(extract: RawExtract, table: String, fresh: Boolean) = ImportResult(extract.records.size, 0, 0)
        override fun read(table: String) = emptyList<RawRecord>()
    }

    @Test
    fun `builds only what has been downloaded, areas first`() {
        val steps = listOf(BuildStep("raw.p", importer("population")), BuildStep("raw.w", importer("wind")), BuildStep("raw.a", importer("areas")))
        val build = BuildTables(steps, FakeRaw(mapOf("raw.p" to 1, "raw.w" to 0, "raw.a" to 1)), sources, log)
        assertEquals(listOf("areas", "population"), build.run().map { it.importer })
        assertEquals(listOf("population"), build.run(setOf("population")).map { it.importer })
        assertThrows<IllegalArgumentException> { build.run(setOf("wind")) }
        calls.clear()
        assertThrows<IllegalArgumentException> { BuildTables(steps, FakeRaw(mapOf("raw.p" to 1, "raw.w" to 1, "raw.a" to 0)), sources, log).run() }
        assertEquals(emptyList<String>(), calls)
        assertThrows<IllegalArgumentException> { build.run(setOf("typo")) }
    }

    @Test
    fun `downloads stop below 80 percent`() {
        fun run(fetched: Int, known: Int) = DownloadRaw(
            "amenities",
            object : RawSource {
                override val source = this@ImportsTest.source
                override val table = "raw.test"
                override fun fetch() = RawExtract(LocalDate.of(2026, 12, 22), List(fetched) { RawRecord("n$it", emptyMap(), GeoPoint(48.0, 10.0)) }, 3)
            },
            FakeRaw(mapOf("raw.test" to known)),
        ).run()
        assertThrows<SuspiciousImport> { run(79, known = 100) }
        assertThrows<SuspiciousImport> { run(0, known = 0) }
        assertEquals(listOf("data of 2026-12-22", "3 without position"), run(80, known = 100).notes)
    }

    @Test
    fun `no source can deliver names of doctors`() {
        fun place(kind: AmenityKind, name: String?) = Amenity("1", kind, name, null, GeoPoint(48.0, 10.0), null)
        listOf(AmenityKind.DOCTOR, AmenityKind.DENTIST, AmenityKind.PHYSIOTHERAPIST, AmenityKind.VETERINARIAN).forEach {
            place(it, null)
            assertThrows<IllegalArgumentException> { place(it, "Dr. Erika Beispiel") }
        }
        place(AmenityKind.PHARMACY, "Apotheke")
    }

    @Test
    fun `keys keep the leading zero and reject anything else`() {
        assertEquals("08", MunicipalityKey("08136088").district.state.value)
        listOf("8136088", "0813608x", "").forEach { assertThrows<IllegalArgumentException> { MunicipalityKey(it) } }
    }
}
