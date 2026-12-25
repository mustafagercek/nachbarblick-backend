package de.nicetoapp.nachbarblickbackend.pipelines.places.enrichment

import de.nicetoapp.nachbarblickbackend.domain.model.SchoolType
import de.nicetoapp.nachbarblickbackend.domain.model.SchoolType.*
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinedField.*
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.Enrich
import de.nicetoapp.nachbarblickbackend.pipelines.places.on
import de.nicetoapp.nachbarblickbackend.pipelines.places.school
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.enrichment.SchoolIsPrivateFromName
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.enrichment.SchoolTypeFromName
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.enrichment.SchoolTypeFromWebAddress
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class EnrichmentTest {
    private val types = Enrich(SCHOOL_TYPES, SchoolTypeFromName(), onlyGaps = true)
    private val webAddress = Enrich(SCHOOL_TYPES, SchoolTypeFromWebAddress(), onlyGaps = true)
    private val privateFromName = Enrich(IS_PRIVATE, SchoolIsPrivateFromName(), onlyGaps = true)

    @Test
    fun `finds the types in the web address`() {
        fun types(name: String, website: String?, vararg known: SchoolType) = webAddress.on(school(1, name, *known, website = website)).map { it.third }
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
        fun types(name: String, vararg known: SchoolType) = types.on(school(1, name, *known)).filter { it.second == SCHOOL_TYPES }.map { it.third }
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
        fun isPrivate(name: String, known: Boolean? = null) = privateFromName.on(school(1, name, isPrivate = known)).any { it.second == IS_PRIVATE }
        assertEquals(listOf(true, false, false, false),
            listOf(isPrivate("Freie Waldorfschule Aalen"), isPrivate("Freie Schule", known = false), isPrivate("Grundschule Freiburg"), isPrivate("Katholische Grundschule")))
    }

    @Test
    fun `public if the name says so`() {
        fun isPrivate(name: String) = privateFromName.on(school(1, name)).singleOrNull { it.second == IS_PRIVATE }?.third
        assertEquals(listOf("false", "false", null, "true"),
            listOf("Städtisches Kolleg", "Staatliches Kolleg", "Staatlich anerkannte Schule", "Christliche Schule Aalen e.V.").map(::isPrivate))
    }
}
