package de.nicetoapp.nachbarblickbackend.pipelines.schools.steps

import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.Clean
import de.nicetoapp.nachbarblickbackend.pipelines.places.on
import de.nicetoapp.nachbarblickbackend.pipelines.places.school
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CleaningTest {
    @Test
    fun `hides what is no regular school`() {
        val names = listOf(null, "VHS-Zentrum", "Jugendmusikschule", "Tanzschule Beispiel", "Eschachschule", "Konstanzschule", "Schillerschule", "Zeppelinschule und Musikschule")
        val hidden = Clean(HideNoRealSchools()).on(*names.mapIndexed { i, name -> school(i, name) }.toTypedArray())
        assertEquals(listOf(0, 1, 2, 3), hidden.map { it.first })
    }

    @Test
    fun `hides other places to learn, but not what could be a school`() {
        val names = listOf(
            "Paracelsus Heilpraktikerschule", "Goethe Institut Mannheim", "Hort an der Eichrodtschule", "Kernzeitbetreuung Oberkirchberg",
            "Grundschule im Ebnet – Hort", "Akademie für Kommunikation", "Internat Schloss Salem", "Forstbergschule", "Dorothea-Hortulan-Schule",
        )
        assertEquals(listOf(0, 1, 2, 3), Clean(HideNoRealSchools()).on(*names.mapIndexed { i, name -> school(i, name) }.toTypedArray()).map { it.first })
    }

    @Test
    fun `hides childcare, but no schools with it`() {
        val names = listOf("Kinderhaus Loretto", "Schulkindergarten", "Hochschule Aalen", "Jugendverkehrsschule", "Grundschule und Kindergarten Hegne", "Friedrich-Fröbel-Schule & Kindergarten")
        assertEquals(listOf(0, 1, 2, 3), Clean(HideNoRealSchools()).on(*names.mapIndexed { i, name -> school(i, name) }.toTypedArray()).map { it.first })
    }
}
