package de.nicetoapp.nachbarblickbackend.pipelines.places.assembly

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinableAmenity
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefineScope
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.Refinement
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.Stage

/** Stage 1: finds rows that are no place of their kind. Looks at one row at a time */
interface CleaningRule {
    val name: String

    /** Why this row has to go, null = it stays. Nothing is deleted, only hidden */
    fun reject(place: RefinableAmenity): String?
}

/** Stage 2: one way to find the value of one column: a rule, an official list, later also a model or a web search */
interface EnrichmentMethod {
    val name: String

    /** False if it knows better than the source, like an official list. Then comparing it with the source makes no sense */
    val guesses: Boolean get() = true

    /** Only if it looks the value up in data of someone else, who then has to be credited too */
    val source: Source? get() = null

    /** [places]: those that need a value. Leave out the ones without an answer. Says nothing about other columns */
    fun find(places: List<RefinableAmenity>): List<Refinement>
}

/** Stage 3: finds rows that are the same place, or only a part of one. Looks at all rows of a kind together */
interface ResolutionRule {
    val name: String
    fun resolve(places: RefinablePlaces): List<Refinement>
}

/** Stage 4: what a person has checked */
interface CorrectionSource {
    val name: String

    /** Only those for the kind of [places] */
    fun corrections(places: RefinablePlaces): List<Refinement>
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
    /** How many rows each source delivers, by the id of the source */
    fun rows(kind: AmenityKind): Map<String, Int>
    fun places(kind: AmenityKind): RefinablePlaces
    fun save(stage: Stage, step: String, order: Int, findings: List<Refinement>)
}

interface RefinementStore {
    /** Like [rebuild], but afterwards everything is as before */
    fun <T> tryOut(scope: RefineScope, work: (RefinementRun) -> T): T

    /** Deletes the findings in [scope] and lets [work] create them again. All or nothing */
    fun <T> rebuild(scope: RefineScope, work: (RefinementRun) -> T): T
}
