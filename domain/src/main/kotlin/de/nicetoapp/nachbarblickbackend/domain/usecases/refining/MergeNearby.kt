package de.nicetoapp.nachbarblickbackend.domain.usecases.refining

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.RefinableAmenity
import de.nicetoapp.nachbarblickbackend.domain.model.Refinement
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinablePlaces
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinementStep

/**
 * Places of one kind with the same name, at most [metres] apart, become one: often a point and a building for the same shop.
 * The same name further away is another branch. Similar names ("Stemke", "Stemkes Backstube") are not enough either.
 *
 * Not for kinds where the name does not say which place it is. For charging stations it is the operator.
 */
class MergeNearby(private val kinds: List<AmenityKind>, private val metres: Int = 50) : RefinementStep {
    override val name = "merge_nearby"

    override fun refine(places: RefinablePlaces) = kinds.flatMap { refine(places.of(it), places.near(it, metres)) }

    private fun refine(places: List<RefinableAmenity>, near: List<Pair<Int, Int>>): List<Refinement> {
        val byId = places.associateBy { it.id }
        val same = HashMap<Int, MutableList<RefinableAmenity>>()
        for ((oneId, otherId) in near) {
            val one = byId[oneId] ?: continue
            val other = byId[otherId] ?: continue
            if (!isSame(one, other)) continue
            same.getOrPut(oneId) { mutableListOf() } += other
            same.getOrPut(otherId) { mutableListOf() } += one
        }
        val done = HashSet<Int>()
        // An entry with an address stays, then the oldest. All others must be near that one, so that no long chain becomes one place
        return places.filter { it.id in same }.sortedWith(compareBy({ it.address == null }, { it.id })).flatMap { best ->
            if (!done.add(best.id)) return@flatMap emptyList()
            val all = listOf(best) + same.getValue(best.id).filter { done.add(it.id) }
            if (all.size == 1) return@flatMap emptyList()
            val place = best.copy(
                address = all.firstNotNullOfOrNull { it.address },
                website = all.firstNotNullOfOrNull { it.website },
                schoolTypes = all.flatMap { it.schoolTypes }.toSet(),
                isPrivate = all.firstNotNullOfOrNull { it.isPrivate },
            )
            Merged(place, all.map { it.id }.toSet()).findings(best, "same name, at most $metres m away")
        }
    }

    private fun isSame(one: RefinableAmenity, other: RefinableAmenity): Boolean {
        val name = letters(one.name)
        val typesFit = one.schoolTypes.isEmpty() || other.schoolTypes.isEmpty() || one.schoolTypes.any { it in other.schoolTypes }
        return name.isNotEmpty() && name == letters(other.name) && typesFit
    }

    /** "Café-Bar 1" and "CAFÉ BAR 1" are the same */
    private fun letters(name: String?) = name.orEmpty().lowercase().filter { it.isLetterOrDigit() }
}
