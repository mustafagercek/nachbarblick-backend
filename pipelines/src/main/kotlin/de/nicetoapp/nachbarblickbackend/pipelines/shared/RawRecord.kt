package de.nicetoapp.nachbarblickbackend.pipelines.shared

import de.nicetoapp.nachbarblickbackend.domain.model.GeoPoint
import java.time.LocalDate

/**
 * One entry as the source delivers it. [values]: its fields and values under the names of the source, nothing is interpreted.
 * Personal data we never want must already be out.
 */
class RawRecord(
    /** Must stay the same with every import. If the source has no id: build one from name and address */
    val externalId: String,
    val values: Map<String, String>,
    val location: GeoPoint?,
    val area: Shape? = null,
    val lastEdited: LocalDate? = null,
)

class RawExtract(val dataDate: LocalDate?, val records: List<RawRecord>, val withoutPosition: Int = 0)
