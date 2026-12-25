package de.nicetoapp.nachbarblickbackend.adapters.sources.population

import de.nicetoapp.nachbarblickbackend.adapters.sources.LAND
import de.nicetoapp.nachbarblickbackend.adapters.sources.VG250_EW
import de.nicetoapp.nachbarblickbackend.adapters.util.Dbf
import de.nicetoapp.nachbarblickbackend.adapters.util.Downloads
import de.nicetoapp.nachbarblickbackend.adapters.util.RemoteZip
import de.nicetoapp.nachbarblickbackend.adapters.util.importLog
import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityKey
import de.nicetoapp.nachbarblickbackend.domain.model.PopulationYear
import de.nicetoapp.nachbarblickbackend.domain.model.RawExtract
import de.nicetoapp.nachbarblickbackend.domain.model.RawRecord
import de.nicetoapp.nachbarblickbackend.domain.ports.RawSource
import java.io.IOException
import java.time.LocalDate

/** Residents on 31 December: one folder per year, we only read one small table from each ZIP */
class Vg250PopulationSource(
    private val downloads: Downloads,
    private val baseUrl: String = VG250_EW.url,
) : RawSource {
    override val source = VG250_EW
    override val table = "raw.bkg_population"

    override fun fetch(): RawExtract {
        val years = YEAR_FOLDER.findAll(downloads.text(baseUrl)).map { it.groupValues[1].toInt() }.distinct().sorted().toList()
        return RawExtract(years.lastOrNull()?.let(::lastDay), years.flatMap(::fetch))
    }

    private fun lastDay(year: Int) = LocalDate.of(year, 12, 31)

    private fun fetch(year: Int): Collection<RawRecord> {
        importLog.info("  reading {}", year)
        val folder = "$baseUrl$year/"
        val zip = SHAPE_ZIP.find(downloads.text(folder))?.groupValues?.get(1) ?: throw IOException("No ZIP in $folder")
        return Dbf(RemoteZip(downloads, folder + zip).read("vg250_gem.dbf"))
            .rows("AGS", "GF", "EWZ")
            .filter { (_, gf, _) -> gf.toDouble().toInt() == LAND }
            .associate { (key, gf, total) -> key to RawRecord("$year:$key", mapOf("AGS" to key, "GF" to gf, "EWZ" to total), location = null, lastEdited = lastDay(year)) }
            .values
    }

    fun interpret(records: List<RawRecord>): List<PopulationYear> = records.groupBy { it.lastEdited!! }.toSortedMap()
        .map { (date, rows) -> PopulationYear(date, rows.associate { MunicipalityKey(it.values.getValue("AGS")) to parseTotal(it.values.getValue("EWZ")) }) }

    /** Empty or negative = unknown. Some years write 66113.000000000000000 */
    private fun parseTotal(text: String): Int? =
        if (text.isEmpty()) null else text.toBigDecimal().intValueExact().takeIf { it >= 0 }

    private companion object {
        val YEAR_FOLDER = Regex("""href="(\d{4})/"""")
        val SHAPE_ZIP = Regex("""href="([^"/]*utm32s\.shape[^"/]*\.zip)"""")
    }
}
