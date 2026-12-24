package de.nicetoapp.nachbarblickbackend.domain.ports

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.AreaKey
import de.nicetoapp.nachbarblickbackend.domain.model.RefinableAmenity
import de.nicetoapp.nachbarblickbackend.domain.model.Refinement

/**
 * One way to improve the places: a rule, a file, later also a model or a web search.
 * To add one, implement this and put it in the list in RefiningConfiguration. Later steps win over earlier ones.
 */
interface RefinementStep {
    val name: String

    /** False if it knows better than the source, like corrections by hand. Then comparing it with the source makes no sense */
    val guesses: Boolean get() = true

    fun refine(places: RefinablePlaces): List<Refinement>
}

/** What a step can see, including the findings of the steps before it */
interface RefinablePlaces {
    /** Without hidden places, duplicates and those gone from the source */
    fun of(kind: AmenityKind): List<RefinableAmenity>

    /** Which of [of] lie inside the outline of another one: outer to inner, the smallest outer first */
    fun nested(kind: AmenityKind): List<Pair<Int, Int>>

    /** Places at most [metres] apart, each pair once. Can contain places that [of] leaves out, skip those */
    fun near(kind: AmenityKind, metres: Int): List<Pair<Int, Int>>

    /** Also finds hidden places and those in other areas. Null if there is no such place */
    fun id(sourceId: String, externalId: String, kind: AmenityKind): Int?

    /** False if this run is only for certain areas and the place is outside. Then no step may say anything about it */
    fun covers(id: Int): Boolean
}

interface RefinementStore {
    /** Like [rebuild] for all areas, but afterwards everything is as before */
    fun <T> tryOut(work: (RefinablePlaces, save: (step: RefinementStep, order: Int, List<Refinement>) -> Unit) -> T): T

    /** Deletes the findings in [areas] (empty = everywhere) and lets [work] create them again. All or nothing */
    fun <T> rebuild(areas: Set<AreaKey>, work: (RefinablePlaces, save: (step: RefinementStep, order: Int, List<Refinement>) -> Unit) -> T): T
}
