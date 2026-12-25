package de.nicetoapp.nachbarblickbackend.pipelines.schools.sources

import de.nicetoapp.nachbarblickbackend.domain.model.GeoPoint
import de.nicetoapp.nachbarblickbackend.domain.model.SchoolType
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.pipelines.schools.steps.schoolTypesIn
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Downloads
import de.nicetoapp.nachbarblickbackend.pipelines.shared.RawExtract
import de.nicetoapp.nachbarblickbackend.pipelines.shared.RawRecord
import de.nicetoapp.nachbarblickbackend.pipelines.shared.RawSource
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.io.IOException
import java.nio.file.Files
import java.time.Instant
import java.time.ZoneId

val KULTUS_SCHOOLS = Source(
    id = "kultus-bw-schools",
    name = "Bildungseinrichtungen in Baden-Württemberg (INSPIRE)",
    url = "https://gis.kultus-bw.de/geoserver/us-govserv/ows",
    license = "Not clear: no conditions for the use, but copyright. Ask the Kultusministerium before publishing",
    attribution = "Ministerium für Kultus, Jugend und Sport Baden-Württemberg",
)

/**
 * All schools of Baden-Württemberg from the geo service of the ministry, public and private.
 *
 * - **Terms not clear**, see [KULTUS_SCHOOLS].
 * - Telephone and fax are left out, we do not need them.
 * - It does not say whether a school is private.
 */
class KultusSchoolSource(private val downloads: Downloads, private val url: String = KULTUS_SCHOOLS.url) : RawSource {
    override val source = KULTUS_SCHOOLS
    override val table = "raw.kultus_schools"

    override fun fetch(): RawExtract {
        val file = Files.createTempFile("schools", ".json")
        try {
            downloads.toFile("$url?$QUERY", file)
            val answer = JsonMapper().readTree(file.toFile())
            val schools = answer.path("features").toList()
            if (schools.isEmpty() || schools.size < answer.path("numberMatched").asInt(0)) throw IOException("Only ${schools.size} schools from $url")
            val records = schools.map(::toRecord)
            val date = schools.mapNotNull { it.path("properties").path("beginLifespanVersion").text() }.maxOrNull()
                ?.let { Instant.parse(it).atZone(ZoneId.of("Europe/Berlin")).toLocalDate() }
            return RawExtract(date, records, withoutPosition = records.count { it.location == null })
        } finally {
            Files.deleteIfExists(file)
        }
    }

    /** The answer is deeply nested, so the values get the name of the element they are in */
    private fun toRecord(school: JsonNode): RawRecord {
        val properties = school.path("properties")
        val contact = properties.path("pointOfContact").path("Contact")
        val address = contact.path("address").path("AddressRepresentation")
        val values = mapOf(
            "locatorName" to address.path("locatorName").path("spelling").path("text").text(),
            "serviceType" to properties.path("serviceType").path("@href").text()?.substringAfterLast('/'),
            "thoroughfare" to address.path("thoroughfare").path("GeographicalName").path("spelling").path("text").text(),
            "locatorDesignator" to address.path("locatorDesignator").text(),
            "postCode" to address.path("postCode").text(),
            "postName" to address.path("postName").path("GeographicalName").path("spelling").path("text").text(),
            "website" to contact.path("website").text(),
        )
        val position = properties.path("serviceLocation").path("serviceLocationByGeometry").path("coordinates")
        val location = if (position.size() == 2) GeoPoint(lat = position[1].asDouble(), lon = position[0].asDouble()) else null
        return RawRecord(school.path("id").asString(), values.mapNotNull { (name, value) -> value?.let { name to it } }.toMap(), location)
    }

    /** Null if it is empty or no text, e.g. a reason why it is missing */
    private fun JsonNode.text(): String? = if (isString) asString().replace(SPACES, " ").trim().ifEmpty { null } else null

    private companion object {
        val SPACES = Regex("""\s+""")
        const val QUERY = "service=WFS&version=2.0.0&request=GetFeature&typeNames=us-govserv%3AGovernmentalService&outputFormat=application%2Fjson&srsName=EPSG%3A4326"
    }
}

/** A school as the ministry knows it. [types]: empty if neither its name nor its category says it */
class OfficialSchool(val name: String, val types: Set<SchoolType>, val location: GeoPoint)

/** Without authorities, kindergartens and entries without a location */
internal fun officialSchools(records: List<RawRecord>): List<OfficialSchool> = records.mapNotNull { record ->
    val name = record.values["locatorName"] ?: return@mapNotNull null
    val category = record.values["serviceType"]
    if (category == "administrationForEducation" || name.contains("kindergarten", ignoreCase = true)) return@mapNotNull null
    // The other categories are too rough, e.g. education for both vocational and special needs
    val types = schoolTypesIn(name).ifEmpty { if (category == "primaryEducation") setOf(SchoolType.PRIMARY) else emptySet() }
    record.location?.let { OfficialSchool(name, types, it) }
}
