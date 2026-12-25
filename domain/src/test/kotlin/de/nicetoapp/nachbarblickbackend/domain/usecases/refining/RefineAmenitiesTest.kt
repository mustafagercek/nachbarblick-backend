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
import org.junit.jupiter.api.assertThrows

class RefineAmenitiesTest {
    private val TYPES = FillColumn(AmenityKind.SCHOOL, SCHOOL_TYPES, SchoolTypeFromName(), onlyGaps = true)
    private val WEB_ADDRESS = FillColumn(AmenityKind.SCHOOL, SCHOOL_TYPES, SchoolTypeFromWebAddress(), onlyGaps = true)
    private val IS_PRIVATE_NAME = FillColumn(AmenityKind.SCHOOL, IS_PRIVATE, SchoolIsPrivateFromName(), onlyGaps = true)

    private fun school(id: Int, name: String?, vararg types: SchoolType, address: String? = null, isPrivate: Boolean? = null, website: String? = null) =
        RefinableAmenity(id, AmenityKind.SCHOOL, name, address, types.toSet(), isPrivate, municipality = "Aalen", website = website)

    private class Places(private val all: List<RefinableAmenity>, private val pairs: List<Pair<Int, Int>>) : RefinablePlaces {
        override fun of(kind: AmenityKind) = all.filter { it.kind == kind }
        override fun nested(kind: AmenityKind) = pairs
        override fun near(kind: AmenityKind, metres: Int) = pairs
        override fun id(sourceId: String, externalId: String, kind: AmenityKind): Int? = null
        override fun covers(id: Int) = true
    }

    private fun RefinementStep.on(vararg places: RefinableAmenity, nested: List<Pair<Int, Int>> = emptyList()) =
        refine(Places(places.toList(), nested)).map { Triple(it.amenityId, it.field, it.value) }

    private fun merge(vararg places: RefinableAmenity, nested: List<Pair<Int, Int>>) =
        MergeNested(listOf(AmenityKind.SCHOOL)).on(*places, nested = nested)

    @Test
    fun `hides what is no regular school`() {
        val names = listOf(null, "VHS-Zentrum", "Jugendmusikschule", "Tanzschule Beispiel", "Eschachschule", "Konstanzschule", "Schillerschule", "Zeppelinschule und Musikschule")
        val hidden = HideNoRealSchools().on(*names.mapIndexed { i, name -> school(i, name) }.toTypedArray())
        assertEquals(listOf(0, 1, 2, 3), hidden.map { it.first })
    }

    @Test
    fun `hides childcare and halls, but no schools with them`() {
        val names = listOf("Kinderhaus Loretto", "Schulkindergarten", "Hochschule Aalen", "Jugendverkehrsschule", "Grundschule und Kindergarten Hegne", "Friedrich-Fröbel-Schule & Kindergarten")
        assertEquals(listOf(0, 1, 2, 3), HideNoRealSchools().on(*names.mapIndexed { i, name -> school(i, name) }.toTypedArray()).map { it.first })
        val buildings = listOf("Sporthalle 3", "Oberer Schulhof", "Turnhalle", "Schulzentrum Rosenfeld mit Schülermensa", "Schulhofschule")
        assertEquals(listOf(0, 1, 2), HideSchoolBuildings().on(*buildings.mapIndexed { i, name -> school(i, name) }.toTypedArray()).map { it.first })
    }

    @Test
    fun `finds the types in the web address`() {
        fun types(name: String, website: String?, vararg known: SchoolType) = WEB_ADDRESS.on(school(1, name, *known, website = website)).map { it.third }
        assertEquals(listOf("{gemeinschaftsschule}"), types("Pestalozzischule", "https://www.pestalozzi-gms.de/start"))
        assertEquals(listOf("{hauptschule,realschule}"), types("Sulzbergschule", "http://www.wrs-rs-tal.de"))
        assertEquals(listOf("{special_needs}"), types("Schule", "https://foerderschule-aalen.de"))
        assertEquals(emptyList<String>(), types("Wilhelm-Röpke-Schule", "https://wrs-ettlingen.de")) // its initials
        assertEquals(emptyList<String>(), types("Wilhelm-Röpkeschule", "https://wrs-ettlingen.de"))
        assertEquals(emptyList<String>(), types("Walahfrid-Strabo Schule", "https://www.ghs-reichenau.de")) // often outdated
        assertEquals(emptyList<String>(), types("Schule", "https://schule.rs/gymnasium"))
        assertEquals(emptyList<String>(), types("Schule", "https://www.pestalozzi-gms.de", PRIMARY))
        assertEquals(emptyList<String>(), types("Schule", null))
    }

