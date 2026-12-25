package de.nicetoapp.nachbarblickbackend.pipelines.areas.sources

import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Downloads
import de.nicetoapp.nachbarblickbackend.pipelines.shared.RawExtract
import de.nicetoapp.nachbarblickbackend.pipelines.shared.RawRecord
import de.nicetoapp.nachbarblickbackend.pipelines.shared.RawSource
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Xlsx
import de.nicetoapp.nachbarblickbackend.pipelines.shared.importLog
import java.io.IOException
import java.nio.file.Files
import java.time.LocalDate

val DESTATIS_CHANGES = Source(
    id = "destatis-changes",
    name = "Gemeindeverzeichnis, Namens- und Gebietsänderungen der Gemeinden",
    url = "https://www.destatis.de/DE/Themen/Laender-Regionen/Regionales/Gemeindeverzeichnis/Namens-Grenz-Aenderung/namens-grenz-aenderung.html",
    license = "Copying and distribution allowed with credit",
    attribution = "© Statistisches Bundesamt (Destatis)",
)

/** Which municipality became part of which: one Excel file for each full year. Our numbers of residents start at the end of 2009 */
class DestatisChangeSource(private val downloads: Downloads) : RawSource {
    override val source = DESTATIS_CHANGES
    override val table = "raw.destatis_municipality_changes"

    override fun fetch(): RawExtract {
        // The current year has another name, e.g. 2026-11.html
        val years = YEAR_PAGE.findAll(downloads.text(source.url)).map { it.groupValues[1].toInt() }.filter { it >= FIRST_YEAR }.distinct().sorted().toList()
        if (years.isEmpty() || years != (FIRST_YEAR..years.last()).toList()) throw IOException("Years are missing on ${source.url}: $years")
        return RawExtract(LocalDate.of(years.last(), 12, 31), years.flatMap(::fetch))
    }

    private fun fetch(year: Int): List<RawRecord> {
        importLog.info("  reading {}", year)
        val file = Files.createTempFile("changes", ".xlsx")
        try {
            downloads.toFile("${source.url.substringBeforeLast('/')}/$year.xlsx?__blob=publicationFile", file)
            return changeRecords(year, Xlsx(file).rows(sheet = 2)).ifEmpty { throw IOException("No changes in the file of $year") }
        } finally {
            Files.deleteIfExists(file)
        }
    }

    private companion object {
        const val FIRST_YEAR = 2010
        val YEAR_PAGE = Regex("""Namens-Grenz-Aenderung/(\d{4})\.html""")
    }
}

/** Only municipalities, the associations of several (Gemeindeverband) have no key of their own */
internal fun changeRecords(year: Int, rows: List<Map<String, String>>): List<RawRecord> {
    val changes = rows.filter { KEY.matches(it["D"].orEmpty()) && KEY.matches(it["J"].orEmpty()) }
    val seen = mutableMapOf<String, Int>()
    return changes.map { row ->
        val id = "$year:${row["A"]}:${row["D"]}:${row["J"]}"
        val again = seen.merge(id, 1, Int::plus)!!
        RawRecord(if (again == 1) id else "$id:$again", COLUMNS.mapNotNull { (column, name) -> row[column]?.let { name to it } }.toMap(), location = null)
    }
}

private val KEY = Regex("""\d{8}""")

/** The same in all years. Old and new have the same titles in the file */
private val COLUMNS = mapOf(
    "A" to "Kennziffer", "D" to "AGS abgebend", "E" to "Name abgebend", "F" to "Änderungsart", "G" to "Fläche qm", "H" to "Einwohner",
    "J" to "AGS aufnehmend", "K" to "Name aufnehmend", "L" to "Wirksamkeitsdatum juristisch", "M" to "Wirksamkeitsdatum statistisch",
)
