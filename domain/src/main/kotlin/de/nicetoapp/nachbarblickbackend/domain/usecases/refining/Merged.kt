package de.nicetoapp.nachbarblickbackend.domain.usecases.refining

import de.nicetoapp.nachbarblickbackend.domain.model.RefinableAmenity
import de.nicetoapp.nachbarblickbackend.domain.model.RefinedField
import de.nicetoapp.nachbarblickbackend.domain.model.Refinement

/** Several entries that are one place. [place]: the one that stays, with its gaps filled. [members]: the ids of all */
internal class Merged(val place: RefinableAmenity, val members: Set<Int>) {
    /** [before]: the entry that stays, as it was. [why]: why the others are duplicates */
    fun findings(before: RefinableAmenity, why: String): List<Refinement> {
        val reason = "from a duplicate"
        return (members - place.id).map { Refinement.duplicate(it, place.id, why) } + listOfNotNull(
            Refinement(place.id, RefinedField.NAME, place.name, reason).takeIf { place.name != before.name },
            Refinement(place.id, RefinedField.ADDRESS, place.address, reason).takeIf { place.address != before.address },
            Refinement(place.id, RefinedField.WEBSITE, place.website, reason).takeIf { place.website != before.website },
            Refinement.schoolTypes(place.id, place.schoolTypes, reason).takeIf { place.schoolTypes != before.schoolTypes },
            place.isPrivate?.let { Refinement.isPrivate(place.id, it, reason) }.takeIf { place.isPrivate != before.isPrivate },
        )
    }
}
