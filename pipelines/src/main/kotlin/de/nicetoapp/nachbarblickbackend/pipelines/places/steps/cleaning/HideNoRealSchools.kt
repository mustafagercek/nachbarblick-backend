package de.nicetoapp.nachbarblickbackend.pipelines.places.steps.cleaning

import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.CleaningRule
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinableAmenity
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.schoolTypesIn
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
            // "Grundschule und Kindergarten Hegne" is a school
            CHILDCARE.containsMatchIn(name) && !SCHOOL.containsMatchIn(name) && schoolTypesIn(name).isEmpty() -> "childcare, no school"
            else -> null
        }
    }

    private companion object {
        val NO_SCHOOL = words(
            """\bvhs\b|volkshochschul|(?<!schule und )musikschul|music school|kunstschul|nachhilfe|lernstudio|schülerhilfe|""" +
                """verkehrsschul|hundeschul|yogaschul|bibelschul|abendakademie|kinderakademie|schulamt|hochschule\b|\bdhbw\b|""" +
                // Only whole words: not Eschachschule, not Konstanzschule
                """\b(tanz|ballett|fahr|schach|sprach|sprachen)schul""",
        )
        val CHILDCARE = words("""kindertages|kindergarten|\bkita\b|kinderhaus|tageseinrichtung""")
        val SCHOOL = words("""schule\b|schulzentrum""")
    }
}
