package de.nicetoapp.nachbarblickbackend.domain.usecases.refining

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.RefineScope
import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField.*
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.cleaning.HideNoRealSchools
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.enrichment.SchoolTypeFromName
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.enrichment.WhatTheSourceSays
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.measurement.uselessSteps
import de.nicetoapp.nachbarblickbackend.domain.usecases.refining.resolution.MergeNearby
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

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
}
