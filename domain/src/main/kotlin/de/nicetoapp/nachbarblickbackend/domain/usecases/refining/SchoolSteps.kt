package de.nicetoapp.nachbarblickbackend.domain.usecases.refining

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.Refinement
import de.nicetoapp.nachbarblickbackend.domain.model.SchoolType
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinablePlaces
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinementStep

/** Hides schools without a name, and adult education and leisure courses */
class HideNoRealSchools : RefinementStep {
    override val name = "no_real_school"

    override fun refine(places: RefinablePlaces) = places.of(AmenityKind.SCHOOL).mapNotNull {
        when {
            it.name.isNullOrBlank() -> Refinement.hidden(it.id, "no name")
            NO_SCHOOL.containsMatchIn(it.name) -> Refinement.hidden(it.id, "no regular school")
            else -> null
        }
    }

    private companion object {
        val NO_SCHOOL = words(
            """\bvhs\b|volkshochschul|(?<!schule und )musikschul|music school|kunstschul|nachhilfe|lernstudio|schülerhilfe|""" +
                // Only whole words: not Eschachschule, not Konstanzschule
                """\b(tanz|ballett|fahr|schach|sprach|sprachen)schul""",
        )
    }
}

/**
 * Many schools have their type in the name: "Remstal-Gymnasium". One school can have several, "Grund- und Realschule".
 * What the source says itself is kept. "Schillerschule" stays unknown.
 */
class SchoolTypeFromName : RefinementStep {
    override val name = "school_type_from_name"

    override fun refine(places: RefinablePlaces) = places.of(AmenityKind.SCHOOL).flatMap { school ->
        val name = school.name.orEmpty()
        val types = TYPES.filterValues { it.containsMatchIn(name) }.keys
        listOfNotNull(
            Refinement.schoolTypes(school.id, types, "from the name").takeIf { types.isNotEmpty() && school.schoolTypes.isEmpty() },
            Refinement.isPrivate(school.id, true, "from the name").takeIf { school.isPrivate == null && PRIVATE.containsMatchIn(name) },
        )
    }

    private companion object {
        val TYPES = mapOf(
            SchoolType.PRIMARY to words("grundschul|grund-"),
            SchoolType.HAUPTSCHULE to words("hauptschul|haupt-|werkreal"),
            SchoolType.REALSCHULE to words("(?<!werk)real(schul|-)"),
            SchoolType.GEMEINSCHAFTSSCHULE to words("gemeinschaftsschul"),
            SchoolType.GYMNASIUM to words("gymnasi"),
            SchoolType.WALDORF to words("waldorf"),
            SchoolType.SPECIAL_NEEDS to words(
                "sbbz|sonderpäd|sonderschul|förderschul|förderzentr|beratungszentrum|" +
                    "hörgeschädigt|sehbehindert|blindenschul|sprachheil|körperbehindert",
            ),
            SchoolType.VOCATIONAL to words("beruf|gewerblich|gewerbeschul|kaufmänn|hauswirtschaftl|fachschul|handelsschul|pflegeschul"),
        )

        // Not "evangelisch" or "katholisch": in some states these are public schools
        val PRIVATE = words("""\bprivat|\bfreie[rsn]? .*schul|waldorf""")
    }
}

private fun words(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE)
