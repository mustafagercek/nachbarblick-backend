package de.nicetoapp.nachbarblickbackend.pipelines.places.sources

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.GeoPoint
import de.nicetoapp.nachbarblickbackend.domain.model.HospitalDetails
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.pipelines.places.Amenity
import de.nicetoapp.nachbarblickbackend.pipelines.places.AmenitySource
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Downloads
import de.nicetoapp.nachbarblickbackend.pipelines.shared.RawExtract
import de.nicetoapp.nachbarblickbackend.pipelines.shared.RawRecord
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

    override val source = HOSPITAL_ATLAS
    override val table = "raw.klinikatlas_hospitals"
    override val kinds = setOf(AmenityKind.HOSPITAL)
    override val state = null

    override fun fetch(): RawExtract {
        val (link, date) = LINK.findAll(downloads.text(pageUrl))
            .map { it.groupValues[1] to LocalDate.parse(it.groupValues[2], DateTimeFormatter.BASIC_ISO_DATE) }
            .maxByOrNull { it.second } ?: throw IOException("No link to the export on $pageUrl")
        val file = Files.createTempFile("nachbarblick-hospitals", ".zip")
        try {
            Thread.sleep(pause.toMillis())
            downloads.toFile(URI(pageUrl).resolve(link).toString(), file)
            val locations = read(file).map(::toRecord)
            return RawExtract(date, locations, withoutPosition = locations.count { it.location == null })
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

    /** Under the names of the attributes in the export. Those about contact persons are left out */
    private fun toRecord(location: Element): RawRecord {
        val contact = location.all("StandortKontaktDaten").single()
        val beds = location.all("StandortStrukturDaten").firstOrNull()
        val emergency = location.all("StandortNotfallversorgung").firstOrNull()
        val values = listOf("Name", "Strasse", "Breitengrad", "Laengengrad").associateWith { contact.getAttribute(it) } +
            mapOf("AnzahlBetten" to beds?.getAttribute("AnzahlBetten"), "Stufe" to emergency?.getAttribute("Stufe"), "Kinder" to emergency?.getAttribute("Kinder")) +
            ("Fachabteilungen" to location.all("Fachabteilung").joinToString(SEPARATOR) { it.getAttribute("Bezeichnung").trim() })
        fun number(name: String) = values[name]?.replace(',', '.')?.toDoubleOrNull()
        val position = number("Breitengrad")?.let { lat -> number("Laengengrad")?.let { lon -> GeoPoint(lat, lon) } }
        return RawRecord(contact.getAttribute("STOID"), values.mapNotNull { (name, value) -> value?.trim()?.ifEmpty { null }?.let { name to it } }.toMap(), position)
    }

    override fun interpret(records: List<RawRecord>): List<Amenity> = records.filter { it.location != null }.map { hospital ->
        val values = hospital.values
        Amenity(
            externalId = hospital.externalId,
            kind = AmenityKind.HOSPITAL,
            name = values["Name"],
            address = values["Strasse"],
            location = hospital.location!!,
            lastEdited = null, // the export does not say
            details = HospitalDetails(
                beds = values["AnzahlBetten"]?.toIntOrNull(),
                emergencyLevel = values["Stufe"]?.toIntOrNull()?.takeIf { it in 0..3 },
                childrenEmergencyLevel = values["Kinder"]?.toIntOrNull()?.takeIf { it in 0..3 },
                // "Innere Medizin/Schwerpunkt Kardiologie" is Innere Medizin
                departments = values["Fachabteilungen"].orEmpty().split(SEPARATOR).map { it.substringBefore('/').trim() }
                    .filter { it.isNotEmpty() && !it.startsWith("Sonstige") }.toSet(),
            ),
        )
    }

    private fun Element.all(tag: String) = getElementsByTagName(tag).let { found -> List(found.length) { found.item(it) as Element } }

    private companion object {
        const val SEPARATOR = " | "
        val LINK = Regex("""href="([^"]*Datenexport_(\d{8})\.zip)"""")
    }
}
