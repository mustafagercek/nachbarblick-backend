package de.nicetoapp.nachbarblickbackend.pipelines.energy.sources

import de.nicetoapp.nachbarblickbackend.domain.model.GeoPoint
import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityKey
import de.nicetoapp.nachbarblickbackend.domain.model.SolarKind
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.pipelines.energy.model.RegisteredPlant.Phase
import de.nicetoapp.nachbarblickbackend.pipelines.energy.model.Plant
import de.nicetoapp.nachbarblickbackend.pipelines.energy.model.RegisterExtract
import de.nicetoapp.nachbarblickbackend.pipelines.energy.model.RegisteredPlant
import de.nicetoapp.nachbarblickbackend.pipelines.energy.model.SolarDetails
import de.nicetoapp.nachbarblickbackend.pipelines.energy.model.StorageDetails
import de.nicetoapp.nachbarblickbackend.pipelines.energy.model.WindDetails
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Downloads
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Interpreter
import de.nicetoapp.nachbarblickbackend.pipelines.shared.RawExtract
import de.nicetoapp.nachbarblickbackend.pipelines.shared.RawRecord
import de.nicetoapp.nachbarblickbackend.pipelines.shared.RawSource
import de.nicetoapp.nachbarblickbackend.pipelines.shared.importLog
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.io.IOException
import java.net.URLEncoder
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Official register of all power plants in Germany */
val MASTR = Source(
    id = "mastr",
    name = "Marktstammdatenregister",
    url = "https://www.marktstammdatenregister.de/MaStR",
    license = "dl-de/by-2-0",
    attribution = "Bundesnetzagentur, Marktstammdatenregister, dl-de/by-2-0",
)

/**
 * Reads the public list in few large pages with pauses. Only [FIELDS] are saved, so names of private persons never get into the database.
 *
 * Operators enter the data themselves, so it has gaps. Numbers as of 2026-12-23, all of Germany:
 *
 * - **No municipality key** (1,920 wind, 10 solar, 35 storage): at sea, abroad, or only the 5 digits of the
 *   district. Left out here and only counted.
 * - **Municipality key we do not know** (196 wind, 65 solar): municipalities that have merged since. The pipeline
 *   finds today's one with the changes of Destatis. If that fails, it is left out and noted in import_issues.
 * - **Coordinates contradict the municipality** (767 wind, 318 solar, 12 storage): more than 10 km outside its
 *   boundary, some even in the North Sea. The pipeline keeps plant and municipality, drops the coordinates and
 *   notes it in import_issues. We trust the municipality more, but cannot know which of the two is wrong.
 * - **Capacity of batteries** is sometimes entered in MWh instead of kWh. Impossible values become null.
 * - **Area of solar parks** is only known for about half of those on open land.
 * - **Planned solar parks and batteries have no site id yet**, so each unit is a project of its own. Once in
 *   operation they get a new project, and the planned one is marked as missing.
 */
