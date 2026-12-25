package de.nicetoapp.nachbarblickbackend.domain.usecases.refining

import de.nicetoapp.nachbarblickbackend.domain.model.Refinement
import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField
import de.nicetoapp.nachbarblickbackend.domain.model.Stage
import de.nicetoapp.nachbarblickbackend.domain.ports.CleaningRule
import de.nicetoapp.nachbarblickbackend.domain.ports.CorrectionSource
import de.nicetoapp.nachbarblickbackend.domain.ports.EnrichmentMethod
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinablePlaces
import de.nicetoapp.nachbarblickbackend.domain.ports.ResolutionRule

/** One rule or method as a part of the run, so that all stages can be run, saved and measured the same way */
internal sealed interface RefinementStep {
    val stage: Stage
    val name: String

    /** False: comparing it with the source makes no sense */
    val guesses: Boolean
    fun refine(places: RefinablePlaces): List<Refinement>
}

/**
 * Station 1: asks a rule about each row and hides those it rejects.
 * Example: 5310 schools go in, 4637 come out, 673 are hidden.
 */
internal class Clean(private val rule: CleaningRule) : RefinementStep {
    override val stage = Stage.CLEANING
    override val name get() = rule.name
    override val guesses = true
    override fun refine(places: RefinablePlaces) = places.all().mapNotNull { place -> rule.reject(place)?.let { Refinement.hidden(place.id, it) } }
}

/**
 * Station 2: asks a method for the value of one [column]. The number of rows stays the same.
 * [onlyGaps]: ask only about places without a value, so a weaker method never overwrites a stronger one.
 * Example: 505 of 4637 schools have a type, after asking the name 2735 have one.
 */
internal class Enrich(val column: RefinedField, private val method: EnrichmentMethod, private val onlyGaps: Boolean) : RefinementStep {
    override val stage = Stage.ENRICHMENT
    override val name = "${column.name.lowercase()}_${method.name}"
    override val guesses get() = method.guesses
    override fun refine(places: RefinablePlaces) = method.find(places.all().filter { !onlyGaps || it[column] == null }).onEach {
        check(it.field == column) { "$name of ${places.kind} says something about ${it.field}" }
    }
}

/**
 * Station 3: lets a rule look at all rows together and combine those that are the same place.
 * Example: 4637 schools go in, 4357 come out, and those that stay have the address and type of their duplicates.
 */
internal class Resolve(private val rule: ResolutionRule) : RefinementStep {
    override val stage = Stage.RESOLUTION
    override val name get() = rule.name
    override val guesses = true
    override fun refine(places: RefinablePlaces) = rule.resolve(places)
}

/**
 * Station 4: applies what a person has checked. Can change values, hide rows and also bring them back.
 * Example: 3 schools get the type that is on their website.
 */
internal class Correct(private val source: CorrectionSource) : RefinementStep {
    override val stage = Stage.CORRECTION
    override val name get() = source.name
    override val guesses = false
    override fun refine(places: RefinablePlaces) = source.corrections(places)
}
