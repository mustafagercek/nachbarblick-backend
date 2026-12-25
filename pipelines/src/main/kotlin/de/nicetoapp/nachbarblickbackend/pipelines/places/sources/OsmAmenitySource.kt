package de.nicetoapp.nachbarblickbackend.pipelines.places.sources

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.GeoPoint
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.domain.model.StateKey
import de.nicetoapp.nachbarblickbackend.pipelines.places.Amenity
import de.nicetoapp.nachbarblickbackend.pipelines.places.AmenitySource
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Downloads
import de.nicetoapp.nachbarblickbackend.pipelines.shared.RawExtract
import de.nicetoapp.nachbarblickbackend.pipelines.shared.RawRecord
import java.nio.file.Files
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively

val OSM = Source(
    id = "osm",
    name = "OpenStreetMap",
    url = "https://www.openstreetmap.org/copyright",
    license = "ODbL-1.0",
    attribution = "© OpenStreetMap-Mitwirkende, ODbL",
)

/** One file per region. Baden-Württemberg has ~660 MB, all of Germany ~4.9 GB */
enum class OsmRegion(internal val path: String, internal val state: StateKey?) {
    BADEN_WUERTTEMBERG("europe/germany/baden-wuerttemberg", StateKey("08")),
    GERMANY("europe/germany", null),
}

/**
 * Downloads OpenStreetMap from Geofabrik, which publishes a new file every day.
 *
 * Volunteers maintain OpenStreetMap, so the data has gaps:
 *
 * - **Closed places** stay until somebody notices, **new ones** can be missing. Restaurants, small shops and
 *   doctors change most often. "None found" does not mean that there is none.
 * - **Schools and doctors** often lack their type or specialty, see [schoolDetails] and [doctorDetails].
 * - **Duplicates** are possible: a shop drawn once as a point and once as a building. For schools and some others
 *   a refining step merges them, see MergeNested.
 * - **Large areas** like parks are only a point inside. The distance to their edge can be much shorter.
 */
class OsmAmenitySource(
    private val downloads: Downloads,
    private val region: OsmRegion,
    private val baseUrl: String = "https://download.geofabrik.de/",
) : AmenitySource {
    override val source = OSM
    override val table = "raw.osm_places"
    override val kinds = OSM_AMENITY_KINDS.map { it.kind }.toSet()
    override val state = region.state

    @OptIn(ExperimentalPathApi::class)
    override fun fetch(): RawExtract {
        val folder = Files.createTempDirectory("nachbarblick-osm")
        try {
            val file = downloads.verified("$baseUrl${region.path}-latest.osm.pbf", folder.resolve("region.osm.pbf"))
            val keys = OSM_AMENITY_KINDS.flatMap { it.tags.toList() }.map { it.first }.toSet()
            val found = OsmFile(file).read(keys) { tags -> OSM_AMENITY_KINDS.any { it.matches(tags) } }
            val records = found.places.map { RawRecord(it.id, withoutPersonalData(it.tags), GeoPoint(it.lat, it.lon), it.area, it.lastEdited) }
            return RawExtract(found.dataDate, records, found.withoutPosition)
        } finally {
            folder.deleteRecursively()
        }
    }

    override fun interpret(records: List<RawRecord>): List<Amenity> =
        OSM_AMENITY_KINDS.flatMap { kind -> records.filter { it.location != null && kind.matches(it.values) }.map { toAmenity(it, kind) } }

    private fun toAmenity(place: RawRecord, osm: OsmAmenityKind) = Amenity(
        externalId = place.externalId,
        kind = osm.kind,
        name = if (osm.kind.personalNames) null else place.values["name"] ?: place.values["brand"],
        address = address(place.values),
        location = place.location!!,
        lastEdited = place.lastEdited,
        details = osm.details(place.values),
        area = place.area,
        website = if (osm.kind.personalNames) null else website(place.values),
    )
}

/**
 * Nobody's phone number or email, and no operator except for schools, where it says whether they are private.
 * If the name is usually the name of a person, only the tags in [IMPERSONAL] stay. What a doctor's name says about the specialty
 * is lost with it, so that goes into a tag of our own.
 */
internal fun withoutPersonalData(tags: Map<String, String>): Map<String, String> {
    val kinds = OSM_AMENITY_KINDS.filter { it.matches(tags) }.map { it.kind }
    if (kinds.isNotEmpty() && kinds.all { it.personalNames }) {
        val specialties = if (AmenityKind.DOCTOR in kinds) doctorDetails(tags).specialties.joinToString(";") { it.name.lowercase() } else ""
        return tags.filterKeys { it in IMPERSONAL } + if (specialties.isEmpty()) emptyMap() else mapOf(OUR_SPECIALTIES to specialties)
    }
    return tags.filterKeys { key -> !PERSONAL.containsMatchIn(key) && (AmenityKind.SCHOOL in kinds || !key.startsWith("operator")) }
}

/** Not a tag of OpenStreetMap */
internal const val OUR_SPECIALTIES = "nachbarblick:specialties"

private val PERSONAL = Regex("phone|fax|mail|mobile|person|owner|^note|^fixme|^contact:(?!street|housenumber|place|postcode|city|website)", RegexOption.IGNORE_CASE)

private val IMPERSONAL = OSM_AMENITY_KINDS.flatMap { it.tags.toList() }.map { it.first }.toSet() + setOf(
    "access", "disused", "abandoned", "sport", "recycling_type", "social_facility:for", "healthcare:speciality", "opening_hours", "wheelchair",
) + listOf("addr", "contact").flatMap { group -> listOf("street", "housenumber", "place", "postcode", "city").map { "$group:$it" } }

/** Small villages have no street names: "Hinterhof 3" */
internal fun address(tags: Map<String, String>): String? = listOf("addr", "contact").firstNotNullOfOrNull { group ->
    val number = tags["$group:housenumber"]
    (tags["$group:street"] ?: tags["$group:place"]?.takeIf { number != null })?.let { listOfNotNull(it, number).joinToString(" ") }
}

/** Only the first one, always with http(s). Null if there is none or it is no web address */
internal fun website(tags: Map<String, String>): String? = listOf("website", "contact:website", "url").firstNotNullOfOrNull { key ->
    val text = tags[key].orEmpty().substringBefore(';').trim()
    (if ("://" in text) text else "https://$text").takeIf { WEB_ADDRESS.matches(it) }
}

private val WEB_ADDRESS = Regex("""https?://[^\s/]+\.[^\s/]+(/\S*)?""", RegexOption.IGNORE_CASE)
