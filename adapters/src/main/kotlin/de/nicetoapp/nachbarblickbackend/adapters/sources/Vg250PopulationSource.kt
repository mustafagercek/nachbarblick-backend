package de.nicetoapp.nachbarblickbackend.adapters.sources

import de.nicetoapp.nachbarblickbackend.adapters.util.Dbf
import de.nicetoapp.nachbarblickbackend.adapters.util.Downloads
import de.nicetoapp.nachbarblickbackend.adapters.util.RemoteZip
import de.nicetoapp.nachbarblickbackend.adapters.util.importLog
import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityKey
import de.nicetoapp.nachbarblickbackend.domain.model.PopulationYear
import de.nicetoapp.nachbarblickbackend.domain.ports.PopulationSource
import java.io.IOException
import java.time.LocalDate

/** Residents on 31 December: one folder per year, we only read one small table from each ZIP */
class Vg250PopulationSource(
    private val downloads: Downloads,
    private val baseUrl: String = VG250_EW.url,
) : PopulationSource {

    override fun years(): List<Int> =
        YEAR_FOLDER.findAll(downloads.text(baseUrl)).map { it.groupValues[1].toInt() }.distinct().sorted().toList()

    override fun fetch(year: Int): PopulationYear {
        importLog.info("  reading {}", year)
        val folder = "$baseUrl$year/"
        val zip = SHAPE_ZIP.find(downloads.text(folder))?.groupValues?.get(1) ?: throw IOException("No ZIP in $folder")
        val totals = Dbf(RemoteZip(downloads, folder + zip).read("vg250_gem.dbf"))
            .rows("AGS", "GF", "EWZ")
            .filter { (_, gf, _) -> gf.toDouble().toInt() == LAND }
            .associate { (key, _, total) -> MunicipalityKey(key) to parseTotal(total) }
        return PopulationYear(LocalDate.of(year, 12, 31), totals)
    }

    /** Empty or negative = unknown. Some years write 66113.000000000000000 */
    private fun parseTotal(text: String): Int? =
        if (text.isEmpty()) null else text.toBigDecimal().intValueExact().takeIf { it >= 0 }

    private companion object {
        val YEAR_FOLDER = Regex("""href="(\d{4})/"""")
        val SHAPE_ZIP = Regex("""href="([^"/]*utm32s\.shape[^"/]*\.zip)"""")
    }
}
