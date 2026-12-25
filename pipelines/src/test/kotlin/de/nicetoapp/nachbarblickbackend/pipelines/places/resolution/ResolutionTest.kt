package de.nicetoapp.nachbarblickbackend.pipelines.places.resolution

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.SchoolType.*
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinedField.*
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.Resolve
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinableAmenity
import de.nicetoapp.nachbarblickbackend.pipelines.places.on
import de.nicetoapp.nachbarblickbackend.pipelines.places.place
import de.nicetoapp.nachbarblickbackend.pipelines.places.school
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.resolution.HideSchoolBuildings
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.resolution.MergeNearby
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.resolution.MergeNested
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ResolutionTest {
    private fun merge(vararg places: RefinableAmenity, pairs: List<Pair<Int, Int>>) = Resolve(MergeNested()).on(*places, pairs = pairs)

    @Test
    fun `a duplicate gives its website`() {
        val result = Resolve(MergeNearby()).on(school(1, "A", address = "Weg 1"), school(2, "A", website = "https://a.de"), pairs = listOf(1 to 2))
        assertEquals(setOf(Triple(2, DUPLICATE_OF, "1"), Triple(1, WEBSITE, "https://a.de")), result.toSet())
    }

    @Test
    fun `the same name nearby becomes one`() {
        fun nearby(vararg places: RefinableAmenity, near: List<Pair<Int, Int>>) = Resolve(MergeNearby()).on(*places, pairs = near).toSet()

        // the one with an address stays and gets what the other one knows
        assertEquals(
            setOf(Triple(1, DUPLICATE_OF, "2"), Triple(2, SCHOOL_TYPES, "{primary}")),
            nearby(school(1, "Café-Schule", PRIMARY), school(2, "CAFÉ SCHULE", address = "Weg 1"), near = listOf(1 to 2)),
        )
        // similar, unnamed or of another type
        assertEquals(emptySet<Any>(), nearby(school(1, "Stemke"), school(2, "Stemkes Schule"), near = listOf(1 to 2)))
        assertEquals(emptySet<Any>(), nearby(school(1, null), school(2, null), near = listOf(1 to 2)))
        assertEquals(emptySet<Any>(), nearby(school(1, "Schiller", PRIMARY), school(2, "Schiller", GYMNASIUM), near = listOf(1 to 2)))
        // 3 is near 2, but not near 1, which stays
        assertEquals(setOf(Triple(2, DUPLICATE_OF, "1")), nearby(school(1, "A"), school(2, "A"), school(3, "A"), near = listOf(1 to 2, 2 to 3)))
    }

    @Test
    fun `building and grounds become one`() {
        val result = merge(
            school(1, "Klösterleschule Grundschule", PRIMARY), school(2, "Klösterleschule", address = "Weg 1"), school(3, null),
            pairs = listOf(1 to 2, 1 to 3),
        )
        assertEquals(setOf(Triple(1, DUPLICATE_OF, "2"), Triple(3, DUPLICATE_OF, "2"), Triple(2, SCHOOL_TYPES, "{primary}")), result.toSet())
    }

    @Test
    fun `several schools stay, the shared grounds go`() {
        val result = merge(
            school(1, "Adalbert-Stifter-Realschule Schefold-Gymnasium", REALSCHULE, GYMNASIUM),
            school(2, "Adalbert-Stifter-Realschule", REALSCHULE), school(3, "Scheffold-Gymnasium", GYMNASIUM),
            pairs = listOf(1 to 2, 1 to 3),
        )
        assertEquals(listOf(Triple(1, HIDDEN, "true")), result)
    }

    @Test
    fun `a building in grounds in a campus`() {
        val result = merge(
            school(1, "Schulzentrum Nord"), school(2, "Goethe-Gymnasium", GYMNASIUM), school(3, "Goethe-Gymnasium Altbau", GYMNASIUM), school(4, "Realschule Nord", REALSCHULE),
            pairs = listOf(2 to 3, 1 to 2, 1 to 3, 1 to 4),
        )
        assertEquals(setOf(Triple(3, DUPLICATE_OF, "2"), Triple(1, HIDDEN, "true")), result.toSet())
    }

    @Test
    fun `buildings are no schools`() {
        val nested = listOf(1 to 2, 1 to 3)
        assertEquals(
            setOf(Triple(2, DUPLICATE_OF, "1"), Triple(3, DUPLICATE_OF, "1")),
            merge(school(1, "Waldorfschule", WALDORF), school(2, "Hauptgebäude"), school(3, "Turnhalle"), pairs = nested).toSet(),
        )
        assertEquals(
            setOf(Triple(2, DUPLICATE_OF, "1"), Triple(3, DUPLICATE_OF, "1")),
            merge(school(1, "Freie Waldorfschule", WALDORF), school(2, "Saal"), school(3, "Gewächshaus"), pairs = nested).toSet(),
        )
        assertEquals(
            setOf(Triple(1, HIDDEN, "true"), Triple(4, HIDDEN, "true")),
            merge(school(1, "Schulzentrum"), school(2, "Uhlandschule"), school(3, "Schillerschule"), school(4, "Aula"), pairs = nested + (1 to 4)).toSet(),
        )
    }

    @Test
    fun `a building gives its address and website, but not its name`() {
        assertEquals(
            setOf(Triple(2, DUPLICATE_OF, "1"), Triple(1, ADDRESS, "Weg 1"), Triple(1, WEBSITE, "https://a.de")),
            merge(school(1, "Uhlandschule"), school(2, "Hauptgebäude", address = "Weg 1", website = "https://a.de"), pairs = listOf(1 to 2)).toSet(),
        )
    }

    @Test
    fun `the name of the town makes no duplicate, but a better name`() {
        assertEquals(emptyList<Any>(), merge(school(1, "Berufliches Schulzentrum Aalen"), school(2, "Technische Schule Aalen"), pairs = listOf(1 to 2)))
        assertEquals(
            setOf(Triple(1, DUPLICATE_OF, "2"), Triple(2, NAME, "Grundschule Aalen")),
            merge(school(1, "Grundschule Aalen", PRIMARY), school(2, "Grundschule", PRIMARY, address = "Weg 1"), pairs = listOf(1 to 2)).toSet(),
        )
    }

    @Test
    fun `different schools stay`() {
        assertEquals(emptyList<Any>(), merge(school(1, "Schiller-Realschule", REALSCHULE), school(2, "Schiller-Gymnasium", GYMNASIUM), pairs = listOf(1 to 2)))
        assertEquals(emptyList<Any>(), merge(school(1, "Grundschule Hardt", PRIMARY), school(2, "Grundschule Rehnenhof", PRIMARY), pairs = listOf(1 to 2)))
    }

    @Test
    fun `merges by lists only if they fit, for every kind`() {
        fun doctor(id: Int, specialties: String?, address: String? = null) = place(id, AmenityKind.DOCTOR, NAME to "Praxis", SPECIALTIES to specialties, ADDRESS to address)
        val near = listOf(1 to 2)
        assertEquals(emptyList<Any>(), Resolve(MergeNearby()).on(doctor(1, "{general}"), doctor(2, "{urology}"), pairs = near))
        // Doctors have no names in reality, this only shows that other lists work the same
        assertEquals(setOf(Triple(1, DUPLICATE_OF, "2"), Triple(2, SPECIALTIES, "{general,internal}")),
            Resolve(MergeNearby()).on(doctor(1, "{general,internal}"), doctor(2, "{general}", "Weg 1"), pairs = near).toSet())
    }

    @Test
    fun `hides leftover halls and yards`() {
        val buildings = listOf("Sporthalle 3", "Oberer Schulhof", "Turnhalle", "Schulzentrum Rosenfeld mit Schülermensa", "Schulhofschule")
        assertEquals(listOf(0, 1, 2), Resolve(HideSchoolBuildings()).on(*buildings.mapIndexed { i, name -> school(i, name) }.toTypedArray()).map { it.first })
    }
}
