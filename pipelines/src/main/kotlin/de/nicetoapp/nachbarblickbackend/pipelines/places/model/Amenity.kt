package de.nicetoapp.nachbarblickbackend.pipelines.places.model

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityDetails
import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.GeoPoint
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Shape
import java.time.LocalDate

/** A place near a home, e.g. a bakery or a school. One place can be several: bakery and cafe */
data class Amenity(
    /** Must stay the same with every import. If the source has no id: build one from name and address */
    val externalId: String,
    val kind: AmenityKind,
    /** Null if unknown or if [AmenityKind.personalNames] */
    val name: String?,
    /** Street and house number, often unknown */
    val address: String?,
    val location: GeoPoint,
    /** An old date does not mean that it is wrong */
    val lastEdited: LocalDate?,
    /** What only this kind has. Null for most */
    val details: AmenityDetails? = null,
    /** Its outline, null if the source only has a point */
    val area: Shape? = null,
    /** Null if unknown or if [AmenityKind.personalNames], because the address often has the name in it */
    val website: String? = null,
) {
    init {
        require(name == null || !kind.personalNames) { "$kind must not have a name" }
        require(website == null || !kind.personalNames) { "$kind must not have a website" }
    }
}
