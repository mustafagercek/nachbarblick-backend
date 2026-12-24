package de.nicetoapp.nachbarblickbackend.adapters.sources

import de.nicetoapp.nachbarblickbackend.adapters.util.Downloads
import de.nicetoapp.nachbarblickbackend.adapters.util.importLog
import de.nicetoapp.nachbarblickbackend.domain.model.Amenity
import de.nicetoapp.nachbarblickbackend.domain.model.AmenityExtract
import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.ChargingDetails
import de.nicetoapp.nachbarblickbackend.domain.model.GeoPoint
import de.nicetoapp.nachbarblickbackend.domain.model.PlugType
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.domain.ports.AmenitySource
import org.apache.commons.csv.CSVFormat
import java.io.IOException
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.io.path.deleteIfExists

val CHARGING_REGISTER = Source(
    id = "bnetza-charging",
    name = "Ladesäulenregister der Bundesnetzagentur",
    url = "https://www.bundesnetzagentur.de/DE/Fachthemen/ElektrizitaetundGas/E-Mobilitaet/start.html",
    license = "CC-BY-4.0",
    attribution = "Bundesnetzagentur.de",
)

/**
 * Public charging stations of all of Germany, one CSV file (~60 MB) with a new address for each update.
 *
 * - **One entry is one charging unit.** We make one place of all units with the same coordinates.
 *   Units a few metres apart stay separate places. Some entries are in it twice.
 * - **Not complete:** only operators that have finished the registration are in it.
 * - **Operators can be private persons.** We only keep names that clearly belong to a company or a town.
 * - **Not live:** it does not say whether a station is occupied.
 */
class ChargingStationSource(
    private val downloads: Downloads,
    private val pageUrl: String = CHARGING_REGISTER.url,
) : AmenitySource {

    override fun fetch(): AmenityExtract {
        val (link, date) = LINK.findAll(downloads.text(pageUrl)).map { it.groupValues[1] to LocalDate.parse(it.groupValues[2]) }
            .maxByOrNull { it.second } ?: throw IOException("No link to the CSV file on $pageUrl")
        val file = Files.createTempFile("nachbarblick-charging", ".csv")
        try {
            downloads.toFile(URI(pageUrl).resolve(link).toString(), file)
            val units = read(file).distinctBy { it.id }
            val places = units.filter { it.location != null }.groupBy { it.location!! }.map { (location, units) -> place(location, units) }
            return AmenityExtract(date, state = null, places, withoutPosition = units.count { it.location == null })
        } finally {
            file.deleteIfExists()
        }
    }

    private class ChargingUnit(
        val id: Long, val operator: String, val address: String?, val location: GeoPoint?, val details: ChargingDetails,
    )

    /** The oldest unit stands for all: its id stays the same when others are added */
    private fun place(location: GeoPoint, units: List<ChargingUnit>): Amenity {
        val oldest = units.minBy { it.id }
        return Amenity(
            externalId = oldest.id.toString(),
            kind = AmenityKind.CHARGING_STATION,
            name = oldest.operator.takeIf(ORGANISATION::containsMatchIn),
            address = oldest.address,
            location = location,
            lastEdited = null, // the register does not say
            details = ChargingDetails(
                maxPowerKw = units.maxOf { it.details.maxPowerKw },
                points = units.sumOf { it.details.points },
                plugs = units.flatMap { it.details.plugs }.toSortedSet(),
                operatingSince = units.mapNotNull { it.details.operatingSince }.minOrNull(),
            ),
        )
    }

    private fun read(file: Path): List<ChargingUnit> = Files.newBufferedReader(file).use { reader ->
        // Some lines of explanation come first
        val header = generateSequence { reader.readLine() }.firstOrNull { "Breitengrad" in it }
            ?: throw IOException("The file has no column Breitengrad")
        val columns = header.removePrefix("\uFEFF").split(';').map { it.trim('"', ' ') }
        fun column(name: String) = columns.indexOf(name).also { if (it < 0) throw IOException("The file has no column $name") }
        val id = column("Ladeeinrichtungs-ID")
        val operator = column("Betreiber")
        val street = column("Straße")
        val number = column("Hausnummer")
        val lat = column("Breitengrad")
        val lon = column("Längengrad")
        val points = column("Anzahl Ladepunkte")
        val unitPower = column("Nennleistung Ladeeinrichtung [kW]")
        val since = column("Inbetriebnahmedatum")
        val plugTypes = columns.indices.filter { columns[it].startsWith("Steckertypen") }
        val plugPowers = columns.indices.filter { columns[it].startsWith("Nennleistung Stecker") }
        val unknownPlugs = mutableSetOf<String>()
        val units = CSVFormat.DEFAULT.builder().setDelimiter(';').get().parse(reader).filter { it.size() > lon }.map { row ->
            // One field can have several: AC Typ 2 Steckdose; AC Schuko
            fun all(columns: List<Int>) = columns.filter { it < row.size() }.flatMap { row[it].split(';') }.map(String::trim).filter(String::isNotEmpty)
            val strongestPlug = all(plugPowers).mapNotNull(::number).maxOrNull()
            val whole = number(row[unitPower])
            ChargingUnit(
                id = row[id].trim().toLong(),
                operator = row[operator].trim(),
                address = row[street].trim().ifEmpty { null }
                    ?.let { listOfNotNull(it, row[number].trim().takeIf { n -> n.isNotEmpty() && n != "0" }).joinToString(" ") },
                location = number(row[lat])?.let { y -> number(row[lon])?.let { x -> GeoPoint(y, x) } },
                details = ChargingDetails(
                    maxPowerKw = listOfNotNull(strongestPlug, whole).minOrNull() ?: throw IOException("Unit ${row[id]} has no power"),
                    points = row[points].trim().toInt(),
                    plugs = all(plugTypes).mapNotNull { text ->
                        PLUGS.entries.firstOrNull { it.key in text }?.value.also { if (it == null) unknownPlugs += text }
                    }.toSet(),
                    operatingSince = row[since].trim().ifEmpty { null }?.let { LocalDate.parse(it, GERMAN_DATE) },
                ),
            )
        }
        if (unknownPlugs.isNotEmpty()) importLog.warn("  unknown plugs left out: {}", unknownPlugs)
        units
    }

    private fun number(text: String) = text.trim().replace(',', '.').toDoubleOrNull()

    private companion object {
        val GERMAN_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")
        val PLUGS = mapOf(
            "Typ 2" to PlugType.TYPE_2, "CCS" to PlugType.CCS, "CHAdeMO" to PlugType.CHADEMO, "Schuko" to PlugType.SCHUKO,
            "Typ 1" to PlugType.TYPE_1, "CEE" to PlugType.CEE, "MCS" to PlugType.MCS,
        )
        val LINK = Regex("""href="([^"]*Ladesaeulenregister_BNetzA_(\d{4}-\d{2}-\d{2})\.csv[^"]*)"""")
        val ORGANISATION = Regex(
            """\b(gmbh|mbh|ag|kg|kgaa|ohg|gbr|ug|se|eg|e\.? ?g|e\.? ?v|b\.?v|ltd|inc|s\.?a|aör|kdör|a\.ö\.r|s\.à)\b|""" +
                """werke?\b|stadt|gemeinde|markt\b|landkreis|landratsamt|kreis\b|verband|genossenschaft|energie|universität|hochschule|klinik""",
            setOf(RegexOption.IGNORE_CASE),
        )
    }
}
