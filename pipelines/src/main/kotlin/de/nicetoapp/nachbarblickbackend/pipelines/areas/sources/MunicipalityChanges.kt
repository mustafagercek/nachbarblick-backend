package de.nicetoapp.nachbarblickbackend.pipelines.areas.sources

import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityKey
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Interpreter
import de.nicetoapp.nachbarblickbackend.pipelines.shared.RawRecord
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** From [date] on, [residents] of [old] belong to [new]. They can be the same: the part that stays when an area is given away */
data class MunicipalityChange(val date: LocalDate, val old: MunicipalityKey, val new: MunicipalityKey, val residents: Int)

/** Makes the changes from the raw entries of [DestatisChangeSource] */
object DestatisChanges : Interpreter<List<MunicipalityChange>> {
    override fun interpret(records: List<RawRecord>) = records.map {
        MunicipalityChange(
            parseDate(it.values.getValue("Wirksamkeitsdatum statistisch")), MunicipalityKey(it.values.getValue("AGS abgebend")), MunicipalityKey(it.values.getValue("AGS aufnehmend")),
            it.values["Einwohner"]?.toInt() ?: 0, // empty if only the key or the name is new
        )
    }

    /** Some files have 01.01.2018, others the number of days that Excel uses */
    private fun parseDate(text: String): LocalDate =
        if ('.' in text) LocalDate.parse(text, DateTimeFormatter.ofPattern("dd.MM.yyyy")) else EXCEL_START.plusDays(text.toLong())

    private val EXCEL_START = LocalDate.of(1899, 12, 30)
}
