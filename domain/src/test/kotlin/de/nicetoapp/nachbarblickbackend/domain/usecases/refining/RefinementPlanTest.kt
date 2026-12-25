package de.nicetoapp.nachbarblickbackend.domain.usecases.refining

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.RefinableAmenity
import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField.*
import de.nicetoapp.nachbarblickbackend.domain.model.Refinement
import de.nicetoapp.nachbarblickbackend.domain.ports.ColumnMethod
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinablePlaces
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class RefinementPlanTest {
    /** Knows the address of some places */
    private class Method(override val name: String, private vararg val ids: Int) : ColumnMethod {
        override fun find(places: List<RefinableAmenity>) = places.filter { it.id in ids }.map { Refinement(it.id, ADDRESS, name, "") }
    }

    /** Applies the steps one after the other, the last finding counts */
    private fun addresses(plan: ColumnPlan, vararg places: Pair<Int, String?>): Map<Int, String?> {
        val current = places.toMap().toMutableMap()
        for (step in plan.steps) {
            val visible = object : RefinablePlaces {
                override fun of(kind: AmenityKind) = current.map { RefinableAmenity(it.key, kind, "A", it.value) }
                override fun nested(kind: AmenityKind) = emptyList<Pair<Int, Int>>()
                override fun near(kind: AmenityKind, metres: Int) = emptyList<Pair<Int, Int>>()
                override fun id(sourceId: String, externalId: String, kind: AmenityKind): Int? = null
                override fun covers(id: Int) = true
            }
            step.refine(visible).forEach { current[it.amenityId] = it.value }
        }
        return current
    }

    @Test
    fun `the strongest method with an answer wins`() {
        val plan = ColumnPlan(AmenityKind.SCHOOL, ADDRESS, listOf(Method("best", 1), Method("good", 1, 2), WhatTheSourceSays, Method("weak", 1, 2, 3, 4), Method("weakest", 4, 5)))
        assertEquals(
            mapOf(1 to "best", 2 to "good", 3 to "source", 4 to "weak", 5 to "weakest", 6 to null),
            addresses(plan, 1 to "source", 2 to null, 3 to "source", 4 to null, 5 to null, 6 to null),
        )
    }

    @Test
    fun `a method must stay in its column`() {
        val step = FillColumn(AmenityKind.SCHOOL, NAME, Method("wrong", 1), onlyGaps = false)
        val places = listOf(RefinableAmenity(1, AmenityKind.SCHOOL, "A", null))
        assertThrows<IllegalStateException> {
            step.refine(object : RefinablePlaces {
                override fun of(kind: AmenityKind) = places
                override fun nested(kind: AmenityKind) = emptyList<Pair<Int, Int>>()
                override fun near(kind: AmenityKind, metres: Int) = emptyList<Pair<Int, Int>>()
                override fun id(sourceId: String, externalId: String, kind: AmenityKind): Int? = null
                override fun covers(id: Int) = true
            })
        }
    }

    @Test
    fun `only the steps for one column`() {
        val types = ColumnPlan(AmenityKind.SCHOOL, SCHOOL_TYPES, listOf(WhatTheSourceSays, SchoolTypeFromName(), SchoolTypeFromWebAddress()))
        val address = ColumnPlan(AmenityKind.SCHOOL, ADDRESS, listOf(WhatTheSourceSays, Method("from_list")))
        val plan = RefinementPlan(listOf(HideNoRealSchools()), listOf(types, address), listOf(HideSchoolBuildings()), emptyList())
        assertEquals(
            listOf("no_real_school", "school_types_from_name", "school_types_from_web_address", "school_address_from_list", "school_buildings"), plan.steps.map { it.name },
        )
        assertEquals(listOf("no_real_school", "school_address_from_list"), plan.only(AmenityKind.SCHOOL, ADDRESS).map { it.name })
        assertThrows<IllegalArgumentException> { plan.only(AmenityKind.BAKERY, ADDRESS) }
        assertThrows<IllegalArgumentException> { ColumnPlan(AmenityKind.SCHOOL, ADDRESS, listOf(Method("a"))) } // where is the source?
        assertThrows<IllegalArgumentException> { RefinementPlan(emptyList(), listOf(address, address), emptyList(), emptyList()) }
    }
}
