package de.nicetoapp.nachbarblickbackend.pipelines.places.steps.resolution

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.RefinablePlaces
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.ResolutionRule
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinableAmenity
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinedField
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.Refinement
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.details

/**
 * RESOLUTION: puts entries together if one lies inside the outline of the other.
 *
 * Why: in OpenStreetMap the same school is often there twice, once as its grounds and once as its building.
 *
 * Example, what lies inside the outer entry:
 * ```
 * "Klösterleschule Grundschule"  around "Klösterleschule", Weg 1
 *     -> one school. The entry with the address stays and gets the type of the other one
 *
 * "Schulzentrum"                 around "Uhlandschule" and "Schillerschule"
 *     -> both schools stay, the shared entry around them is hidden
 *
 * "Uhlandschule"                 around "Hauptgebäude", Weg 1
 *     -> one school, with the address but not the name of the building. In the grounds of a school this is
 *        true for everything that does not sound like a school: "Saal", "Rosa Villa"
 *
 * "Schiller-Realschule"          around "Schiller-Gymnasium"
 *     -> both stay, they have different types
 * ```
 *
 * Same names next to each other are for [MergeNearby].
 */
class MergeNested : ResolutionRule {
    override val name = "merge_nested"

    override fun resolve(places: RefinablePlaces) = resolve(places.all(), places.nested())

    private fun resolve(places: List<RefinableAmenity>, nested: List<Pair<Int, Int>>): List<Refinement> {
        val original = places.associateBy { it.id }
        val merged = places.associateTo(HashMap()) { it.id to Merged(it, setOf(it.id)) }
        val hidden = mutableListOf<Refinement>()
        // groupBy keeps the order: a building belongs to its grounds before those belong to a campus
        for ((outerId, pairs) in nested.groupBy({ it.first }, { it.second })) {
            val outer = merged[outerId] ?: continue
            val (parts, inside) = (pairs.mapNotNull(merged::get).distinct() - outer).partition { it.place.isPartOf(outer.place) }
            val groups = mutableListOf<List<Merged>>()
            for (place in inside) {
                val same = groups.filter { group -> group.any { isSame(it.place, place.place) } }
                groups.removeAll(same)
                groups += same.flatten() + place
            }
            if (groups.size > 1) {
                hidden += Refinement.hidden(outerId, "shared grounds of ${groups.joinToString { it.first().place.name ?: "?" }}")
                parts.flatMap { it.members }.forEach { hidden += Refinement.hidden(it, "only a building of a school centre") }
                (listOf(outer) + parts).flatMap { it.members }.forEach(merged::remove)
            } else {
                val same = groups.singleOrNull()?.takeIf { group -> group.any { isSame(it.place, outer.place) } }.orEmpty()
                if (same.isEmpty() && parts.isEmpty()) continue
                val result = merge(listOf(outer) + same, parts)
                result.members.forEach { merged[it] = result }
            }
        }
        return hidden + merged.values.distinct().filter { it.members.size > 1 }.flatMap { it.findings(original.getValue(it.place.id), "same place, one lies inside the other") }
    }

    /** The entry with an address counts, that is usually the building. The others fill its gaps */
    private fun merge(all: List<Merged>, parts: List<Merged>): Merged {
        val places = all.map { it.place }
        val buildings = parts.map { it.place }
        val best = places.firstOrNull { it.address != null && it.name != null } ?: places.first()
        // Rather "Grundschule Ötigheim" than only "Grundschule"
        val name = (listOf(best) + places).firstOrNull { (nameWords(it.name) - COMMON_WORDS).isNotEmpty() }?.name
            ?: best.name ?: places.firstNotNullOfOrNull { it.name }
        val place = best.with(RefinedField.NAME, name)
            // Sometimes only the "Hauptgebäude" has them
            .filledFrom(places + buildings, listOf(RefinedField.ADDRESS, RefinedField.WEBSITE))
            .filledFrom(places, best.kind.details)
        return Merged(place, (all + parts).flatMap { it.members }.toSet())
    }

    /** "Klösterleschule" and "Klösterleschule Grundschule Stadtmitte", but not a Realschule and a Gymnasium */
    private fun isSame(one: RefinableAmenity, other: RefinableAmenity): Boolean {
        val a = nameWords(one.name) - nameWords(one.municipality)
        val b = nameWords(other.name) - nameWords(other.municipality)
        if (a.isEmpty() || b.isEmpty() || a == b) return true
        if (contradict(one, other)) return false
        return a.containsAll(b) || b.containsAll(a) || (a intersect b).any { it !in COMMON_WORDS }
    }

    private fun RefinableAmenity.isPartOf(outer: RefinableAmenity): Boolean {
        val name = name ?: return false
        return !INSTITUTION.containsMatchIn(name) &&
            (BUILDING.containsMatchIn(name) || (kind == AmenityKind.SCHOOL && INSTITUTION.containsMatchIn(outer.name.orEmpty())))
    }

    private fun nameWords(name: String?) = name.orEmpty().lowercase().split(NO_LETTER).filter { it.length > 1 }.toSet()

    private companion object {
        val BUILDING = Regex(
            """gebäude|turnhalle|sporthalle|schwimmhalle|\baula\b|\bmensa\b|werkstatt|werkstätten|pavillon|altbau|neubau|anbau|trakt\b|\bbau \w{1,2}$|^haus \w$""",
            RegexOption.IGNORE_CASE,
        )
        val INSTITUTION = Regex("schul|gymnas|kolleg|institut|akademie|seminar|campus|kindergarten|kita|tagesstätte|krippe|zentrum|heim|bad\\b", RegexOption.IGNORE_CASE)
        val NO_LETTER = Regex("""[^\p{L}\d]+""")
        val COMMON_WORDS = setOf(
            "und", "der", "die", "das", "des", "am", "an", "im", "in", "für", "von", "zu", "mit", "st", "sankt", "haus", "freie", "private",
            "schule", "grund", "haupt", "grundschule", "hauptschule", "werkrealschule", "realschule", "gymnasium", "gemeinschaftsschule",
            "waldorfschule", "förderschule", "schulzentrum", "bildungszentrum", "kindergarten", "kita", "kinderhaus", "kindertagesstätte",
            "kinderkrippe", "krippe", "evangelischer", "evangelische", "katholischer", "katholische", "städtischer", "städtische",
            "seniorenzentrum", "pflegeheim", "altenheim", "freibad", "hallenbad", "bad",
        )
    }
}
