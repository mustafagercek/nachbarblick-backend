package de.nicetoapp.nachbarblickbackend.pipelines.schools.steps

import de.nicetoapp.nachbarblickbackend.domain.model.GeoPoint
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.EnrichmentMethod
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinableAmenity
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.Refinement
import de.nicetoapp.nachbarblickbackend.pipelines.schools.sources.OfficialSchool
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot

/**
 * ENRICHMENT of `school_types`: finds the school in the list of the ministry and takes the type from there.
 *
 * Why: in OpenStreetMap most schools only have the name of a person, the official name also has the type.
 *
 * The same school has a similar name and is at most 700 m away. Being close is not enough, often several schools are next to each
 * other. The name of the town does not count, all schools there have it.
 *
 * Example:
 * ```
 * "Hieberschule",       in the list "Hieberschule Gemeinschaftsschule"        -> {gemeinschaftsschule}
 * "Hans-Thoma-Schule",  in the list "Hans-Thoma-Schule Grundschule"           -> {primary}
 * "Schule Hechingen",   in the list "Werkrealschule Hechingen"                -> no answer, only the town is the same
 * "Otto-Raupp-Schule",  in the list "Grundschule Denzlingen" next to it       -> no answer, another name
 * ```
 */
class SchoolTypeFromOfficialList(override val source: Source, private val list: () -> List<OfficialSchool>) : EnrichmentMethod {
    override val name = "from_official_list"

    override fun find(places: List<RefinableAmenity>): List<Refinement> {
        val official = list().map { it to nameWords(it.name) }
        return places.mapNotNull { school ->
            val location = school.location ?: return@mapNotNull null
            val town = letters(school.municipality)
            val words = nameWords(school.name.orEmpty()) - town
            if (words.isEmpty()) return@mapNotNull null
            val matches = official.mapNotNull { (other, otherWords) ->
                val metres = metres(location, other.location) ?: return@mapNotNull null
                val similar = similarity(words, otherWords - town)
                if (similar >= MIN_SIMILARITY) Match(other, similar, metres) else null
            }
            val best = matches.minWithOrNull(compareBy({ -it.similarity }, { it.metres })) ?: return@mapNotNull null
            // Several entries for one school, e.g. its Realschule and its Gymnasium
            val same = matches.filter { it.similarity == best.similarity && it.metres - best.metres <= SAME_PLACE_M }
            val types = same.flatMap { it.school.types }.toSet()
            val names = same.map { it.school.name }.distinct().joinToString()
            if (types.isEmpty()) null else Refinement.schoolTypes(school.id, types, "in the official list as $names").copy(evidence = source.url)
        }
    }

    private class Match(val school: OfficialSchool, val similarity: Double, val metres: Double)

    /** 1 = all words of the shorter name are in the other one */
    private fun similarity(one: Set<String>, other: Set<String>) =
        if (one.isEmpty() || other.isEmpty()) 0.0 else (one intersect other).size.toDouble() / minOf(one.size, other.size)

    /** Null if further away than [MAX_METRES]. Exact enough for short distances */
    private fun metres(a: GeoPoint, b: GeoPoint): Double? {
        val north = (a.lat - b.lat) * METRES_PER_DEGREE
        if (abs(north) > MAX_METRES) return null
        return hypot(north, (a.lon - b.lon) * METRES_PER_DEGREE * cos(Math.toRadians(a.lat))).takeIf { it <= MAX_METRES }
    }

    private companion object {
        const val MAX_METRES = 700.0
        const val SAME_PLACE_M = 60.0
        const val MIN_SIMILARITY = 0.5
        const val METRES_PER_DEGREE = 111_200.0
    }
}

private fun letters(text: String): Set<String> = text.lowercase().split(NO_LETTER).filter { it.length > 1 }.toSet()

/** What makes the name special: "Hans-Thoma-Grundschule" -> hans, thoma */
private fun nameWords(name: String): Set<String> =
    letters(name).map { it.replace(ENDING, "") }.filter { it.length > 1 && it !in COMMON }.toSet()

private val NO_LETTER = Regex("""[^\p{L}]+""")
private val ENDING = Regex("""(grund|haupt|real|werkreal|gemeinschafts|förder)?(schulen?|gymnasium)$""")

/** In the names of many schools */
private val COMMON = setOf(
    "grund", "haupt", "real", "werkreal", "sonderpädagogisches", "bildungs", "beratungszentrum", "förderschwerpunkt", "lernen", "schulverbund",
    "bildungszentrum", "schulzentrum", "und", "der", "die", "das", "mit", "am", "an", "im", "in", "von", "für", "ev",
    "gs", "gms", "rs", "wrs", "gwrs", "ghs", "sbbz", "freie", "private", "staatliche", "städtische",
)
