package de.nicetoapp.nachbarblickbackend.pipelines.places.sources

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.ChargingDetails
import de.nicetoapp.nachbarblickbackend.domain.model.GeoPoint
import de.nicetoapp.nachbarblickbackend.domain.model.PlugType
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.pipelines.places.Amenity
import de.nicetoapp.nachbarblickbackend.pipelines.places.AmenitySource
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Downloads
import de.nicetoapp.nachbarblickbackend.pipelines.shared.RawExtract
import de.nicetoapp.nachbarblickbackend.pipelines.shared.RawRecord
import de.nicetoapp.nachbarblickbackend.pipelines.shared.importLog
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

    override val source = CHARGING_REGISTER
    override val table = "raw.bnetza_charging_units"
    override val kinds = setOf(AmenityKind.CHARGING_STATION)
    override val state = null

    override fun fetch(): RawExtract {
        val (link, date) = LINK.findAll(downloads.text(pageUrl)).map { it.groupValues[1] to LocalDate.parse(it.groupValues[2]) }
            .maxByOrNull { it.second } ?: throw IOException("No link to the CSV file on $pageUrl")
        val file = Files.createTempFile("nachbarblick-charging", ".csv")
        try {
            downloads.toFile(URI(pageUrl).resolve(link).toString(), file)
            val units = read(file).distinctBy { it.externalId }
            return RawExtract(date, units, withoutPosition = units.count { it.location == null })
        } finally {
            file.deleteIfExists()
        }
    }

    /** One record is one charging unit, under the names of the columns */
    private fun read(file: Path): List<RawRecord> = Files.newBufferedReader(file).use { reader ->
        // Some lines of explanation come first
        val header = generateSequence { reader.readLine() }.firstOrNull { LAT in it } ?: throw IOException("The file has no column $LAT")
        val columns = header.removePrefix("\uFEFF").split(';').map { it.trim('"', ' ') }
        (NEEDED - columns.toSet()).firstOrNull()?.let { throw IOException("The file has no column $it") }
        val kept = columns.withIndex().filter { (_, name) -> name in NEEDED || name in USEFUL || name.startsWith(PLUG_TYPES) || name.startsWith(PLUG_POWERS) }
        val lon = columns.indexOf(LON)
        CSVFormat.DEFAULT.builder().setDelimiter(';').get().parse(reader).filter { it.size() > lon }.map { row ->
            val values = kept.filter { it.index < row.size() }.associate { (i, name) -> name to row[i].trim() }
                .filter { (name, value) -> value.isNotEmpty() && (name != OPERATOR || ORGANISATION.containsMatchIn(value)) }
            val location = number(values[LAT])?.let { y -> number(values[LON])?.let { x -> GeoPoint(y, x) } }
            RawRecord(values.getValue(ID), values, location)
        }
    }

    override fun interpret(records: List<RawRecord>): List<Amenity> {
        val unknownPlugs = mutableSetOf<String>()
        val places = records.filter { it.location != null }.groupBy { it.location!! }.map { (location, units) ->
            // The oldest unit stands for all: its id stays the same when others are added
            val oldest = units.minBy { it.externalId.toLong() }
            Amenity(
                externalId = oldest.externalId,
                kind = AmenityKind.CHARGING_STATION,
                name = oldest.values[OPERATOR],
                address = oldest.values["Straße"]?.let { listOfNotNull(it, oldest.values["Hausnummer"]?.takeIf { n -> n != "0" }).joinToString(" ") },
                location = location,
                lastEdited = null, // the register does not say
                details = units.map { details(it, unknownPlugs) }.let { all ->
                    ChargingDetails(all.maxOf { it.maxPowerKw }, all.sumOf { it.points }, all.flatMap { it.plugs }.toSortedSet(), all.mapNotNull { it.operatingSince }.minOrNull())
                },
            )
        }
        if (unknownPlugs.isNotEmpty()) importLog.warn("  unknown plugs left out: {}", unknownPlugs)
        return places
    }

    private fun details(unit: RawRecord, unknownPlugs: MutableSet<String>): ChargingDetails {
        // One field can have several: AC Typ 2 Steckdose; AC Schuko
        fun all(columns: String) = unit.values.filterKeys { it.startsWith(columns) }.values.flatMap { it.split(';') }.map(String::trim).filter(String::isNotEmpty)
        val strongestPlug = all(PLUG_POWERS).mapNotNull(::number).maxOrNull()
        return ChargingDetails(
            maxPowerKw = listOfNotNull(strongestPlug, number(unit.values[UNIT_POWER])).minOrNull() ?: throw IOException("Unit ${unit.externalId} has no power"),
            points = unit.values.getValue(POINTS).toInt(),
            plugs = all(PLUG_TYPES).mapNotNull { text ->
                PLUGS.entries.firstOrNull { it.key in text }?.value.also { if (it == null) unknownPlugs += text }
            }.toSet(),
            operatingSince = unit.values[SINCE]?.let { LocalDate.parse(it, GERMAN_DATE) },
        )
    }

    private fun number(text: String?) = text?.trim()?.replace(',', '.')?.toDoubleOrNull()

    private companion object {
        const val ID = "Ladeeinrichtungs-ID"
        const val OPERATOR = "Betreiber"
        const val LAT = "Breitengrad"
        const val LON = "Längengrad"
        const val POINTS = "Anzahl Ladepunkte"
        const val UNIT_POWER = "Nennleistung Ladeeinrichtung [kW]"
        const val SINCE = "Inbetriebnahmedatum"
        const val PLUG_TYPES = "Steckertypen"
        const val PLUG_POWERS = "Nennleistung Stecker"
        val NEEDED = setOf(ID, OPERATOR, "Straße", "Hausnummer", LAT, LON, POINTS, UNIT_POWER, SINCE)

        /** Not used yet. Other columns stay out, some can have names of persons */
        val USEFUL = setOf("Postleitzahl", "Ort", "Status", "Art der Ladeeinrichtung", "Öffnungszeiten", "Bezahlsysteme")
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
