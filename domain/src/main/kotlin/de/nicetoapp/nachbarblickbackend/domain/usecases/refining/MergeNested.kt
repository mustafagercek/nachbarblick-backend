package de.nicetoapp.nachbarblickbackend.domain.usecases.refining

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.RefinableAmenity
import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField
import de.nicetoapp.nachbarblickbackend.domain.model.Refinement
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinablePlaces
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinementStep

/**
 * The same school is often there twice: its grounds and its building. If places of one kind lie inside another:
 * - one inside with a similar name: both become one
 * - one inside with another name: both stay
 * - several different ones inside: they stay, the shared entry around them is hidden
 * - "Turnhalle" or "Hauptgebäude" is never a place of its own, only a part of the one around it. In the grounds of a school
 *   that is everything that does not sound like a school: "Saal", "Rosa Villa"
 *
 * Same names next to each other stay, they can be two sites.
 */
class MergeNested(private val kinds: List<AmenityKind>) : RefinementStep {
    override val name = "merge_nested"

    override fun refine(places: RefinablePlaces) = kinds.flatMap { refine(places.of(it), places.nested(it)) }

    /** [members]: all entries that turned out to be this place */
    private class Merged(val place: RefinableAmenity, val members: Set<Int>)

    private fun refine(places: List<RefinableAmenity>, nested: List<Pair<Int, Int>>): List<Refinement> {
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
        return hidden + merged.values.distinct().filter { it.members.size > 1 }.flatMap { findings(it, original.getValue(it.place.id)) }
    }

    /** The entry with an address counts, that is usually the building. The others fill its gaps */
    private fun merge(all: List<Merged>, parts: List<Merged>): Merged {
        val places = all.map { it.place }
        val best = places.firstOrNull { it.address != null && it.name != null } ?: places.first()
        return Merged(
            best.copy(
                // Rather "Grundschule Ötigheim" than only "Grundschule"
                name = (listOf(best) + places).firstOrNull { (nameWords(it.name) - COMMON_WORDS).isNotEmpty() }?.name
                    ?: best.name ?: places.firstNotNullOfOrNull { it.name },
                address = best.address ?: places.firstNotNullOfOrNull { it.address },
                schoolTypes = places.flatMap { it.schoolTypes }.toSet(),
                isPrivate = places.firstNotNullOfOrNull { it.isPrivate },
            ),
            (all + parts).flatMap { it.members }.toSet(),
        )
    }

    private fun findings(result: Merged, before: RefinableAmenity): List<Refinement> {
        val now = result.place
        val reason = "from a duplicate"
        return (result.members - now.id).map { Refinement.duplicate(it, now.id, "same place, one lies inside the other") } + listOfNotNull(
            Refinement(now.id, RefinedField.NAME, now.name, reason).takeIf { now.name != before.name },
            Refinement(now.id, RefinedField.ADDRESS, now.address, reason).takeIf { now.address != before.address },
            Refinement.schoolTypes(now.id, now.schoolTypes, reason).takeIf { now.schoolTypes != before.schoolTypes },
            now.isPrivate?.let { Refinement.isPrivate(now.id, it, reason) }.takeIf { now.isPrivate != before.isPrivate },
        )
    }

    /** "Klösterleschule" and "Klösterleschule Grundschule Stadtmitte", but not a Realschule and a Gymnasium */
    private fun isSame(one: RefinableAmenity, other: RefinableAmenity): Boolean {
        val a = nameWords(one.name) - nameWords(one.municipality)
        val b = nameWords(other.name) - nameWords(other.municipality)
        if (a.isEmpty() || b.isEmpty() || a == b) return true
        if (one.schoolTypes.isNotEmpty() && other.schoolTypes.isNotEmpty() && one.schoolTypes.none { it in other.schoolTypes }) return false
        return a.containsAll(b) || b.containsAll(a) || (a intersect b).any { it !in COMMON_WORDS }
    }

    private fun RefinableAmenity.isPartOf(outer: RefinableAmenity) = name != null && !INSTITUTION.containsMatchIn(name) &&
        (BUILDING.containsMatchIn(name) || (kind == AmenityKind.SCHOOL && INSTITUTION.containsMatchIn(outer.name.orEmpty())))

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
