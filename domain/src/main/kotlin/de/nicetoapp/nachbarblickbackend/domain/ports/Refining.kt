package de.nicetoapp.nachbarblickbackend.domain.ports

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.RefinableAmenity
import de.nicetoapp.nachbarblickbackend.domain.model.RefineScope
import de.nicetoapp.nachbarblickbackend.domain.model.Refinement

/**
 * One step through all places. Later steps win over earlier ones.
 * To find a value for a column, implement [ColumnMethod] instead. The order of everything is in RefiningConfiguration.
 */
interface RefinementStep {
    val name: String

    /** False if it knows better than the source, like corrections by hand. Then comparing it with the source makes no sense */
    val guesses: Boolean get() = true

    fun refine(places: RefinablePlaces): List<Refinement>
}

/** One way to find the value of one column: a rule, an official list, later also a model or a web search */
interface ColumnMethod {
    val name: String

    /** See [RefinementStep.guesses] */
    val guesses: Boolean get() = true

    /** [places]: those that need a value. Leave out the ones without an answer. Says nothing about other columns */
    fun find(places: List<RefinableAmenity>): List<Refinement>
}

/** What a step can see, including the findings of the steps before it */
interface RefinablePlaces {
    /** Without hidden places, duplicates and those gone from the source */
    fun of(kind: AmenityKind): List<RefinableAmenity>

    /** Which of [of] lie inside the outline of another one: outer to inner, the smallest outer first */
    fun nested(kind: AmenityKind): List<Pair<Int, Int>>

    /** Places at most [metres] apart, each pair once. Can contain places that [of] leaves out, skip those */
    fun near(kind: AmenityKind, metres: Int): List<Pair<Int, Int>>

    /** Also finds hidden places and those outside of this run. Null if there is no such place */
    fun id(sourceId: String, externalId: String, kind: AmenityKind): Int?

    /** False if this run is only for certain areas or kinds and this place is not one of them. Then no step may say anything about it */
    fun covers(id: Int): Boolean
}

interface RefinementStore {
    /** Like [rebuild], but afterwards everything is as before */
    fun <T> tryOut(scope: RefineScope, work: (RefinablePlaces, save: (step: RefinementStep, order: Int, List<Refinement>) -> Unit) -> T): T

    /** Deletes the findings in [scope] and lets [work] create them again. All or nothing */
    fun <T> rebuild(scope: RefineScope, work: (RefinablePlaces, save: (step: RefinementStep, order: Int, List<Refinement>) -> Unit) -> T): T
}
