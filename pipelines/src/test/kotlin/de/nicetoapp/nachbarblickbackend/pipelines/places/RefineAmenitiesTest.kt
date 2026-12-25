package de.nicetoapp.nachbarblickbackend.pipelines.places

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinedField.*
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.AssemblyLine
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.LineOverview
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.RefineAmenities
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.RefinementPlan
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.RefiningListener
import de.nicetoapp.nachbarblickbackend.pipelines.places.measurement.StepCheck
import de.nicetoapp.nachbarblickbackend.pipelines.places.measurement.TableResult
import de.nicetoapp.nachbarblickbackend.pipelines.places.measurement.uselessSteps
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefineScope
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.Stage
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.cleaning.HideNoRealSchools
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.enrichment.SchoolIsPrivateFromName
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.enrichment.SchoolTypeFromName
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.enrichment.WhatTheSourceSays
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.resolution.MergeNearby
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class RefineAmenitiesTest {
    @Test
    fun `refines each kind with its own steps`() {
        val store = FakeStore(listOf(school(1, null), school(2, "Remsgymnasium"), place(3, AmenityKind.BAKERY, NAME to null)))
        val plan = RefinementPlan(
            listOf(
                AssemblyLine(AmenityKind.SCHOOL).clean(HideNoRealSchools()).enrich(SCHOOL_TYPES, WhatTheSourceSays, SchoolTypeFromName()),
                AssemblyLine(AmenityKind.BAKERY).resolve(MergeNearby()),
            ),
        )
        val (schools, bakeries) = RefineAmenities(plan, store).run()
        assertEquals(listOf("0 cleaning no_real_school" to 1, "1 enrichment school_types_from_name" to 2), store.saved.map { it.first to it.second.amenityId })
        assertEquals(listOf(2, 1), listOf(schools.before.total, schools.after.total))
        assertEquals(listOf(true, false), listOf(schools.isChanged, bakeries.isChanged))
        assertEquals(listOf("merge_nearby"), uselessSteps(listOf(schools, bakeries)))
        assertEquals(listOf(AmenityKind.BAKERY), RefineAmenities(plan, store).run(RefineScope(kinds = setOf(AmenityKind.BAKERY))).map { it.kind })
    }

    @Test
    fun `tells how the lines are configured and where it is`() {
        val events = mutableListOf<String>()
        val listener = object : RefiningListener {
            override fun configured(lines: List<LineOverview>) {
                events += lines.map { line -> "${line.kind}: " + line.stations.joinToString { "${it.stage} ${it.column} ${it.steps}" } }
            }
            override fun lineStarted(line: LineOverview, number: Int, total: Int, rows: Map<String, Int>) { events += "$number/$total ${line.kind} $rows" }
            override fun stageFinished(stage: Stage, steps: List<StepCheck>) { events += "$stage ${steps.map { it.step }}" }
            override fun lineFinished(result: TableResult) { events += "${result.before.total} -> ${result.after.total}" }
        }
        val plan = RefinementPlan(
            listOf(
                AssemblyLine(AmenityKind.SCHOOL).intake(source("osm")).clean(HideNoRealSchools())
                    .enrich(SCHOOL_TYPES, WhatTheSourceSays, SchoolTypeFromName()).enrich(IS_PRIVATE, WhatTheSourceSays, SchoolIsPrivateFromName()),
                AssemblyLine(AmenityKind.BAKERY),
            ),
        )
        RefineAmenities(plan, FakeStore(listOf(school(1, null), school(2, "Remsgymnasium")))).run(listener = listener)
        assertEquals(
            listOf(
                "SCHOOL: INTAKE null [osm], CLEANING null [no_real_school], ENRICHMENT SCHOOL_TYPES [source, from_name], ENRICHMENT IS_PRIVATE [source, from_name]", "BAKERY: ",
                "1/2 SCHOOL {osm=2}", "CLEANING [no_real_school]", "ENRICHMENT [school_types_from_name, is_private_from_name]", "2 -> 1", "2/2 BAKERY {}", "0 -> 0",
            ),
            events,
        )
    }

    private fun source(id: String) = Source(id, id, "https://example.org", "free", id)

    @Test
    fun `rows of a source that is not configured are an error`() {
        fun run(vararg sources: String) = RefineAmenities(
            RefinementPlan(listOf(AssemblyLine(AmenityKind.SCHOOL).intake(*sources.map(::source).toTypedArray()))), FakeStore(listOf(school(1, "A"))),
        ).run()
        assertEquals(1, run("osm", "kultus-bw").size) // one that has not delivered yet is fine
        assertEquals(true, assertThrows<IllegalArgumentException> { run("kultus-bw") }.message!!.contains("osm"))
    }
}
