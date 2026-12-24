package de.nicetoapp.nachbarblickbackend.adapters.sources

import de.nicetoapp.nachbarblickbackend.adapters.util.Downloads
import de.nicetoapp.nachbarblickbackend.domain.model.Amenity
import de.nicetoapp.nachbarblickbackend.domain.model.AmenityExtract
import de.nicetoapp.nachbarblickbackend.domain.model.GeoPoint
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.domain.model.StateKey
import de.nicetoapp.nachbarblickbackend.domain.ports.AmenitySource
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

    @OptIn(ExperimentalPathApi::class)
    override fun fetch(): AmenityExtract {
        val folder = Files.createTempDirectory("nachbarblick-osm")
        try {
            val file = downloads.verified("$baseUrl${region.path}-latest.osm.pbf", folder.resolve("region.osm.pbf"))
            val keys = OSM_AMENITY_KINDS.flatMap { it.tags.toList() }.map { it.first }.toSet()
            val found = OsmFile(file).read(keys) { tags -> OSM_AMENITY_KINDS.any { it.matches(tags) } }
            val amenities = OSM_AMENITY_KINDS.flatMap { kind -> found.places.filter { kind.matches(it.tags) }.map { toAmenity(it, kind) } }
            return AmenityExtract(found.dataDate, region.state, amenities, found.withoutPosition)
        } finally {
            folder.deleteRecursively()
        }
    }

    private fun toAmenity(place: OsmPlace, osm: OsmAmenityKind) = Amenity(
        externalId = place.id,
        kind = osm.kind,
        name = if (osm.kind.personalNames) null else place.tags["name"] ?: place.tags["brand"],
        address = address(place.tags),
        location = GeoPoint(place.lat, place.lon),
        lastEdited = place.lastEdited,
        details = osm.details(place.tags),
        area = place.area,
        website = if (osm.kind.personalNames) null else website(place.tags),
    )
}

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
