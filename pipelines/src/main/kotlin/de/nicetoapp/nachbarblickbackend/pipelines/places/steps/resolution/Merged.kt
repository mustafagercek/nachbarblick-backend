package de.nicetoapp.nachbarblickbackend.pipelines.places.steps.resolution

import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinableAmenity
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinedField
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.Refinement
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.ValueType
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.columns
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.details

/** Several entries that are one place. [place]: the one that stays, with its gaps filled. [members]: the ids of all */
internal class Merged(val place: RefinableAmenity, val members: Set<Int>) {
    /** [before]: the entry that stays, as it was. [why]: why the others are duplicates */
    fun findings(before: RefinableAmenity, why: String): List<Refinement> =
        (members - place.id).map { Refinement.duplicate(it, place.id, why) } +
            place.kind.columns.filter { place[it] != before[it] }.map { Refinement(place.id, it, place[it], "from a duplicate") }
}

/** The place gets what it does not know from [others]. Of lists it gets everything */
internal fun RefinableAmenity.filledFrom(others: List<RefinableAmenity>, fields: List<RefinedField>): RefinableAmenity = fields.fold(this) { place, field ->
    val value = if (field.type == ValueType.LIST) field.list((listOf(this) + others).flatMap { it.items(field) }) else this[field] ?: others.firstNotNullOfOrNull { it[field] }
    place.with(field, value)
}

/** Two known lists without a common word, like the types of a Realschule and a Gymnasium. Then it is not the same place */
internal fun contradict(one: RefinableAmenity, other: RefinableAmenity): Boolean = one.kind.details.filter { it.type == ValueType.LIST }.any { field ->
    val a = one.items(field)
    val b = other.items(field)
    a.isNotEmpty() && b.isNotEmpty() && (a intersect b).isEmpty()
}
