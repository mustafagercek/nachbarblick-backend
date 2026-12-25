package de.nicetoapp.nachbarblickbackend.domain.usecases.areas

import de.nicetoapp.nachbarblickbackend.domain.model.Areas
import de.nicetoapp.nachbarblickbackend.domain.model.SuspiciousImport
import de.nicetoapp.nachbarblickbackend.domain.ports.AreaStore
import de.nicetoapp.nachbarblickbackend.domain.ports.PipelineCheck

/** Stops if there are no areas, or clearly fewer than we already have */
class EnoughMunicipalities(private val store: AreaStore) : PipelineCheck<Areas> {
    override fun check(data: Areas) {
        val fetched = data.municipalities.size
        val known = store.countMunicipalities()
        if (fetched == 0 || data.districts.isEmpty() || fetched < known * MIN_SHARE) {
            throw SuspiciousImport("Only $fetched municipalities and ${data.districts.size} districts, we have $known municipalities")
        }
    }

    private companion object {
        const val MIN_SHARE = 0.9
    }
}
