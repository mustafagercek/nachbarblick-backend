package de.nicetoapp.nachbarblickbackend.pipelines.schools.steps

import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.CleaningRule
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinableAmenity
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.words

/**
 * CLEANING: takes out entries that are no regular school.
 *
 * Why: OpenStreetMap also has adult education, dance schools and unnamed buildings as "school".
 *
 * Example:
 * ```
 * (no name)                             -> hidden, "no name"
 * "VHS-Zentrum"                         -> hidden, "no regular school"
 * "Tanzschule Beispiel"                 -> hidden, "no regular school"
 * "Hort an der Eichrodtschule"          -> hidden, "childcare, no school"
 * "Kolping Akademie"                    -> stays, some academies and boarding schools are schools
 * "Kinderhaus Loretto"                  -> hidden, "childcare, no school"
 * "Grundschule und Kindergarten Hegne"  -> stays, it is a school too
 * "Eschachschule"                       -> stays, although "schach" is in it
 * ```
 */
class HideNoRealSchools : CleaningRule {
    override val name = "no_real_school"

    override fun reject(place: RefinableAmenity): String? {
        val name = place.name
        return when {
            name.isNullOrBlank() -> "no name"
            NO_SCHOOL.containsMatchIn(name) -> "no regular school"
            CARE.containsMatchIn(name) -> "childcare, no school"
            // "Grundschule und Kindergarten Hegne" is a school
            CHILDCARE.containsMatchIn(name) && !SCHOOL.containsMatchIn(name) && schoolTypesIn(name).isEmpty() -> "childcare, no school"
            else -> null
        }
    }

    private companion object {
        val NO_SCHOOL = words(
            """\bvhs\b|volkshochschul|(?<!schule und )musikschul|music school|kunstschul|nachhilfe|lernstudio|schülerhilfe|""" +
                """verkehrsschul|hundeschul|yogaschul|bibelschul|abendakademie|kinderakademie|schulamt|hochschule\b|\bdhbw\b|""" +
                """heilpraktiker|meditation|tagungshaus|jugendhilfe|feuerwehr|^forstlich|waldklassenzimmer|lernwissenschaft|psychoanalyse|""" +
                """goethe.institut|institut fran[cç]ais|(wissens|perlen)werkstatt|""" +
                // Only whole words: not Eschachschule, not Konstanzschule
                """\b(tanz|ballett|fahr|schach|sprach|sprachen)schul""",
        )
        /** Also if the name of the school is in it. Only at the start: "Grundschule im Ebnet – Hort" is a school */
        val CARE = words("""^(hort|kernzeit|schulkindbetreuung|schülerhaus)""")
        val CHILDCARE = words("""kindertages|kindergarten|\bkita\b|kinderhaus|tageseinrichtung""")
        val SCHOOL = words("""schule\b|schulzentrum""")
    }
}
