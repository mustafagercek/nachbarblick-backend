package de.nicetoapp.nachbarblickbackend.adapters.sources

import de.nicetoapp.nachbarblickbackend.adapters.util.Downloads
import de.nicetoapp.nachbarblickbackend.domain.model.Amenity
import de.nicetoapp.nachbarblickbackend.domain.model.AmenityExtract
import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.GeoPoint
import de.nicetoapp.nachbarblickbackend.domain.model.HospitalDetails
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.domain.ports.AmenitySource
import org.w3c.dom.Element
import java.io.IOException
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.zip.ZipFile
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.io.path.deleteIfExists

val HOSPITAL_ATLAS = Source(
    id = "klinik-atlas",
    name = "Bundes-Klinik-Atlas",
    url = "https://bundes-klinik-atlas.de/open-data/",
    license = "Not clear: official open data export, but the imprint asks for consent. Ask the G-BA before publishing",
    attribution = "Bundes-Klinik-Atlas, Gemeinsamer Bundesausschuss",
)

/**
 * All hospitals of Germany from the official export (one XML file in a ZIP, new address for each update).
 *
 * - **Terms not clear**, see [HOSPITAL_ATLAS]. OpenStreetMap could replace it, but it hardly knows any beds.
 * - **One entry is one location.** A hospital with several locations is several places.
 * - **Emergency level 9** is not explained in the export, we save it as unknown.
 */
class HospitalSource(
    private val downloads: Downloads,
    private val pageUrl: String = HOSPITAL_ATLAS.url,
    private val pause: Duration = Duration.ofSeconds(15), // their robots.txt asks for it
) : AmenitySource {

    override fun fetch(): AmenityExtract {
        val (link, date) = LINK.findAll(downloads.text(pageUrl))
            .map { it.groupValues[1] to LocalDate.parse(it.groupValues[2], DateTimeFormatter.BASIC_ISO_DATE) }
            .maxByOrNull { it.second } ?: throw IOException("No link to the export on $pageUrl")
        val file = Files.createTempFile("nachbarblick-hospitals", ".zip")
        try {
            Thread.sleep(pause.toMillis())
            downloads.toFile(URI(pageUrl).resolve(link).toString(), file)
            val locations = read(file)
            val places = locations.mapNotNull(::toAmenity)
            return AmenityExtract(date, state = null, places, withoutPosition = locations.size - places.size)
        } finally {
            file.deleteIfExists()
        }
    }

    private fun read(file: Path): List<Element> = ZipFile(file.toFile()).use { zip ->
        val entry = zip.entries().asSequence().firstOrNull { it.name.endsWith(".xml") && !it.name.startsWith("__MACOSX") }
            ?: throw IOException("No XML file in the export")
        val factory = DocumentBuilderFactory.newInstance().apply {
            setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }
        zip.getInputStream(entry).use { factory.newDocumentBuilder().parse(it) }.documentElement.all("Standort")
    }

    private fun toAmenity(location: Element): Amenity? {
        val contact = location.all("StandortKontaktDaten").single()
        val emergency = location.all("StandortNotfallversorgung").firstOrNull()
        val lat = contact.getAttribute("Breitengrad").replace(',', '.').toDoubleOrNull() ?: return null
        val lon = contact.getAttribute("Laengengrad").replace(',', '.').toDoubleOrNull() ?: return null
        return Amenity(
            externalId = contact.getAttribute("STOID"),
            kind = AmenityKind.HOSPITAL,
            name = contact.getAttribute("Name").trim().ifEmpty { null },
            address = contact.getAttribute("Strasse").trim().ifEmpty { null },
            location = GeoPoint(lat, lon),
            lastEdited = null, // the export does not say
            details = HospitalDetails(
                beds = location.all("StandortStrukturDaten").firstOrNull()?.getAttribute("AnzahlBetten")?.toIntOrNull(),
                emergencyLevel = emergency?.getAttribute("Stufe")?.toIntOrNull()?.takeIf { it in 0..3 },
                childrenEmergencyLevel = emergency?.getAttribute("Kinder")?.toIntOrNull()?.takeIf { it in 0..3 },
                // "Innere Medizin/Schwerpunkt Kardiologie" is Innere Medizin
                departments = location.all("Fachabteilung").map { it.getAttribute("Bezeichnung").substringBefore('/').trim() }
                    .filter { it.isNotEmpty() && !it.startsWith("Sonstige") }.toSet(),
            ),
        )
    }

    private fun Element.all(tag: String) = getElementsByTagName(tag).let { found -> List(found.length) { found.item(it) as Element } }

    private companion object {
        val LINK = Regex("""href="([^"]*Datenexport_(\d{8})\.zip)"""")
    }
}
