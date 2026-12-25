package de.nicetoapp.nachbarblickbackend.pipelines.places

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.SchoolType.*
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinedField.*
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.AssemblyLine
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.CheckSteps
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.CorrectionSource
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.EnrichmentMethod
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.RefinablePlaces
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.RefinementPlan
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.ResolutionRule
import de.nicetoapp.nachbarblickbackend.pipelines.places.measurement.Agreement
import de.nicetoapp.nachbarblickbackend.pipelines.places.measurement.uselessSteps
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinableAmenity
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.Refinement
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.cleaning.HideNoRealSchools
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.enrichment.SchoolTypeFromName
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.enrichment.WhatTheSourceSays
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CheckStepsTest {
    private fun check(line: AssemblyLine, places: List<RefinableAmenity>, vararg corrections: CorrectionSource) =
        CheckSteps(RefinementPlan(listOf(line), corrections.toList()), FakeStore(places)).run().single()

    private val line = AssemblyLine(AmenityKind.SCHOOL)
    private val names = line.enrich(SCHOOL_TYPES, WhatTheSourceSays, SchoolTypeFromName())

    @Test
    fun `compares each step with what the source knows`() {
        val places = listOf(
                school(1, "Scheffelgymnasium"), school(2, "Schillerschule"), // the source knows nothing
                school(3, "Remsgymnasium", GYMNASIUM), school(4, "Grund- und Realschule", PRIMARY), school(5, "Uhland-Realschule", PRIMARY),
                school(6, "Volkshochschule", PRIMARY), school(7, null),
        )
        val table = check(line.clean(HideNoRealSchools()).enrich(SCHOOL_TYPES, WhatTheSourceSays, SchoolTypeFromName()), places)
        val (hide, types) = table.steps

        assertEquals(listOf(7, 5), listOf(hide.before.total, hide.after.total))
        assertEquals(listOf("Volkshochschule {primary}: no regular school"), hide.suspicious)

        // Adds only number 1, but is compared with 3, 4 and 5
        assertEquals(mapOf(SCHOOL_TYPES to 1), types.findings)
        assertEquals(listOf(3, 4), listOf(types.before, types.after).map { it.filled[SCHOOL_TYPES] })
        assertEquals(listOf(60.0, 80.0), listOf(types.before, table.after).map { it.percent(SCHOOL_TYPES) })
        assertEquals(mapOf(SCHOOL_TYPES to 1), types.new)
        assertEquals(emptyList<String>(), hide.warnings + types.warnings) // 3 cases are too few to judge
        assertEquals(
            Agreement(1, listOf("Grund- und Realschule: step {primary,realschule}, source {primary}"), listOf("Uhland-Realschule: step {realschule}, source {primary}")),
            types.agreement[SCHOOL_TYPES],
        )
    }

    private fun step(vararg findings: Refinement) = object : ResolutionRule {
        override val name = "step"
        override fun resolve(places: RefinablePlaces) = findings.toList()
    }

    @Test
    fun `warns if a merged place loses a value`() {
        val places = listOf(school(1, "A", PRIMARY), school(2, "A"), school(3, "B", PRIMARY), school(4, "B", PRIMARY), school(5, "C", PRIMARY))
        val check = check(line.resolve(step(Refinement.duplicate(1, 2, ""), Refinement.duplicate(3, 4, ""), Refinement.hidden(5, ""))), places).steps.single()
        // 4 keeps the type of 3, and 5 is hidden on purpose
        assertEquals(mapOf(SCHOOL_TYPES to listOf("A")), check.lost)
        assertEquals(listOf("worse: 1 school lost their school_types, e.g. A"), check.warnings)
    }

    @Test
    fun `warns if a share falls or a step is often wrong`() {
        // Hides the schools with a type
        val places = (1..40).map { if (it <= 10) school(it, "A", PRIMARY) else school(it, "B") }
        val hide = check(line.resolve(step(*(1..5).map { Refinement.hidden(it, "") }.toTypedArray())), places).steps.single()
        assertEquals(listOf("worse: school_types of school fell by 10.7 points"), hide.warnings)

        // 2 of 20 are wrong
        val known = (1..20).map { if (it <= 2) school(it, "Gymnasium", PRIMARY) else school(it, "Grundschule", PRIMARY) }
        val table = check(names, known)
        assertEquals(listOf("fine-tune: school_types is right in only 18 of 20 cases the source knows, should be 95 %"), table.steps.single().warnings)
        assertEquals(listOf("school_types_from_name"), uselessSteps(listOf(table))) // the source knows them all
    }

    @Test
    fun `does not compare corrections`() {
        val correction = object : CorrectionSource {
            override val name = "corrections"
            override fun corrections(places: RefinablePlaces) = listOf(Refinement.schoolTypes(1, setOf(GYMNASIUM), "by hand"))
        }
        assertEquals(emptyMap<Any, Any>(), check(line, listOf(school(1, "A", PRIMARY)), correction).steps.single().agreement)
    }

    @Test
    fun `compares the details of every kind`() {
        val beds = object : EnrichmentMethod {
            override val name = "guess"
            override fun find(places: List<RefinableAmenity>) = places.map { Refinement(it.id, BEDS, "100", "") }
        }
        val places = listOf(100, 200, null).mapIndexed { i, number -> place(i, AmenityKind.HOSPITAL, NAME to "Klinik $i", BEDS to number?.toString()) }
        val step = check(AssemblyLine(AmenityKind.HOSPITAL).enrich(BEDS, WhatTheSourceSays, beds), places).steps.single()
        assertEquals(mapOf(BEDS to 1), step.new)
        assertEquals(mapOf(BEDS to Agreement(1, emptyList(), listOf("Klinik 1: step 100, source 200"))), step.agreement)
    }
}
