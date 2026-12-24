package de.nicetoapp.nachbarblickbackend.domain.usecases.imports

import de.nicetoapp.nachbarblickbackend.domain.model.ImportResult
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.domain.model.SuspiciousImport
import de.nicetoapp.nachbarblickbackend.domain.ports.AmenitySource
import de.nicetoapp.nachbarblickbackend.domain.ports.AmenityStore
import de.nicetoapp.nachbarblickbackend.domain.ports.Importer

/** Shops, schools, doctors and other places near a home. One importer per source, all save to the same table */
class ImportAmenities(
    override val name: String,
    override val source: Source,
    private val amenitySource: AmenitySource,
    private val store: AmenityStore,
) : Importer {
    override fun run(fresh: Boolean): ImportResult {
        val extract = amenitySource.fetch()
        val known = store.count(source)
        if (extract.amenities.isEmpty() || extract.amenities.size < known * MIN_SHARE) {
            throw SuspiciousImport("Only ${extract.amenities.size} places, we have $known")
        }
        val result = store.save(extract, source, fresh)
        return result.copy(
            notes = listOf("data of ${extract.dataDate ?: "unknown date"}") + result.notes +
                "${extract.withoutPosition} without position left out",
        )
    }

    private companion object {
        const val MIN_SHARE = 0.8
    }
}
