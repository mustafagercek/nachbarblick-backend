package de.nicetoapp.nachbarblickbackend.pipelines.places.steps.enrichment

import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.EnrichmentMethod
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinableAmenity
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.Refinement

/**
 * ENRICHMENT: stands for the imported value in the order of the methods for a column. Finds nothing itself.
 *
 * Why: some methods know better than the source, others only help where it says nothing.
 *
 * Example:
 * ```
 * .enrich(SCHOOL_TYPES, OfficialList(), WhatTheSourceSays, SchoolTypeFromName())
 *
 * official list knows the type        -> its answer, even if the source says something else
 * only the source knows it            -> the source
 * neither, but the name says it       -> the name
 * ```
 */
object WhatTheSourceSays : EnrichmentMethod {
    override val name = "source"
    override fun find(places: List<RefinableAmenity>) = emptyList<Refinement>()
}
