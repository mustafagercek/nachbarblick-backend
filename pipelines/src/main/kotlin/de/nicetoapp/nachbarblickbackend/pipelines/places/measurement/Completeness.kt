package de.nicetoapp.nachbarblickbackend.pipelines.places.measurement

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinedField.DUPLICATE_OF
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinableAmenity
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinedField
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.Refinement
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.columns

internal fun count(kind: AmenityKind, places: List<RefinableAmenity>) = PlaceCount(places.size, kind.columns.associateWith { field -> places.count { it[field] != null } })

/** [StepCheck.new] and [StepCheck.lost] */
internal fun change(
    kind: AmenityKind, before: List<RefinableAmenity>, after: List<RefinableAmenity>, findings: List<Refinement>,
): Pair<Map<RefinedField, Int>, Map<RefinedField, List<String>>> {
    val now = after.associateBy { it.id }
    val mergedInto = findings.filter { it.field == DUPLICATE_OF && it.value != null }.associate { it.amenityId to it.value!!.toInt() }
    // Where each place went. Hidden ones went nowhere, that is no loss
    val destination = before.mapNotNull { old -> (now[old.id] ?: now[mergedInto[old.id]])?.let { old to it } }
    val new = mutableMapOf<RefinedField, Int>()
    val lost = mutableMapOf<RefinedField, List<String>>()
    for (field in kind.columns) {
        val known = destination.filter { (old, _) -> old[field] != null }
        known.filter { (_, place) -> place[field] == null }.map { (old, _) -> old.name ?: "number ${old.id}" }.takeIf { it.isNotEmpty() }?.let { lost[field] = it }
        val knownBefore = known.map { (_, place) -> place.id }.toSet()
        after.count { it[field] != null && it.id !in knownBefore }.takeIf { it > 0 }?.let { new[field] = it }
    }
    return new to lost
}
