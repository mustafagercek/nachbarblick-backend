package de.nicetoapp.nachbarblickbackend.domain.usecases.refining

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.RefinableAmenity
import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField.*
import de.nicetoapp.nachbarblickbackend.domain.model.Refinement
import de.nicetoapp.nachbarblickbackend.domain.ports.ColumnMethod
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class RefinementPlanTest {
    /** Knows the address of some places */
    private class Method(override val name: String, private vararg val ids: Int) : ColumnMethod {
        override fun find(places: List<RefinableAmenity>) = places.filter { it.id in ids }.map { Refinement(it.id, ADDRESS, name, "") }
    }

    @Test
    fun `the strongest method with an answer wins`() {
        val plan = ColumnPlan(ADDRESS, Method("best", 1), Method("good", 1, 2), WhatTheSourceSays, Method("weak", 1, 2, 3, 4), Method("weakest", 4, 5))
        val store = FakeStore((1..6).map { place(it, AmenityKind.BAKERY, ADDRESS to if (it == 1 || it == 3) "source" else null) })
        RefineAmenities(RefinementPlan(listOf(TablePlan(AmenityKind.BAKERY, columns = listOf(plan))), emptyList()), store).run()
        assertEquals(listOf("best", "good", "source", "weak", "weakest", null), store.places(AmenityKind.BAKERY).all().map { it.address })
    }

    @Test
    fun `a method must stay in its column`() {
        val step = FillColumn(AmenityKind.SCHOOL, NAME, Method("wrong", 1), onlyGaps = false)
        assertThrows<IllegalStateException> { step.refine(FakePlaces(AmenityKind.SCHOOL) { listOf(school(1, "A")) }) }
    }

    @Test
    fun `only the steps for one column`() {
        val types = ColumnPlan(SCHOOL_TYPES, WhatTheSourceSays, SchoolTypeFromName(), SchoolTypeFromWebAddress())
        val address = ColumnPlan(ADDRESS, WhatTheSourceSays, Method("from_list"))
        val table = TablePlan(AmenityKind.SCHOOL, listOf(HideNoRealSchools()), listOf(types, address), listOf(HideSchoolBuildings()))
        val plan = RefinementPlan(listOf(table, TablePlan(AmenityKind.BAKERY)), emptyList())
        assertEquals(
            listOf("no_real_school", "school_types_from_name", "school_types_from_web_address", "address_from_list", "school_buildings"), plan.steps(AmenityKind.SCHOOL).map { it.name },
        )
        assertEquals(listOf("no_real_school", "address_from_list"), plan.steps(AmenityKind.SCHOOL, ADDRESS).map { it.name })
        assertThrows<IllegalArgumentException> { plan.steps(AmenityKind.BAKERY, ADDRESS) }
        assertThrows<IllegalArgumentException> { ColumnPlan(ADDRESS, Method("a")) } // where is the source?
        assertThrows<IllegalArgumentException> { TablePlan(AmenityKind.SCHOOL, columns = listOf(address, address)) }
        assertThrows<IllegalArgumentException> { TablePlan(AmenityKind.BAKERY, columns = listOf(types)) } // a bakery has no school type
        assertThrows<IllegalArgumentException> { RefinementPlan(listOf(table, table), emptyList()) }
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
