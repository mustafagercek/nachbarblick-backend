package de.nicetoapp.nachbarblickbackend.pipelines.schools.steps

import de.nicetoapp.nachbarblickbackend.domain.model.GeoPoint
import de.nicetoapp.nachbarblickbackend.pipelines.places.school
import de.nicetoapp.nachbarblickbackend.pipelines.schools.sources.KULTUS_SCHOOLS
import de.nicetoapp.nachbarblickbackend.pipelines.schools.sources.officialSchools
import de.nicetoapp.nachbarblickbackend.pipelines.shared.RawRecord
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SchoolTypeFromOfficialListTest {
    private val here = GeoPoint(48.8, 10.1)
    private fun north(metres: Int) = GeoPoint(here.lat + metres / 111_200.0, here.lon)
    private fun entry(name: String, metres: Int, category: String = "education") = RawRecord(name, mapOf("locatorName" to name, "serviceType" to category), north(metres))

    /** The type of a school with this [name] in Aalen */
    private fun find(name: String, vararg entries: RawRecord): String? =
        SchoolTypeFromOfficialList(KULTUS_SCHOOLS) { officialSchools(entries.toList()) }.find(listOf(school(1, name).copy(location = here))).singleOrNull()?.value

    @Test
    fun `finds a school by its name and place`() {
        assertEquals("{gemeinschaftsschule}", find("Hieberschule", entry("Hieberschule Gemeinschaftsschule", 300), entry("Grundschule Nord", 10)))
        assertEquals("{primary}", find("Hans-Thoma-Schule", entry("Hans-Thoma-Grundschule Aalen", 100)))
        assertEquals(null, find("Hieberschule", entry("Hieberschule Gemeinschaftsschule", 900)))
    }

    @Test
    fun `being close or in the same town is not enough`() {
        assertEquals(null, find("Otto-Raupp-Schule", entry("Grundschule Nord", 10)))
        assertEquals(null, find("Schule Aalen", entry("Werkrealschule Aalen", 10)))
    }

    @Test
    fun `takes the closest of two schools with the same name, and all entries of one school`() {
        assertEquals("{primary}", find("Schillerschule", entry("Schillerschule Grundschule", 50), entry("Schillerschule Realschule", 500)))
        assertEquals("{realschule,gymnasium}", find("Schillerschule", entry("Schillerschule Gymnasium", 50), entry("Schillerschule Realschule", 60)))
    }

    @Test
    fun `uses the category only for primary schools, and no kindergartens`() {
        assertEquals("{primary}", find("Schillerschule", entry("Schillerschule", 50, "primaryEducation")))
        assertEquals(null, find("Schillerschule", entry("Schillerschule", 50)))
        assertEquals(null, find("Schillerschule", entry("Schulkindergarten Schillerschule Sonderpädagogisch", 50)))
    }
}
