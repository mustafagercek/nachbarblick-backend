package de.nicetoapp.nachbarblickbackend.pipelines.places.steps.resolution

import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.RefinablePlaces
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.ResolutionRule
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinableAmenity
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.Refinement
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.columns

/**
 * RESOLUTION: puts entries with the same name together if they are at most [metres] apart.
 *
 * Why: the same shop is often there as a point and as a building.
 *
 * Example:
 * ```
 * "Berroth" and "BERROTH", 33 m apart            -> one bakery, the entry with the address stays
 * "Berroth" and "Berroth", 99 m apart            -> both stay, another branch
 * "Bäckerei Stemke" and "Stemkes Backstube", 11 m -> both stay, similar is not enough
 * "Schiller" (primary) and "Schiller" (gymnasium) -> both stay, they have different types
 * ```
 *
 * Not for kinds where the name does not say which place it is. For charging stations it is the operator.
 */
class MergeNearby(private val metres: Int = 50) : ResolutionRule {
    override val name = "merge_nearby"

    override fun resolve(places: RefinablePlaces) = resolve(places.all(), places.near(metres))

    private fun resolve(places: List<RefinableAmenity>, near: List<Pair<Int, Int>>): List<Refinement> {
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
            val place = best.filledFrom(all, best.kind.columns)
            Merged(place, all.map { it.id }.toSet()).findings(best, "same name, at most $metres m away")
        }
    }

    private fun isSame(one: RefinableAmenity, other: RefinableAmenity): Boolean {
        val name = letters(one.name)
        return name.isNotEmpty() && name == letters(other.name) && !contradict(one, other)
    }

    /** "Café-Bar 1" and "CAFÉ BAR 1" are the same */
    private fun letters(name: String?) = name.orEmpty().lowercase().filter { it.isLetterOrDigit() }
}