abstract class MastrRegister<D>(
    private val downloads: Downloads,
    private val baseUrl: String,
    private val pause: Duration,
    /** One query each. They must not overlap */
    private val filters: List<String>,
    final override val table: String,
) : RawSource, Interpreter<RegisterExtract<D>> {
    final override val source = MASTR
    private val json = JsonMapper()

    /** Null = not the kind of plant we want */
    protected abstract fun details(row: Map<String, String>, powerMw: Double): D?
    protected abstract fun group(row: Map<String, String>): String?

    override fun fetch(): RawExtract {
        val records = mutableListOf<RawRecord>()
        for (filter in filters) forEachRow(filter) { row -> toRecord(row)?.let(records::add) }
        val units = records.distinctBy { it.externalId }
        return RawExtract(dataDate = null, units, withoutPosition = units.count { it.location == null })
    }

    /** Null without a number, but all have one */
    private fun toRecord(row: JsonNode): RawRecord? {
        val values = FIELDS.mapNotNull { field ->
            row.get(field)?.takeUnless { it.isNull }?.asString()?.trim()?.takeIf { it.isNotEmpty() }?.let { field to it }
        }.toMap()
        // If the operator is a private person, the name of the wind park could be theirs
        val kept = if (values["AnlagenbetreiberPersonenArt"] == ORGANISATION) values else values - "WindparkName"
        val location = values.number("Breitengrad")?.let { lat -> values.number("Laengengrad")?.let { lon -> GeoPoint(lat, lon) } }
        return values["MaStRNummer"]?.let { RawRecord(it, kept, location) }
    }

    override fun interpret(records: List<RawRecord>): RegisterExtract<D> {
        val (inside, outside) = records.map { it to municipality(it.values) }.partition { it.second != null }
        return RegisterExtract(inside.mapNotNull { (record, municipality) -> toPlant(record, municipality!!) }, outside.size)
    }

    /** Page by page, because the raw answers are large */
    private fun forEachRow(filter: String, use: (JsonNode) -> Unit) {
        var read = 0
        var page = 1
        do {
            Thread.sleep(pause.toMillis())
            val answer = json.readTree(downloads.text(pageUrl(filter, page++)))
            val data = answer.get("Data")
            val total = answer.get("Total")
            if (data == null || !data.isArray || total == null || !total.isNumber) throw IOException("Unexpected answer: ${answer.get("Errors")}")
            if (data.isEmpty && read < total.asInt()) throw IOException("Only $read of ${total.asInt()} plants")
            data.forEach(use)
            read += data.size()
            importLog.info("  read {} of {} entries", read, total.asInt())
        } while (read < total.asInt())
    }

    private fun pageUrl(filter: String, page: Int) =
        "$baseUrl/Einheit/EinheitJson/GetErweiterteOeffentlicheEinheitStromerzeugung" +
            "?page=$page&pageSize=$PAGE_SIZE&filter=${URLEncoder.encode(filter, Charsets.UTF_8).replace("+", "%20")}"

    /** Null at sea, abroad, and for the few that only name their district */
    private fun municipality(row: Map<String, String>): MunicipalityKey? =
        row["Gemeindeschluessel"]?.takeIf(MUNICIPALITY_KEY::matches)?.let(::MunicipalityKey)

    private fun toPlant(record: RawRecord, municipality: MunicipalityKey): RegisteredPlant<D>? {
        val row = record.values
        val phase = when (row["BetriebsStatusId"]) {
            "31" -> Phase.PLANNED
            "35", "37" -> Phase.OPERATING // 37 = stopped for a while
            "38" -> Phase.DECOMMISSIONED
            else -> return null
        }
        val powerMw = (row.number("Nettonennleistung") ?: return null) / 1000
        return RegisteredPlant(
            plant = Plant(
                externalId = record.externalId,
                municipality = municipality,
                location = record.location,
                powerMw = powerMw,
                details = details(row, powerMw) ?: return null,
            ),
            phase = phase,
            approved = row["GenehmigungsMastrNummer"] != null,
            group = group(row),
            municipalityName = row["Gemeinde"] ?: return null,
            expectedStart = row["GeplantesInbetriebsnahmeDatum"]?.let(::parseDate),
            url = "$baseUrl/Einheit/Detail/IndexOeffentlich/${row["Id"]}",
        )
    }

    /** Dates look like /Date(1815609600000)/ */
    private fun parseDate(text: String): LocalDate {
        val millis = DATE.matchEntire(text)?.groupValues?.get(1) ?: throw IOException("Unknown date: $text")
        return Instant.ofEpochMilli(millis.toLong()).atZone(ZoneOffset.UTC).toLocalDate()
    }

    protected fun Map<String, String>.number(field: String): Double? = get(field)?.toDoubleOrNull()

    protected companion object {
        const val POWER_KW = "Nettonennleistung der Einheit"
        val PAUSE: Duration = Duration.ofMillis(1500)
        private const val PAGE_SIZE = 5000
        private const val ORGANISATION = "517"

        /** The register has many more, some of them with names, addresses and other data of the operators */
        private val FIELDS = listOf(
            "MaStRNummer", "Id", "BetriebsStatusId", "BetriebsStatusName", "Nettonennleistung", "Bruttoleistung", "Gemeindeschluessel", "Gemeinde",
            "Landkreis", "Bundesland", "Breitengrad", "Laengengrad", "GenehmigungsMastrNummer", "GeplantesInbetriebsnahmeDatum", "InbetriebnahmeDatum",
            "EndgueltigeStilllegungDatum", "LokationMastrNr", "AnlagenbetreiberPersonenArt",
            "WindparkName", "NabenhoeheWindenergieanlage", "RotordurchmesserWindenergieanlage", "HerstellerWindenergieanlageBezeichnung", "Typenbezeichnung",
            "ArtDerSolaranlageId", "ArtDerSolaranlageBezeichnung", "InAnspruchgenommeneFlaeche",
            "Stromspeichertechnologie", "StromspeichertechnologieBezeichnung", "NutzbareSpeicherkapazitaet",
        )
        private val MUNICIPALITY_KEY = Regex("[0-9]{8}")
        private val DATE = Regex("""/Date\((-?\d+)\)/""")
    }
}

