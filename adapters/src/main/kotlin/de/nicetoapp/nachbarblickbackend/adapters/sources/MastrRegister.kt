package de.nicetoapp.nachbarblickbackend.adapters.sources

import de.nicetoapp.nachbarblickbackend.adapters.util.Downloads
import de.nicetoapp.nachbarblickbackend.adapters.util.importLog
import de.nicetoapp.nachbarblickbackend.domain.model.GeoPoint
import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityKey
import de.nicetoapp.nachbarblickbackend.domain.model.Plant
import de.nicetoapp.nachbarblickbackend.domain.model.RegisterExtract
import de.nicetoapp.nachbarblickbackend.domain.model.RegisteredPlant
import de.nicetoapp.nachbarblickbackend.domain.model.RegisteredPlant.Phase
import de.nicetoapp.nachbarblickbackend.domain.model.SolarDetails
import de.nicetoapp.nachbarblickbackend.domain.model.SolarKind
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.domain.model.StorageDetails
import de.nicetoapp.nachbarblickbackend.domain.model.WindDetails
import de.nicetoapp.nachbarblickbackend.domain.ports.EnergyRegister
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
 * Reads the public list in few large pages with pauses. Names of private persons are dropped right here.
 *
 * Operators enter the data themselves, so it has gaps. Numbers as of 2026-12-23, all of Germany:
 *
 * - **No municipality key** (1,920 wind, 10 solar, 35 storage): at sea, abroad, or only the 5 digits of the
 *   district. Left out here and only counted.
 * - **Municipality key we do not know** (196 wind, 65 solar): probably municipalities that have merged since.
 *   Left out by the importer and noted in import_issues. Idea, not built: find the municipality by the
 *   coordinates, and accept it only if the state (first 2 digits) is the same.
 * - **Coordinates contradict the municipality** (767 wind, 318 solar, 12 storage): more than 10 km outside its
 *   boundary, some even in the North Sea. The importer keeps plant and municipality, drops the coordinates and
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
) : EnergyRegister<D> {
    private val json = JsonMapper()

    /** Null = not the kind of plant we want */
    protected abstract fun details(row: JsonNode, powerMw: Double): D?
    protected abstract fun group(row: JsonNode): String?

    override fun fetch(): RegisterExtract<D> {
        val plants = mutableListOf<RegisteredPlant<D>>()
        var withoutMunicipality = 0
        for (filter in filters) {
            forEachRow(filter) { row ->
                val municipality = municipality(row)
                if (municipality == null) withoutMunicipality++ else toPlant(row, municipality)?.let(plants::add)
            }
        }
        return RegisterExtract(plants, withoutMunicipality)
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
    private fun municipality(row: JsonNode): MunicipalityKey? =
        row.text("Gemeindeschluessel")?.takeIf(MUNICIPALITY_KEY::matches)?.let(::MunicipalityKey)

    private fun toPlant(row: JsonNode, municipality: MunicipalityKey): RegisteredPlant<D>? {
        val phase = when (row.text("BetriebsStatusId")) {
            "31" -> Phase.PLANNED
            "35", "37" -> Phase.OPERATING // 37 = stopped for a while
            "38" -> Phase.DECOMMISSIONED
            else -> return null
        }
        val powerMw = (row.number("Nettonennleistung") ?: return null) / 1000
        return RegisteredPlant(
            plant = Plant(
                externalId = row.text("MaStRNummer") ?: return null,
                municipality = municipality,
                location = row.number("Breitengrad")?.let { lat -> row.number("Laengengrad")?.let { lon -> GeoPoint(lat, lon) } },
                powerMw = powerMw,
                details = details(row, powerMw) ?: return null,
            ),
            phase = phase,
            approved = row.text("GenehmigungsMastrNummer") != null,
            group = group(row),
            municipalityName = row.text("Gemeinde") ?: return null,
            expectedStart = row.text("GeplantesInbetriebsnahmeDatum")?.let(::parseDate),
            url = "$baseUrl/Einheit/Detail/IndexOeffentlich/${row.text("Id")}",
        )
    }

    /** Dates look like /Date(1815609600000)/ */
    private fun parseDate(text: String): LocalDate {
        val millis = DATE.matchEntire(text)?.groupValues?.get(1) ?: throw IOException("Unknown date: $text")
        return Instant.ofEpochMilli(millis.toLong()).atZone(ZoneOffset.UTC).toLocalDate()
    }

    protected fun JsonNode.text(field: String): String? = value(field)?.asString()?.trim()?.takeIf { it.isNotEmpty() }
    protected fun JsonNode.number(field: String): Double? = value(field)?.takeIf { it.isNumber }?.asDouble()
    private fun JsonNode.value(field: String): JsonNode? = get(field)?.takeUnless { it.isNull }

    protected companion object {
        const val POWER_KW = "Nettonennleistung der Einheit"
        val PAUSE: Duration = Duration.ofMillis(1500)
        private const val PAGE_SIZE = 5000
        private val MUNICIPALITY_KEY = Regex("[0-9]{8}")
        private val DATE = Regex("""/Date\((-?\d+)\)/""")
    }
}

class MastrWindTurbines(downloads: Downloads, baseUrl: String = MASTR.url, pause: Duration = PAUSE) :
    MastrRegister<WindDetails>(downloads, baseUrl, pause, listOf("Energieträger~eq~'2497'")) {

    override fun details(row: JsonNode, powerMw: Double) =
        WindDetails(row.number("NabenhoeheWindenergieanlage"), row.number("RotordurchmesserWindenergieanlage"))

    /** Name of the wind park. If the operator is a private person, it could be their name */
    override fun group(row: JsonNode) =
        row.text("WindparkName")?.replace(Regex("\\s+"), " ")?.takeIf { row.text("AnlagenbetreiberPersonenArt") == ORGANISATION }

    private companion object {
        const val ORGANISATION = "517"
    }
}

/** There are almost 7 million, so the small ones are already left out in the query */
class MastrSolarParks(downloads: Downloads, baseUrl: String = MASTR.url, pause: Duration = PAUSE) :
    MastrRegister<SolarDetails>(
        downloads, baseUrl, pause,
        listOf(OPEN_LAND to 99, ROOF to 999).map { (kind, kw) ->
            "Energieträger~eq~'2495'~and~$POWER_KW~gt~'$kw'~and~Art der Solaranlage~eq~'$kind'"
        },
    ) {

    override fun details(row: JsonNode, powerMw: Double): SolarDetails? {
        val kind = when (row.text("ArtDerSolaranlageId")) {
            OPEN_LAND -> SolarKind.OPEN_LAND
            ROOF -> SolarKind.ROOF
            else -> return null
        }
        return SolarDetails(kind, areaHa = row.number("InAnspruchgenommeneFlaeche"))
    }

    override fun group(row: JsonNode) = row.text("LokationMastrNr")

    private companion object {
        const val OPEN_LAND = "852"
        const val ROOF = "853"
    }
}

class MastrBatteryStorages(downloads: Downloads, baseUrl: String = MASTR.url, pause: Duration = PAUSE) :
    MastrRegister<StorageDetails>(downloads, baseUrl, pause, listOf("Energieträger~eq~'2496'~and~$POWER_KW~gt~'999'")) {

    override fun details(row: JsonNode, powerMw: Double): StorageDetails? {
        if (row.text("Stromspeichertechnologie") != BATTERY) return null // e.g. pumped hydro
        // Some enter MWh instead of kWh. Then the battery would be empty within seconds
        val capacityMwh = row.number("NutzbareSpeicherkapazitaet")?.div(1000)?.takeIf { it >= powerMw * MIN_HOURS }
        return StorageDetails(capacityMwh)
    }

    override fun group(row: JsonNode) = row.text("LokationMastrNr")

    private companion object {
        const val BATTERY = "524"
        const val MIN_HOURS = 0.1
    }
}