    @Test
    fun `finds the types in the name`() {
        fun types(name: String, vararg known: SchoolType) = TYPES.on(school(1, name, *known)).filter { it.second == SCHOOL_TYPES }.map { it.third }
        assertEquals(listOf("{gymnasium}"), types("Scheffelgymnasium"))
        assertEquals(listOf("{primary,hauptschule}"), types("Schillerschule Grund- und Werkrealschule"))
        assertEquals(listOf("{primary,hauptschule,realschule}"), types("Grund-, Werkreal- und Realschule"))
        assertEquals(listOf("{special_needs}"), types("Schule für Hörgeschädigte St. Josef"))
        assertEquals(listOf("{primary,hauptschule}"), types("GWRS Kippenheim"))
        assertEquals(emptyList<String>(), types("Schillerschule"))
        assertEquals(emptyList<String>(), types("Scheffelgymnasium", VOCATIONAL)) // the source knows better
    }

    @Test
    fun `private only if the name says so and nothing else is known`() {
        fun isPrivate(name: String, known: Boolean? = null) = IS_PRIVATE_NAME.on(school(1, name, isPrivate = known)).any { it.second == IS_PRIVATE }
        assertEquals(listOf(true, false, false, false),
            listOf(isPrivate("Freie Waldorfschule Aalen"), isPrivate("Freie Schule", known = false), isPrivate("Grundschule Freiburg"), isPrivate("Katholische Grundschule")))
    }

    @Test
    fun `public if the name says so`() {
        fun isPrivate(name: String) = IS_PRIVATE_NAME.on(school(1, name)).singleOrNull { it.second == IS_PRIVATE }?.third
        assertEquals(listOf("false", "false", null, "true"),
            listOf("Städtisches Kolleg", "Staatliches Kolleg", "Staatlich anerkannte Schule", "Christliche Schule Aalen e.V.").map(::isPrivate))
    }

    @Test
    fun `a duplicate gives its website`() {
        val result = MergeNearby(listOf(AmenityKind.SCHOOL)).on(school(1, "A", address = "Weg 1"), school(2, "A", website = "https://a.de"), nested = listOf(1 to 2))
        assertEquals(setOf(Triple(2, DUPLICATE_OF, "1"), Triple(1, WEBSITE, "https://a.de")), result.toSet())
    }