class MastrWindTurbines(downloads: Downloads, baseUrl: String = MASTR.url, pause: Duration = PAUSE) :
    MastrRegister<WindDetails>(downloads, baseUrl, pause, listOf("Energieträger~eq~'2497'"), "raw.mastr_wind_turbines") {

    override fun details(row: Map<String, String>, powerMw: Double) =
        WindDetails(row.number("NabenhoeheWindenergieanlage"), row.number("RotordurchmesserWindenergieanlage"))

    /** Name of the wind park */
    override fun group(row: Map<String, String>) = row["WindparkName"]?.replace(Regex("\\s+"), " ")
}

/** There are almost 7 million, so the small ones are already left out in the query */
class MastrSolarParks(downloads: Downloads, baseUrl: String = MASTR.url, pause: Duration = PAUSE) :
    MastrRegister<SolarDetails>(
        downloads, baseUrl, pause,
        listOf(OPEN_LAND to 99, ROOF to 999).map { (kind, kw) ->
            "Energieträger~eq~'2495'~and~$POWER_KW~gt~'$kw'~and~Art der Solaranlage~eq~'$kind'"
        },
        "raw.mastr_solar_parks",
    ) {

    override fun details(row: Map<String, String>, powerMw: Double): SolarDetails? {
        val kind = when (row["ArtDerSolaranlageId"]) {
            OPEN_LAND -> SolarKind.OPEN_LAND
            ROOF -> SolarKind.ROOF
            else -> return null
        }
        return SolarDetails(kind, areaHa = row.number("InAnspruchgenommeneFlaeche"))
    }

    override fun group(row: Map<String, String>) = row["LokationMastrNr"]

    private companion object {
        const val OPEN_LAND = "852"
        const val ROOF = "853"
    }
}

class MastrBatteryStorages(downloads: Downloads, baseUrl: String = MASTR.url, pause: Duration = PAUSE) :
    MastrRegister<StorageDetails>(downloads, baseUrl, pause, listOf("Energieträger~eq~'2496'~and~$POWER_KW~gt~'999'"), "raw.mastr_battery_storages") {

    override fun details(row: Map<String, String>, powerMw: Double): StorageDetails? {
        if (row["Stromspeichertechnologie"] != BATTERY) return null // e.g. pumped hydro
        // Some enter MWh instead of kWh. Then the battery would be empty within seconds
        val capacityMwh = row.number("NutzbareSpeicherkapazitaet")?.div(1000)?.takeIf { it >= powerMw * MIN_HOURS }
        return StorageDetails(capacityMwh)
    }

    override fun group(row: Map<String, String>) = row["LokationMastrNr"]

    private companion object {
        const val BATTERY = "524"
        const val MIN_HOURS = 0.1
    }
}
