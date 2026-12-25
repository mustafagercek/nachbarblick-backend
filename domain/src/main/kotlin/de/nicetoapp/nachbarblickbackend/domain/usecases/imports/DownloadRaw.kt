package de.nicetoapp.nachbarblickbackend.domain.usecases.imports

import de.nicetoapp.nachbarblickbackend.domain.model.ImportResult
import de.nicetoapp.nachbarblickbackend.domain.model.SuspiciousImport
import de.nicetoapp.nachbarblickbackend.domain.ports.Importer
import de.nicetoapp.nachbarblickbackend.domain.ports.RawSource
import de.nicetoapp.nachbarblickbackend.domain.ports.RawStore

/** Downloads one source into its own table in the schema raw. The same for all sources */
class DownloadRaw(override val name: String, private val rawSource: RawSource, private val store: RawStore) : Importer {
    override val source = rawSource.source
    val table = rawSource.table

    override fun run(fresh: Boolean): ImportResult {
        val extract = rawSource.fetch()
        val known = store.count(rawSource.table)
        if (extract.records.isEmpty() || extract.records.size < known * MIN_SHARE) {
            throw SuspiciousImport("Only ${extract.records.size} entries, we have $known")
        }
        val result = store.save(extract, rawSource.table, fresh)
        return result.copy(
            notes = result.notes + listOfNotNull(
                extract.dataDate?.let { "data of $it" },
                "${extract.withoutPosition} without position".takeIf { extract.withoutPosition > 0 },
            ),
        )
    }

    private companion object {
        const val MIN_SHARE = 0.8
    }
}
