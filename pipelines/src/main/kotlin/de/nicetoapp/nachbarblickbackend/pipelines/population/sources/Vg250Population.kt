package de.nicetoapp.nachbarblickbackend.pipelines.population.sources

import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityKey
import de.nicetoapp.nachbarblickbackend.pipelines.population.model.PopulationYear
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Interpreter
import de.nicetoapp.nachbarblickbackend.pipelines.shared.RawRecord

/** Makes the residents of each year from the raw entries of [Vg250PopulationSource] */
object Vg250Population : Interpreter<List<PopulationYear>> {
    override fun interpret(records: List<RawRecord>): List<PopulationYear> = records.groupBy { it.lastEdited!! }.toSortedMap()
        .map { (date, rows) -> PopulationYear(date, rows.associate { MunicipalityKey(it.values.getValue("AGS")) to parseTotal(it.values.getValue("EWZ")) }) }

    /** Empty or negative = unknown. Some years write 66113.000000000000000 */
    private fun parseTotal(text: String): Int? =
        if (text.isEmpty()) null else text.toBigDecimal().intValueExact().takeIf { it >= 0 }
}
