package de.nicetoapp.nachbarblickbackend.pipelines.places.steps.resolution

import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.RefinablePlaces
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.ResolutionRule
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.Refinement
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.words

/**
 * RESOLUTION: hides halls and yards that belong to a school, but were in no outline of one.
 *
 * Why: [MergeNested] can only assign them to a school if they lie inside its grounds. Runs after it, so that the school gets
 * their address first.
 *
 * Example:
 * ```
 * "Turnhalle"        -> hidden
 * "Oberer Schulhof"  -> hidden
 * "Sporthalle 3"     -> hidden
 * "Schulzentrum Rosenfeld mit Schülermensa" -> stays, only names that begin like that count
 * ```
 */
class HideSchoolBuildings : ResolutionRule {
    override val name = "school_buildings"

    override fun resolve(places: RefinablePlaces) = places.all()
        .filter { BUILDING.containsMatchIn(it.name.orEmpty()) }.map { Refinement.hidden(it.id, "only a building or yard of a school") }

    private companion object {
        val BUILDING = words("""^((neue|alte|obere|untere)r? )?(schulhof|(schul)?(sport|turn)halle|mensa|aula)\b""")
    }
}
