package de.nicetoapp.nachbarblickbackend.domain.ports

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.RefinableAmenity
import de.nicetoapp.nachbarblickbackend.domain.model.RefineScope
import de.nicetoapp.nachbarblickbackend.domain.model.Refinement

/**
 * One step through all places of one kind. The same step can be used for several kinds. Later steps win over earlier ones.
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

/** The places of one [kind], including the findings of the steps before */
interface RefinablePlaces {
    val kind: AmenityKind

    /** Without hidden places, duplicates and those gone from the source */
    fun all(): List<RefinableAmenity>

    /** Which of [all] lie inside the outline of another one: outer to inner, the smallest outer first */
    fun nested(): List<Pair<Int, Int>>

    /** Places at most [metres] apart, each pair once. Can contain places that [all] leaves out, skip those */
    fun near(metres: Int): List<Pair<Int, Int>>

    /** Also finds hidden places and those in other areas. Null if there is no such place */
    fun id(sourceId: String, externalId: String): Int?

    /** False if this run is only for certain areas and the place is outside. Then no step may say anything about it */
    fun covers(id: Int): Boolean
}

/** Reads the places and saves findings within one run */
interface RefinementRun {
    fun places(kind: AmenityKind): RefinablePlaces
    fun save(step: RefinementStep, order: Int, findings: List<Refinement>)
}

interface RefinementStore {
    /** Like [rebuild], but afterwards everything is as before */
    fun <T> tryOut(scope: RefineScope, work: (RefinementRun) -> T): T

    /** Deletes the findings in [scope] and lets [work] create them again. All or nothing */
    fun <T> rebuild(scope: RefineScope, work: (RefinementRun) -> T): T
}
