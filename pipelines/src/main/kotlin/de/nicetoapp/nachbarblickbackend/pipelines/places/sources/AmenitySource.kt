package de.nicetoapp.nachbarblickbackend.pipelines.places.sources

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.StateKey
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.Amenity
import de.nicetoapp.nachbarblickbackend.pipelines.shared.RawRecord
import de.nicetoapp.nachbarblickbackend.pipelines.shared.RawSource

/** A source of places: [interpret] makes them from its entries */
interface AmenitySource : RawSource {
    /** Which kinds [interpret] can return */
    val kinds: Set<AmenityKind>

    /** The only state in it, null = all of Germany */
    val state: StateKey?

    /** Only entries with a location. One entry can be several places, and several entries can be one */
    fun interpret(records: List<RawRecord>): List<Amenity>
}
