package de.nicetoapp.nachbarblickbackend.pipelines.places.sources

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
        assertEquals(setOf(PRIMARY) to false, details("grades" to "1 - 4", "operator" to "Zollernalbkreis"))
        assertEquals(emptySet<Any>() to true, details("grades" to "1-10", "operator" to "Kolping Schulen gGmbH"))
        assertEquals(setOf(REALSCHULE) to null, details("name" to "Sandhofenschule", "alt_name" to "Sandhofen Realschule"))
        assertEquals(emptySet<Any>() to null, details("name" to "Gemeinschaftsschule Achern", "alt_name" to "Hauptschule"))
        assertEquals(emptySet<Any>() to null, details("name" to "Gustav-Heinemann-Schule", "short_name" to "GHS"))
        assertEquals(emptySet<Any>() to null, details("name" to "Schule", "description" to "Außenstelle der Grundschule"))
    }

    @Test
    fun `reads address and website`() {
        assertEquals("Weg 1a", address(mapOf("addr:street" to "Weg", "addr:housenumber" to "1a")))
        assertEquals("Hinterhof 3", address(mapOf("addr:place" to "Hinterhof", "addr:housenumber" to "3")))
        assertEquals(null, address(mapOf("addr:place" to "Hinterhof")))
        assertEquals("https://a.de", website(mapOf("website" to "a.de; b.de")))
        assertEquals("http://a.de/x", website(mapOf("website" to "yes", "contact:website" to "http://a.de/x")))
        assertEquals(null, website(emptyMap()))
    }

    @Test
    fun `finds the specialty of a doctor`() {
        fun specialties(vararg tags: Pair<String, String>) = doctorDetails(mapOf(*tags)).specialties
        assertEquals(setOf(GENERAL, INTERNAL), specialties("healthcare:speciality" to "general; internal;covid19", "name" to "Augenarzt"))
        assertEquals(setOf(PAEDIATRICS), specialties("name" to "Kinderarztpraxis Beispiel"))
        assertEquals(emptySet<Any>(), specialties("name" to "Dr. Erika Beispiel"))
        assertEquals(setOf(CHILD_PSYCHIATRY), specialties("description" to "Kinder- und Jugendpsychiatrie"))
        assertEquals(setOf(NEUROLOGY, PSYCHIATRY), specialties("healthcare:speciality" to "neuropsychiatry"))
        assertEquals(emptySet<Any>(), specialties("name" to "Praxis für Mund-, Kiefer- und Gesichtschirurgie"))
        assertEquals(setOf(PLASTIC_SURGERY), specialties("name" to "Plastische Chirurgie Aalen"))
        assertEquals(setOf(PSYCHOTHERAPY), specialties("healthcare" to "psychotherapist"))
    }
}
