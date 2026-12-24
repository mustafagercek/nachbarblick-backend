package de.nicetoapp.nachbarblickbackend.adapters.sources

import de.nicetoapp.nachbarblickbackend.domain.model.DoctorSpecialty.*
import de.nicetoapp.nachbarblickbackend.domain.model.SchoolType.*
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class OsmDetailsTest {
    private fun types(name: String) = schoolDetails(mapOf("name" to name)).types

    @Test
    fun `finds the type of a school`() {
        assertEquals(setOf(GYMNASIUM), types("Scheffelgymnasium"))
        assertEquals(setOf(PRIMARY, HAUPTSCHULE), types("Schillerschule Grund- und Werkrealschule"))
        assertEquals(setOf(PRIMARY, HAUPTSCHULE, REALSCHULE), types("Grund-, Werkreal- und Realschule"))
        assertEquals(setOf(VOCATIONAL), types("Kaufmännische Schule Aalen"))
        assertEquals(emptySet<Any>(), types("Schillerschule"))
        assertEquals(setOf(PRIMARY), schoolDetails(mapOf("name" to "Schillerschule", "isced:level" to "1")).types)
    }

    @Test
    fun `private only if there is a sign for it`() {
        fun isPrivate(vararg tags: Pair<String, String>) = schoolDetails(mapOf(*tags)).isPrivate
        assertEquals(true, isPrivate("name" to "Freie Waldorfschule Aalen"))
        assertEquals(true, isPrivate("name" to "Schule", "operator:type" to "private_non_profit"))
        assertEquals(false, isPrivate("name" to "Schule", "operator" to "Stadt Aalen"))
        assertEquals(false, isPrivate("name" to "Freie Schule", "operator:type" to "public"))
        assertEquals(null, isPrivate("name" to "Grundschule Freiburg"))
        assertEquals(null, isPrivate("name" to "Katholische Grundschule"))
    }

    @Test
    fun `finds the specialty of a doctor`() {
        fun specialties(vararg tags: Pair<String, String>) = doctorDetails(mapOf(*tags)).specialties
        assertEquals(setOf(GENERAL, INTERNAL), specialties("healthcare:speciality" to "general; internal;covid19", "name" to "Augenarzt"))
        assertEquals(setOf(PAEDIATRICS), specialties("name" to "Kinderarztpraxis Beispiel"))
        assertEquals(emptySet<Any>(), specialties("name" to "Dr. Erika Beispiel"))
    }
}
