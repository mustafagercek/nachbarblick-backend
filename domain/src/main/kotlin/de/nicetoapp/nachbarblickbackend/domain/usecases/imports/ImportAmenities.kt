package de.nicetoapp.nachbarblickbackend.domain.usecases.imports

import de.nicetoapp.nachbarblickbackend.domain.model.ImportResult
import de.nicetoapp.nachbarblickbackend.domain.model.SuspiciousImport
import de.nicetoapp.nachbarblickbackend.domain.ports.AmenitySource
import de.nicetoapp.nachbarblickbackend.domain.ports.Importer
import de.nicetoapp.nachbarblickbackend.domain.ports.RawStore

/** Shops, schools, doctors and other places near a home. One importer per source, each has its own raw table */
class ImportAmenities(
    override val name: String,
    private val amenitySource: AmenitySource,
    private val store: RawStore,
) : Importer {
    override val source = amenitySource.source

    override fun run(fresh: Boolean): ImportResult {
        val extract = amenitySource.fetch()
        val known = store.count(source)
        if (extract.records.isEmpty() || extract.records.size < known * MIN_SHARE) {
            throw SuspiciousImport("Only ${extract.records.size} entries, we have $known")
        }
        val result = store.save(extract, source, amenitySource.state, fresh)
        return result.copy(
            notes = listOf("data of ${extract.dataDate ?: "unknown date"}") + result.notes +
                "${extract.withoutPosition} without position",
        )
    }

    private companion object {
        const val MIN_SHARE = 0.8
    }
}
