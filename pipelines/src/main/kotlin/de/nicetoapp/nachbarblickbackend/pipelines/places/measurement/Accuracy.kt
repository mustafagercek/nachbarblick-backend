package de.nicetoapp.nachbarblickbackend.pipelines.places.measurement

import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.RefinablePlaces
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinableAmenity
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinedField
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.Refinement
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.details
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.itemsOf

/** How often a step gives the same answer as the [source] */
internal fun compare(findings: List<Refinement>, source: Map<Int, RefinableAmenity>, fields: List<RefinedField>): Map<RefinedField, Agreement> =
    fields.associateWith { field ->
        var agree = 0
        val partly = mutableListOf<String>()
        val contradict = mutableListOf<String>()
        for (finding in findings.filter { it.field == field }) {
            val place = source[finding.amenityId] ?: continue
            val known = place[field] ?: continue
            val example = "${place.name}: step ${finding.value}, source $known"
            when {
                finding.value == known -> agree++
                (itemsOf(finding.value) intersect itemsOf(known)).isNotEmpty() -> partly += example
                else -> contradict += example
            }
        }
        Agreement(agree, partly, contradict)
    }.filterValues { it.total > 0 }

/** Hides the details the source states. The rest is as the earlier steps left it */
internal class WithoutAnswers(private val places: RefinablePlaces, private val source: Map<Int, RefinableAmenity>) : RefinablePlaces by places {
    override fun all() = places.all().map { place ->
        val known = source[place.id] ?: return@map place
        kind.details.filter { known[it] != null }.fold(place) { result, field -> result.with(field, null) }
    }
}
