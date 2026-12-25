package de.nicetoapp.nachbarblickbackend.adapters.sources.areas

import de.nicetoapp.nachbarblickbackend.adapters.sources.VG250_EW
import de.nicetoapp.nachbarblickbackend.adapters.util.Downloads
import de.nicetoapp.nachbarblickbackend.domain.model.Areas
import de.nicetoapp.nachbarblickbackend.domain.model.RawExtract
import de.nicetoapp.nachbarblickbackend.domain.model.RawRecord
import de.nicetoapp.nachbarblickbackend.domain.ports.RawSource
import java.io.IOException
import java.nio.file.Files
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.zip.ZipFile
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively

/** Downloads the current boundaries of all districts and municipalities (~70 MB) */
class Vg250AreaSource(
    private val downloads: Downloads,
    private val zipUrl: String = "${VG250_EW.url}aktuell/vg250-ew_12-31.utm32s.gpkg.ebenen.zip",
) : RawSource {
    override val source = VG250_EW
    override val table = "raw.bkg_areas"

    @OptIn(ExperimentalPathApi::class)
    override fun fetch(): RawExtract {
        val folder = Files.createTempDirectory("nachbarblick-areas")
        try {
            val zip = downloads.verified(zipUrl, folder.resolve("areas.zip"))
            ZipFile(zip.toFile()).use {
                val date = it.read("aktualitaet.txt") { input -> String(input.readAllBytes(), Charsets.ISO_8859_1) }
                val geoPackage = folder.resolve("areas.gpkg")
                it.read("DE_VG250.gpkg") { input -> Files.copy(input, geoPackage) }
                val dataDate = LocalDate.parse(date.trim(), GERMAN_DATE)
                return RawExtract(dataDate, Vg250GeoPackage(geoPackage).read(dataDate))
            }
        } finally {
            folder.deleteRecursively()
        }
    }

    fun interpret(records: List<RawRecord>): Areas = Vg250Areas.interpret(records)

    private fun <T> ZipFile.read(fileName: String, use: (java.io.InputStream) -> T): T {
        val entry = entries().asSequence().singleOrNull { it.name.substringAfterLast('/') == fileName }
            ?: throw IOException("Not exactly one $fileName in $zipUrl")
        return getInputStream(entry).use(use)
    }

    private companion object {
        val GERMAN_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")
    }
}
