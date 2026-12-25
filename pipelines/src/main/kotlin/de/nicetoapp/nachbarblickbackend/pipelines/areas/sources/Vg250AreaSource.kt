package de.nicetoapp.nachbarblickbackend.pipelines.areas.sources

import de.nicetoapp.nachbarblickbackend.pipelines.shared.Downloads
import de.nicetoapp.nachbarblickbackend.pipelines.shared.RawExtract
import de.nicetoapp.nachbarblickbackend.pipelines.shared.RawSource
import de.nicetoapp.nachbarblickbackend.pipelines.shared.VG250_EW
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

    private fun <T> ZipFile.read(fileName: String, use: (java.io.InputStream) -> T): T {
        val entry = entries().asSequence().singleOrNull { it.name.substringAfterLast('/') == fileName }
            ?: throw IOException("Not exactly one $fileName in $zipUrl")
        return getInputStream(entry).use(use)
    }

    private companion object {
        val GERMAN_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")
    }
}
