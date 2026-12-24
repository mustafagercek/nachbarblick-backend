package de.nicetoapp.nachbarblickbackend.adapters.sources

import de.nicetoapp.nachbarblickbackend.domain.model.DoctorSpecialty.*
import de.nicetoapp.nachbarblickbackend.domain.model.SchoolType.*
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class OsmDetailsTest {
    @Test
    fun `only what the tags of a school say`() {
        fun details(vararg tags: Pair<String, String>) = schoolDetails(mapOf(*tags)).let { it.types to it.isPrivate }
        assertEquals(setOf(PRIMARY, HAUPTSCHULE) to null, details("school:de" to "Grund- und Hauptschule"))
        assertEquals(setOf(PRIMARY) to false, details("isced:level" to "1", "operator" to "Stadt Aalen"))
        assertEquals(emptySet<Any>() to true, details("name" to "Realschule", "operator:type" to "private_non_profit"))
        assertEquals(emptySet<Any>() to null, details("name" to "Freie Schule"))
    }

    @Test
    fun `finds the specialty of a doctor`() {
        fun specialties(vararg tags: Pair<String, String>) = doctorDetails(mapOf(*tags)).specialties
        assertEquals(setOf(GENERAL, INTERNAL), specialties("healthcare:speciality" to "general; internal;covid19", "name" to "Augenarzt"))
        assertEquals(setOf(PAEDIATRICS), specialties("name" to "Kinderarztpraxis Beispiel"))
        assertEquals(emptySet<Any>(), specialties("name" to "Dr. Erika Beispiel"))
    }
}
