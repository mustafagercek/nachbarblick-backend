package de.nicetoapp.nachbarblickbackend.domain.usecases.refining

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.RefinableAmenity
import de.nicetoapp.nachbarblickbackend.domain.model.RefineScope
import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField.*
import de.nicetoapp.nachbarblickbackend.domain.model.Refinement
import de.nicetoapp.nachbarblickbackend.domain.model.SchoolType
import de.nicetoapp.nachbarblickbackend.domain.model.SchoolType.*
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinablePlaces
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinementStep
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinementStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CheckStepsTest {
    private fun school(id: Int, name: String?, vararg types: SchoolType) = RefinableAmenity(id, AmenityKind.SCHOOL, name, null, types.toSet())

    /** Applies hidden and types, like the views in the database */
    private class Store(private val places: List<RefinableAmenity>) : RefinementStore, RefinablePlaces {
        private val saved = mutableListOf<Refinement>()
        override fun <T> rebuild(scope: RefineScope, work: (RefinablePlaces, (RefinementStep, Int, List<Refinement>) -> Unit) -> T): T = throw UnsupportedOperationException()
        override fun <T> tryOut(scope: RefineScope, work: (RefinablePlaces, (RefinementStep, Int, List<Refinement>) -> Unit) -> T): T = work(this) { _, _, found -> saved += found }
        override fun of(kind: AmenityKind) = places.filter { place -> place.kind == kind && saved.none { it.amenityId == place.id && it.field in setOf(HIDDEN, DUPLICATE_OF) } }.map { place ->
            val types = saved.lastOrNull { it.amenityId == place.id && it.field == SCHOOL_TYPES }?.value ?: return@map place
            place.copy(schoolTypes = types.trim('{', '}').split(',').map { SchoolType.valueOf(it.uppercase()) }.toSet())
        }
        override fun nested(kind: AmenityKind) = emptyList<Pair<Int, Int>>()
        override fun near(kind: AmenityKind, metres: Int) = emptyList<Pair<Int, Int>>()
        override fun id(sourceId: String, externalId: String, kind: AmenityKind): Int? = null
        override fun covers(id: Int) = true
    }

    @Test
    fun `compares each step with what the source knows`() {
        val store = Store(
            listOf(
                school(1, "Scheffelgymnasium"), school(2, "Schillerschule"), // the source knows nothing
                school(3, "Remsgymnasium", GYMNASIUM), school(4, "Grund- und Realschule", PRIMARY), school(5, "Uhland-Realschule", PRIMARY),
                school(6, "Volkshochschule", PRIMARY), school(7, null),
            ),
        )
        val (hide, types) = CheckSteps(listOf(HideNoRealSchools(), FillColumn(AmenityKind.SCHOOL, SCHOOL_TYPES, SchoolTypeFromName(), onlyGaps = true)), store).run()

        assertEquals(listOf(7, 5), hide.kinds.getValue(AmenityKind.SCHOOL).let { listOf(it.before.total, it.after.total) })
        assertEquals(listOf("Volkshochschule {primary}: no regular school"), hide.suspicious)

        // Adds only number 1, but is compared with 3, 4 and 5
        assertEquals(mapOf(SCHOOL_TYPES to 1), types.findings)
        val change = types.kinds.getValue(AmenityKind.SCHOOL)
        assertEquals(listOf(3, 4), listOf(change.before, change.after).map { it.filled[SCHOOL_TYPES] })
        assertEquals(listOf(60.0, 80.0), listOf(change.before, types.schools).map { it.percent(SCHOOL_TYPES) })
        assertEquals(mapOf(SCHOOL_TYPES to 1), change.new)
        assertEquals(emptyList<String>(), hide.warnings + types.warnings) // 3 cases are too few to judge
        assertEquals(
            Agreement(1, listOf("Grund- und Realschule: step {primary,realschule}, source {primary}"), listOf("Uhland-Realschule: step {realschule}, source {primary}")),
            types.agreement[SCHOOL_TYPES],
        )
    }

    private fun step(vararg findings: Refinement) = object : RefinementStep {
        override val name = "step"
        override fun refine(places: RefinablePlaces) = findings.toList()
    }

    @Test
    fun `warns if a merged place loses a value`() {
        val places = listOf(school(1, "A", PRIMARY), school(2, "A"), school(3, "B", PRIMARY), school(4, "B", PRIMARY), school(5, "C", PRIMARY))
        val check = CheckSteps(
            listOf(step(Refinement.duplicate(1, 2, ""), Refinement.duplicate(3, 4, ""), Refinement.hidden(5, ""))), Store(places),
        ).run().single()
        // 4 keeps the type of 3, and 5 is hidden on purpose
        assertEquals(mapOf(SCHOOL_TYPES to listOf("A")), check.kinds.getValue(AmenityKind.SCHOOL).lost)
        assertEquals(listOf("worse: 1 school lost their school_types, e.g. A"), check.warnings)
    }

    @Test
    fun `warns if a share falls or a step is often wrong`() {
        // Hides the schools with a type
        val places = (1..40).map { if (it <= 10) school(it, "A", PRIMARY) else school(it, "B") }
        val hide = CheckSteps(listOf(step(*(1..5).map { Refinement.hidden(it, "") }.toTypedArray())), Store(places)).run().single()
        assertEquals(listOf("worse: school_types of school fell by 10.7 points"), hide.warnings)

        // 2 of 20 are wrong
        val known = (1..20).map { if (it <= 2) school(it, "Gymnasium", PRIMARY) else school(it, "Grundschule", PRIMARY) }
        val names = CheckSteps(listOf(FillColumn(AmenityKind.SCHOOL, SCHOOL_TYPES, SchoolTypeFromName(), onlyGaps = true)), Store(known)).run().single()
        assertEquals(listOf("fine-tune: school_types is right in only 18 of 20 cases the source knows, should be 95 %"), names.warnings)
        assertEquals(true, names.isUseless) // the source knows them all
    }

    @Test
    fun `does not compare corrections`() {
        val correction = object : RefinementStep {
            override val name = "corrections"
            override val guesses = false
            override fun refine(places: RefinablePlaces) = listOf(Refinement.schoolTypes(1, setOf(GYMNASIUM), "by hand"))
        }
        assertEquals(emptyMap<Any, Any>(), CheckSteps(listOf(correction), Store(listOf(school(1, "A", PRIMARY)))).run().single().agreement)
    }
}
