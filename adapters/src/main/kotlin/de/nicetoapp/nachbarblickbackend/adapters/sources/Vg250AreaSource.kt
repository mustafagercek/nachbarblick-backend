package de.nicetoapp.nachbarblickbackend.adapters.sources

import de.nicetoapp.nachbarblickbackend.adapters.util.Downloads
import de.nicetoapp.nachbarblickbackend.domain.model.Areas
import de.nicetoapp.nachbarblickbackend.domain.ports.AreaSource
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
) : AreaSource {

    @OptIn(ExperimentalPathApi::class)
    override fun fetch(): Areas {
        val folder = Files.createTempDirectory("nachbarblick-areas")
        try {
            val zip = downloads.verified(zipUrl, folder.resolve("areas.zip"))
            ZipFile(zip.toFile()).use {
                val date = it.read("aktualitaet.txt") { input -> String(input.readAllBytes(), Charsets.ISO_8859_1) }
                val geoPackage = folder.resolve("areas.gpkg")
                it.read("DE_VG250.gpkg") { input -> Files.copy(input, geoPackage) }
                return Vg250GeoPackage(geoPackage).read(LocalDate.parse(date.trim(), GERMAN_DATE))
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