    @Test
    fun `the same name nearby becomes one`() {
        fun nearby(vararg places: RefinableAmenity, near: List<Pair<Int, Int>>) = MergeNearby(listOf(AmenityKind.SCHOOL)).on(*places, nested = near).toSet()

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
            nested = listOf(1 to 2, 1 to 3),
        )
        assertEquals(setOf(Triple(1, DUPLICATE_OF, "2"), Triple(3, DUPLICATE_OF, "2"), Triple(2, SCHOOL_TYPES, "{primary}")), result.toSet())
    }

    @Test
    fun `several schools stay, the shared grounds go`() {
        val result = merge(
            school(1, "Adalbert-Stifter-Realschule Schefold-Gymnasium", REALSCHULE, GYMNASIUM),
            school(2, "Adalbert-Stifter-Realschule", REALSCHULE), school(3, "Scheffold-Gymnasium", GYMNASIUM),
            nested = listOf(1 to 2, 1 to 3),
        )
        assertEquals(listOf(Triple(1, HIDDEN, "true")), result)
    }

    @Test
    fun `a building in grounds in a campus`() {
        val result = merge(
            school(1, "Schulzentrum Nord"), school(2, "Goethe-Gymnasium", GYMNASIUM), school(3, "Goethe-Gymnasium Altbau", GYMNASIUM), school(4, "Realschule Nord", REALSCHULE),
            nested = listOf(2 to 3, 1 to 2, 1 to 3, 1 to 4),
        )
        assertEquals(setOf(Triple(3, DUPLICATE_OF, "2"), Triple(1, HIDDEN, "true")), result.toSet())
    }

    @Test
    fun `buildings are no schools`() {
        val nested = listOf(1 to 2, 1 to 3)
        assertEquals(
            setOf(Triple(2, DUPLICATE_OF, "1"), Triple(3, DUPLICATE_OF, "1")),
            merge(school(1, "Waldorfschule", WALDORF), school(2, "Hauptgebäude"), school(3, "Turnhalle"), nested = nested).toSet(),
        )
        assertEquals(
            setOf(Triple(2, DUPLICATE_OF, "1"), Triple(3, DUPLICATE_OF, "1")),
            merge(school(1, "Freie Waldorfschule", WALDORF), school(2, "Saal"), school(3, "Gewächshaus"), nested = nested).toSet(),
        )
        assertEquals(
            setOf(Triple(1, HIDDEN, "true"), Triple(4, HIDDEN, "true")),
            merge(school(1, "Schulzentrum"), school(2, "Uhlandschule"), school(3, "Schillerschule"), school(4, "Aula"), nested = nested + (1 to 4)).toSet(),
        )
    }

    @Test
    fun `a building gives its address and website, but not its name`() {
        assertEquals(
            setOf(Triple(2, DUPLICATE_OF, "1"), Triple(1, ADDRESS, "Weg 1"), Triple(1, WEBSITE, "https://a.de")),
            merge(school(1, "Uhlandschule"), school(2, "Hauptgebäude", address = "Weg 1", website = "https://a.de"), nested = listOf(1 to 2)).toSet(),
        )
    }

    @Test
    fun `the name of the town makes no duplicate, but a better name`() {
        assertEquals(emptyList<Any>(), merge(school(1, "Berufliches Schulzentrum Aalen"), school(2, "Technische Schule Aalen"), nested = listOf(1 to 2)))
        assertEquals(
            setOf(Triple(1, DUPLICATE_OF, "2"), Triple(2, NAME, "Grundschule Aalen")),
            merge(school(1, "Grundschule Aalen", PRIMARY), school(2, "Grundschule", PRIMARY, address = "Weg 1"), nested = listOf(1 to 2)).toSet(),
        )
    }

    @Test
    fun `different schools stay`() {
        assertEquals(emptyList<Any>(), merge(school(1, "Schiller-Realschule", REALSCHULE), school(2, "Schiller-Gymnasium", GYMNASIUM), nested = listOf(1 to 2)))
        assertEquals(emptyList<Any>(), merge(school(1, "Grundschule Hardt", PRIMARY), school(2, "Grundschule Rehnenhof", PRIMARY), nested = listOf(1 to 2)))
    }

    @Test
    fun `runs the steps in order`() {
        val saved = mutableListOf<String>()
        val store = object : RefinementStore {
            override fun <T> tryOut(scope: RefineScope, work: (RefinablePlaces, (RefinementStep, Int, List<Refinement>) -> Unit) -> T): T = throw UnsupportedOperationException()
            override fun <T> rebuild(scope: RefineScope, work: (RefinablePlaces, (RefinementStep, Int, List<Refinement>) -> Unit) -> T) =
                work(Places(listOf(school(1, null)), emptyList())) { step, order, found -> saved += "$order ${step.name} ${found.size}" }
        }
        val result = RefineAmenities(listOf(HideNoRealSchools(), TYPES), store).run()
        assertEquals(listOf("0 no_real_school 1", "1 school_types_from_name 0"), saved)
        assertEquals(mapOf(HIDDEN to 1), result.first().findings)
        assertThrows<IllegalArgumentException> { RefineAmenities(listOf(HideNoRealSchools(), HideNoRealSchools()), store) }
    }
}
