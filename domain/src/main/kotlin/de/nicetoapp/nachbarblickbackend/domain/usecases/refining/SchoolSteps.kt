package de.nicetoapp.nachbarblickbackend.domain.usecases.refining

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.RefinableAmenity
import de.nicetoapp.nachbarblickbackend.domain.model.Refinement
import de.nicetoapp.nachbarblickbackend.domain.model.schoolTypesIn
import de.nicetoapp.nachbarblickbackend.domain.ports.ColumnMethod
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinablePlaces
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinementStep

/** Hides schools without a name, adult education, leisure courses, universities and childcare */
class HideNoRealSchools : RefinementStep {
    override val name = "no_real_school"

    override fun refine(places: RefinablePlaces) = places.of(AmenityKind.SCHOOL).mapNotNull {
        val name = it.name
        when {
            name.isNullOrBlank() -> Refinement.hidden(it.id, "no name")
            NO_SCHOOL.containsMatchIn(name) -> Refinement.hidden(it.id, "no regular school")
            // "Grundschule und Kindergarten Hegne" is a school
            CHILDCARE.containsMatchIn(name) && !SCHOOL.containsMatchIn(name) && schoolTypesIn(name).isEmpty() ->
                Refinement.hidden(it.id, "childcare, no school")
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

/** Halls and yards that merging did not assign to a school. Runs after it, so that the school gets their address first */
class HideSchoolBuildings : RefinementStep {
    override val name = "school_buildings"

    override fun refine(places: RefinablePlaces) = places.of(AmenityKind.SCHOOL)
        .filter { BUILDING.containsMatchIn(it.name.orEmpty()) }.map { Refinement.hidden(it.id, "only a building or yard of a school") }

    private companion object {
        val BUILDING = words("""^((neue|alte|obere|untere)r? )?(schulhof|(schul)?(sport|turn)halle|mensa|aula)\b""")
    }
}

/** Many schools have their type in the name: "Remstal-Gymnasium". One school can have several, "Grund- und Realschule". "Schillerschule" says nothing */
class SchoolTypeFromName : ColumnMethod {
    override val name = "from_name"

    override fun find(places: List<RefinableAmenity>) = places.mapNotNull { school ->
        schoolTypesIn(school.name.orEmpty()).takeIf { it.isNotEmpty() }?.let { Refinement.schoolTypes(school.id, it, "from the name") }
    }
}

/** "www.pestalozzi-gms.de" tells the type of a "Pestalozzischule". Reads only the address and does not open the website */
class SchoolTypeFromWebAddress : ColumnMethod {
    override val name = "from_web_address"

    override fun find(places: List<RefinableAmenity>) = places.mapNotNull { school ->
        val host = school.website?.substringAfter("://")?.substringBefore('/')?.lowercase() ?: return@mapNotNull null
        if ("seminar" in host) return@mapNotNull null
        // Without the ending, .rs is a country. The words have umlauts, the abbreviations are in capitals
        val words = host.substringBeforeLast('.').replace(OUTDATED, "").replace("ae", "ä").replace("oe", "ö").replace("ue", "ü")
        val types = schoolTypesIn(words, school.name.orEmpty()) + schoolTypesIn(words.uppercase(), school.name.orEmpty())
        if (types.isEmpty()) null else Refinement.schoolTypes(school.id, types, "from the web address").copy(evidence = school.website)
    }

    private companion object {
        // Many schools kept this address after their Hauptschule closed: ghs-reichenau.de is only a Grundschule today
        val OUTDATED = Regex("""\bghs\b""")
    }
}

/** "Freie Waldorfschule" is private, "Städtisches Gymnasium" is public */
class SchoolIsPrivateFromName : ColumnMethod {
    override val name = "from_name"

    override fun find(places: List<RefinableAmenity>) = places.mapNotNull { school ->
        val name = school.name.orEmpty()
        val isPrivate = if (PRIVATE.containsMatchIn(name)) true else if (PUBLIC.containsMatchIn(name)) false else null
        isPrivate?.let { Refinement.isPrivate(school.id, it, "from the name") }
    }

    private companion object {
        // Not "evangelisch" or "katholisch": in some states these are public schools
        val PRIVATE = words(
            """\bprivat|\bfreie[rsn]? .*schul|waldorf|\bfreie[rsn]? (evang|christ|kath|aktiv)|freier trägerschaft|christliche schule|""" +
                """international school|\bkolping|bernd-blindow|\be\. ?v\.|gmbh\b""",
        )
        // Not "staatlich anerkannte", these are private
        val PUBLIC = words("""\bstädtische|\bstaatliche[rs]?\b|\blandesgymnasium""")
    }
}

private fun words(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE)
