package de.nicetoapp.nachbarblickbackend.pipelines.places

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinedField.*
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.AssemblyLine
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.Enrich
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.EnrichmentMethod
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.RefineAmenities
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.RefinementPlan
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinableAmenity
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.Refinement
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.cleaning.HideNoRealSchools
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.enrichment.SchoolTypeFromName
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.enrichment.SchoolTypeFromWebAddress
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.enrichment.WhatTheSourceSays
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.resolution.HideSchoolBuildings
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class RefinementPlanTest {
    /** Knows the address of some places */
    private class Method(override val name: String, private vararg val ids: Int) : EnrichmentMethod {
        override fun find(places: List<RefinableAmenity>) = places.filter { it.id in ids }.map { Refinement(it.id, ADDRESS, name, "") }
    }

    @Test
    fun `the strongest method with an answer wins`() {
        val line = AssemblyLine(AmenityKind.BAKERY).enrich(ADDRESS, Method("best", 1), Method("good", 1, 2), WhatTheSourceSays, Method("weak", 1, 2, 3, 4), Method("weakest", 4, 5))
        val store = FakeStore((1..6).map { place(it, AmenityKind.BAKERY, ADDRESS to if (it == 1 || it == 3) "source" else null) })
        RefineAmenities(RefinementPlan(listOf(line)), store).run()
        assertEquals(listOf("best", "good", "source", "weak", "weakest", null), store.places(AmenityKind.BAKERY).all().map { it.address })
    }

    @Test
    fun `a method must stay in its column`() {
        val step = Enrich(NAME, Method("wrong", 1), onlyGaps = false)
        assertThrows<IllegalStateException> { step.refine(FakePlaces(AmenityKind.SCHOOL) { listOf(school(1, "A")) }) }
    }

    @Test
    fun `only the steps for one column`() {
        val bakery = AssemblyLine(AmenityKind.BAKERY)
        val school = AssemblyLine(AmenityKind.SCHOOL)
        val line = school.clean(HideNoRealSchools())
            .enrich(SCHOOL_TYPES, WhatTheSourceSays, SchoolTypeFromName(), SchoolTypeFromWebAddress())
            .enrich(ADDRESS, WhatTheSourceSays, Method("from_list"))
            .resolve(HideSchoolBuildings())
        val plan = RefinementPlan(listOf(line, bakery))
        assertEquals(
            listOf("no_real_school", "school_types_from_name", "school_types_from_web_address", "address_from_list", "school_buildings"), plan.steps(AmenityKind.SCHOOL).map { it.name },
        )
        assertEquals(listOf("no_real_school", "address_from_list"), plan.steps(AmenityKind.SCHOOL, ADDRESS).map { it.name })
        assertThrows<IllegalArgumentException> { plan.steps(AmenityKind.BAKERY, ADDRESS) }
        assertThrows<IllegalArgumentException> { school.enrich(ADDRESS, Method("a")) } // where is the source?
        assertThrows<IllegalArgumentException> { line.clean(HideNoRealSchools()) } // too late, the order is fixed
        assertThrows<IllegalArgumentException> { school.enrich(ADDRESS, WhatTheSourceSays).enrich(ADDRESS, WhatTheSourceSays) }
        assertThrows<IllegalArgumentException> { bakery.enrich(SCHOOL_TYPES, WhatTheSourceSays) } // a bakery has no school type
        assertThrows<IllegalArgumentException> { RefinementPlan(listOf(line, line)) }
    }

    @Test
    fun `reads values written by hand`() {
        assertEquals(listOf("{primary,realschule}", "{}", "true", "350", null), listOf(
            SCHOOL_TYPES.parse("realschule; primary"), SCHOOL_TYPES.parse(""), IS_PRIVATE.parse("TRUE"), BEDS.parse("350"), BEDS.parse("")))
        for ((field, wrong) in listOf(SCHOOL_TYPES to "primry", IS_PRIVATE to "yes", BEDS to "-1", BEDS to "many", EMERGENCY_LEVEL to "4")) {
            assertThrows<IllegalArgumentException> { field.parse(wrong) }
        }
    }
}
