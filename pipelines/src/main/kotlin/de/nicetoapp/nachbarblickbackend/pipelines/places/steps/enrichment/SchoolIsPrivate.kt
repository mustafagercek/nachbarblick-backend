package de.nicetoapp.nachbarblickbackend.pipelines.places.steps.enrichment

import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.EnrichmentMethod
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinableAmenity
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.Refinement
import de.nicetoapp.nachbarblickbackend.pipelines.places.steps.words

/**
 * ENRICHMENT of `is_private`: reads from the name whether a school is private or public.
 *
 * Why: OpenStreetMap rarely says it, but some names do.
 *
 * Example:
 * ```
 * "Freie Waldorfschule Aalen"    -> true
 * "Christliche Schule Aalen e.V." -> true
 * "Städtisches Kolleg"           -> false
 * "Katholische Grundschule"      -> no answer, in some states these are public
 * "Grundschule Freiburg"         -> no answer, "frei" is only part of the town
 * ```
 */
class SchoolIsPrivateFromName : EnrichmentMethod {
    override val name = "from_name"

    override fun find(places: List<RefinableAmenity>) = places.mapNotNull { school ->
        val name = school.name.orEmpty()
        val isPrivate = if (PRIVATE.containsMatchIn(name)) true else if (PUBLIC.containsMatchIn(name)) false else null
        isPrivate?.let { Refinement.isPrivate(school.id, it, "from the name") }
    }

    private companion object {
        // Not "evangelisch" or "katholisch": in some states these are public schools
        val PRIVATE = words(
            """\bprivat|\bfreie[rsn]? .*schul|waldorf|\bfreie[rsn]? (evang|christ|kath|aktiv)|freier trägerschaft|christliche schule|""" +
                """international school|\bkolping|bernd-blindow|\be\. ?v\.|gmbh\b""",
        )
        // Not "staatlich anerkannte", these are private
        val PUBLIC = words("""\bstädtische|\bstaatliche[rs]?\b|\blandesgymnasium""")
    }
}
