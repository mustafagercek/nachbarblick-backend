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
import de.nicetoapp.nachbarblickbackend.pipelines.areas.database.AreaStore
import de.nicetoapp.nachbarblickbackend.pipelines.areas.model.AreaShapes
import de.nicetoapp.nachbarblickbackend.pipelines.areas.model.Areas
import de.nicetoapp.nachbarblickbackend.pipelines.areas.model.DistrictData
import de.nicetoapp.nachbarblickbackend.pipelines.areas.model.MunicipalityData
import de.nicetoapp.nachbarblickbackend.pipelines.areas.model.initialStatus
import de.nicetoapp.nachbarblickbackend.pipelines.areas.steps.EnoughMunicipalities
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.Amenity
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
        override fun addToTable(table: String, source: Source, all: Set<String>) { calls += "$table from ${source.id} of $all" }
        override fun tablesWithoutSource() = emptyList<String>()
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
        override fun save(areas: Areas, initialStatus: (DistrictKey) -> DistrictStatus) =
            ImportResult(0, 0, 0).also { statuses = areas.districts.map { initialStatus(it.key) } }
    }

    private fun areas(municipalities: Int) = Areas(
        LocalDate.of(2025, 12, 31),
        listOf("08136", "08111").map { DistrictData(DistrictKey(it), it, "BW", DistrictType.RURAL, null, shapes) },
        List(municipalities) { MunicipalityData(MunicipalityKey("08136%03d".format(it)), "M", MunicipalityType.TOWN, null, shapes, shape) },
    )

    private fun importAreas(fetched: Int, store: AreaStore) = TablePipeline.from("raw.a", AREAS, source, FakeRaw())
        .interpret { areas(fetched) }
        .check(EnoughMunicipalities(store))
        .saveTo("districts") { areas, _ -> store.save(areas, ::initialStatus) }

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

    private fun step(text: String) = object : PipelineStep<String> {
        override val name = "add_$text"
        override fun refine(data: String, report: PipelineReport) = (data + text).also { report.issue(text, "added") }
        override fun check(before: String, after: String, effect: StepEffect) {
            effect.show("$before -> $after")
            if (text == "c") effect.warn("is c")
        }
    }

    private val length = object : PipelineBuilder<String, Int> {
        override val name = "length"
        override fun build(data: String, report: PipelineReport) = data.length.also { report.note("length of $data") }
    }

    @Test
    fun `a pipeline works in the order it is written and only then saves`() {
        val events = mutableListOf<String>()
        fun pipeline(tooLong: Int) = TablePipeline.from("raw.x", "x", source, FakeRaw()) { events += it.substringBefore(":") }
            .needs("areas")
            .interpret { "a" }
            .refine(step("b"), step("c"))
            .check { events += "checked $it" }
            .build(length)
            .check { if (it >= tooLong) throw SuspiciousImport("$it") }
            .saveTo("one", "two") { data, fresh -> ImportResult(data, 0, 0, listOf("saved")).also { events += "saved $data $fresh" } }
        assertEquals(listOf(listOf("raw.x"), listOf("areas"), listOf("one", "two")), pipeline(4).let { listOf(it.from, it.needs, it.to) })
        assertEquals(
            ImportResult(3, 0, 0, listOf("saved", "length of abc"), listOf(ImportIssue("b", "added"), ImportIssue("c", "added"))), pipeline(4).run(fresh = true),
        )
        assertEquals(
            listOf("raw.x -> interpret -> add_b -> add_c -> length -> one, two", "interpret", "add_b", "  a -> ab", "add_c", "  ab -> abc", "  WARNING add_c", "checked abc", "length", "saved 3 true"), events,
        )
        events.clear()
        assertThrows<SuspiciousImport> { pipeline(3).run() }
        assertEquals("length", events.last())
    }

    @Test
    fun `a pipeline can have two inputs`() {
        val other = source.copy(id = "other")
        val events = mutableListOf<String>()
        val pipeline = TablePipeline.from("raw.x", "x", source, FakeRaw()) { events += it }.interpret { "a" }.and("raw.y", other, { 5 }) { text, number -> "$text$number" }
            .saveTo("one") { data, _ -> ImportResult(0, 0, 0, listOf(data)) }
        assertEquals(listOf("a5"), pipeline.run().notes)
        assertEquals("raw.x + raw.y -> interpret -> and raw.y -> one", events.first())
        fun build(y: Int) = BuildTables(listOf(pipeline), FakeRaw(mapOf("raw.x" to 1, "raw.y" to y)), sources, log)
        assertEquals(emptyList<ImportOutcome>(), build(y = 0).run())
        assertThrows<IllegalArgumentException> { build(y = 0).run(setOf("x")) }
        calls.clear()
        build(y = 1).run()
        assertEquals(listOf("one from s of [s, other]", "one from other of [s, other]"), calls.filter { " from " in it })
    }

    @Test
    fun `a pipeline stops if a table it needs is empty`() {
        val pipeline = TablePipeline.from("raw.x", "x", source, FakeRaw(empty = setOf("b"))).needs("a", "b").interpret { error("must not start") }.saveTo("y") { _: Unit, _ -> ImportResult(0, 0, 0) }
        assertEquals("x needs the table b, and that is empty", assertThrows<SuspiciousImport> { pipeline.run() }.message)
    }

    @Test
    fun `builds only what has been downloaded, areas first`() {
        fun pipeline(table: String, name: String) = TablePipeline.from(table, name, source, FakeRaw()).interpret { it }.saveTo(name) { _, _ -> ImportResult(1, 0, 0) }
        val steps = listOf(pipeline("raw.p", "population"), pipeline("raw.w", "wind"), pipeline("raw.a", "areas"))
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
    fun `a table knows all its sources, but only if it was built`() {
        fun pipeline(name: String, id: String, vararg to: String, works: Boolean = true) =
            TablePipeline.from("raw.$name", name, source.copy(id = id), FakeRaw(mapOf("raw.$name" to 1))).interpret { it }.saveTo(*to) { _, _ -> if (works) ImportResult(1, 0, 0) else error("broken") }
        val steps = listOf(pipeline("wind", "a", "projects", "turbines"), pipeline("solar", "b", "projects", "parks", works = false))
        BuildTables(steps, FakeRaw(mapOf("raw.wind" to 1, "raw.solar" to 1)), sources, log).run()
        assertEquals(listOf("projects from a of [a, b]", "turbines from a of [a]"), calls.filter { " from " in it })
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
