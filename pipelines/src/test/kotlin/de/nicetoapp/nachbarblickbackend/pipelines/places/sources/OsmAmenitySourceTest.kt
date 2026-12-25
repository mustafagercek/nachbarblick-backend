package de.nicetoapp.nachbarblickbackend.pipelines.places.sources

import com.google.protobuf.ByteString
import com.sun.net.httpserver.HttpServer
import crosby.binary.Fileformat
import crosby.binary.Osmformat
import crosby.binary.Osmformat.Relation.MemberType
import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Downloads
import de.nicetoapp.nachbarblickbackend.pipelines.shared.fetchAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.time.LocalDate
import java.util.HexFormat

class OsmAmenitySourceTest {
    private val files = mutableMapOf<String, ByteArray>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange ->
            val path = exchange.requestURI.path
            if (path.startsWith("/start/")) { // Geofabrik redirects too
                exchange.responseHeaders.add("Location", path.removePrefix("/start"))
                exchange.sendResponseHeaders(302, -1)
            } else {
                val body = files.getValue(path)
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            exchange.close()
        }
        start()
    }

    @AfterEach
    fun stop() = server.stop(0)

    private fun serve(file: ByteArray, md5: String = HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(file))) {
        files["/europe/germany/baden-wuerttemberg-latest.osm.pbf"] = file
        files["/europe/germany/baden-wuerttemberg-latest.osm.pbf.md5"] = "$md5  x.osm.pbf\n".toByteArray()
    }

    private fun fetch() = OsmAmenitySource(Downloads(), OsmRegion.BADEN_WUERTTEMBERG, "http://127.0.0.1:${server.address.port}/start/").fetchAll()

    // ---- Writes a small OpenStreetMap file

    private class Node(val id: Long, val lon: Double, val lat: Double, val tags: Map<String, String> = emptyMap())

    private val out = ByteArrayOutputStream()
    private val strings = mutableListOf("")
    private val seconds = LocalDate.of(2024, 5, 1).toEpochDay() * 86_400

    private fun string(text: String) = strings.indexOf(text).takeIf { it >= 0 } ?: strings.size.also { strings += text }

    private fun blob(type: String, content: ByteString) {
        val blob = Fileformat.Blob.newBuilder().setRaw(content).build().toByteArray()
        val header = Fileformat.BlobHeader.newBuilder().setType(type).setDatasize(blob.size).build().toByteArray()
        DataOutputStream(out).run { writeInt(header.size); write(header); write(blob) }
    }

    private fun block(fill: Osmformat.PrimitiveGroup.Builder.() -> Unit) {
        strings.subList(1, strings.size).clear()
        val group = Osmformat.PrimitiveGroup.newBuilder().apply(fill)
        val table = Osmformat.StringTable.newBuilder().addAllS(strings.map(ByteString::copyFromUtf8))
        blob("OSMData", Osmformat.PrimitiveBlock.newBuilder().setStringtable(table).addPrimitivegroup(group).build().toByteString())
    }

    private fun nodes(vararg nodes: Node) = block {
        val dense = Osmformat.DenseNodes.newBuilder()
        val info = Osmformat.DenseInfo.newBuilder()
        var last = Triple(0L, 0L, 0L)
        nodes.forEachIndexed { i, node ->
            val now = Triple(node.id, Math.round(node.lat * 1e7), Math.round(node.lon * 1e7))
            dense.addId(now.first - last.first).addLat(now.second - last.second).addLon(now.third - last.third)
            info.addVersion(1).addTimestamp(if (i == 0) seconds else 0)
            node.tags.forEach { (key, value) -> dense.addKeysVals(string(key)).addKeysVals(string(value)) }
            dense.addKeysVals(0)
            last = now
        }
        setDense(dense.setDenseinfo(info))
    }

    private fun Osmformat.PrimitiveGroup.Builder.way(id: Long, nodes: List<Long>, vararg tags: Pair<String, String>) {
        val way = Osmformat.Way.newBuilder().setId(id).setInfo(Osmformat.Info.newBuilder().setTimestamp(seconds))
        nodes.forEachIndexed { i, node -> way.addRefs(node - if (i == 0) 0 else nodes[i - 1]) }
        tags.forEach { (key, value) -> way.addKeys(string(key)).addVals(string(value)) }
        addWays(way)
    }

    private fun file(): ByteArray {
        val header = Osmformat.HeaderBlock.newBuilder().setOsmosisReplicationTimestamp(LocalDate.of(2026, 12, 22).toEpochDay() * 86_400)
        blob("OSMHeader", header.build().toByteString())
        nodes(
            Node(1, 10.0, 48.0, mapOf("shop" to "bakery", "amenity" to "cafe", "name" to "Löwen", "addr:street" to "Weg", "addr:housenumber" to "1a")),
            Node(2, 10.1, 48.1, mapOf("amenity" to "doctors", "name" to "Dr. Erika Beispiel")),
            // Larger than the read buffer, so that skipping this block is tested as well
            Node(3, 10.2, 48.2, mapOf("amenity" to "bench", "note" to "x".repeat(3_000_000))),
            Node(4, 10.2, 48.2, mapOf("shop" to "bakery", "disused" to "yes")),
            // A square and, further away, a smaller one
            Node(11, 11.0, 49.0), Node(12, 11.2, 49.0), Node(13, 11.2, 49.2), Node(14, 11.0, 49.2),
            Node(21, 12.0, 49.0), Node(22, 12.1, 49.0), Node(23, 12.1, 49.1),
        )
        block {
            way(1, listOf(11, 12, 13, 14, 11), "leisure" to "playground")
            way(2, listOf(11, 12, 13, 14, 11), "leisure" to "playground", "access" to "private")
            way(3, listOf(11, 12, 13))
            way(4, listOf(13, 14, 11))
            way(5, listOf(21, 22, 23, 21))
            way(6, listOf(98, 99), "amenity" to "library")
        }
        block {
            val relation = Osmformat.Relation.newBuilder().setId(7)
            mapOf("type" to "multipolygon", "amenity" to "school", "name" to "Schule").forEach { (key, value) -> relation.addKeys(string(key)).addVals(string(value)) }
            // The outline of the large square consists of two ways
            for ((step, role) in listOf(3L to "outer", 1L to "outer", 1L to "outer")) relation.addMemids(step).addTypes(MemberType.WAY).addRolesSid(string(role))
            addRelations(relation)
        }
        return out.toByteArray()
    }

    @Test
    fun `reads points, outlines and groups of outlines`() {
        serve(file())
        val extract = fetch()
        assertEquals(LocalDate.of(2026, 12, 22), extract.dataDate)
        assertEquals(1, extract.withoutPosition)
        val amenities = extract.amenities.sortedBy { it.externalId + it.kind }
        assertEquals(
            listOf("n1 bakery", "n1 cafe", "n2 doctor", "r7 school", "w1 playground"),
            amenities.map { "${it.externalId} ${it.kind.name.lowercase()}" },
        )
        val (bakery, _, doctor, school, playground) = amenities
        assertEquals(listOf("Löwen", "Weg 1a"), listOf(bakery.name, bakery.address))
        assertEquals(listOf(48.0, 10.0), listOf(bakery.location.lat, bakery.location.lon))
        assertEquals(LocalDate.of(2024, 5, 1), bakery.lastEdited)
        assertEquals(LocalDate.of(2024, 5, 1), playground.lastEdited)
        assertNull(doctor.name)
        // The name of a doctor is not even in the raw data
        assertEquals(mapOf("amenity" to "doctors"), extract.records.single { it.externalId == "n2" }.values)
        for (area in listOf(playground, school)) {
            assertEquals(listOf(49.1, 11.1), listOf(area.location.lat, area.location.lon).map { Math.round(it * 1e6) / 1e6 })
        }
    }

    @Test
    fun `keeps personal data out of the raw tables`() {
        val address = mapOf("addr:street" to "Weg", "healthcare:speciality" to "unknown")
        val doctor = mapOf("amenity" to "doctors", "name" to "Kinderarztpraxis Dr. Beispiel", "phone" to "1", "website" to "x.de", "operator" to "Erika Beispiel") + address
        val kept = withoutPersonalData(doctor)
        assertEquals(mapOf("amenity" to "doctors", OUR_SPECIALTIES to "paediatrics") + address, kept)
        assertEquals(doctorDetails(doctor), doctorDetails(kept))
        val shop = mapOf("shop" to "bakery", "name" to "Löwen", "contact:website" to "x.de")
        assertEquals(shop, withoutPersonalData(shop + mapOf("contact:phone" to "1", "email" to "a@b.de", "operator" to "Erika Beispiel", "note" to "Erika")))
        val school = mapOf("amenity" to "school", "operator" to "Stadt Aalen", "operator:type" to "public")
        assertEquals(school, withoutPersonalData(school))
    }

    @Test
    fun `refuses a damaged download`() {
        serve(file(), md5 = "0".repeat(32))
        assertThrows<IOException> { fetch() }
    }

    @Test
    fun `every kind has exactly one line, except those from official registers`() {
        val official = setOf(AmenityKind.CHARGING_STATION, AmenityKind.HOSPITAL)
        assertEquals(AmenityKind.entries.toSet() - official, OSM_AMENITY_KINDS.map { it.kind }.toSet())
        assertEquals(OSM_AMENITY_KINDS.size, OSM_AMENITY_KINDS.map { it.kind }.toSet().size)
    }

    @Test
    fun `keeps the useful places apart from similar ones`() {
        fun kinds(vararg tags: Pair<String, String>) = OSM_AMENITY_KINDS.filter { it.matches(mapOf(*tags)) }.map { it.kind }
        assertEquals(listOf(AmenityKind.SWIMMING_POOL), kinds("leisure" to "sports_centre", "sport" to "swimming", "access" to "customers"))
        assertEquals(listOf(AmenityKind.SWIMMING_POOL), kinds("leisure" to "water_park"))
        assertEquals(emptyList<AmenityKind>(), kinds("leisure" to "swimming_pool", "name" to "Kinderbecken"))
        assertEquals(listOf(AmenityKind.SPORTS_FACILITY), kinds("leisure" to "sports_centre", "sport" to "tennis"))
        assertEquals(emptyList<AmenityKind>(), kinds("leisure" to "pitch", "sport" to "soccer"))
        assertEquals(emptyList<AmenityKind>(), kinds("leisure" to "sports_hall", "access" to "private"))
        assertEquals(listOf(AmenityKind.SENIOR_HOME), kinds("amenity" to "social_facility", "social_facility" to "group_home", "social_facility:for" to "senior"))
        assertEquals(emptyList<AmenityKind>(), kinds("amenity" to "social_facility", "social_facility" to "group_home", "social_facility:for" to "refugee"))
        assertEquals(listOf(AmenityKind.BANK, AmenityKind.ATM), kinds("amenity" to "bank", "atm" to "yes"))
        assertEquals(listOf(AmenityKind.RECYCLING_CENTRE), kinds("amenity" to "recycling", "recycling_type" to "centre"))
        assertEquals(emptyList<AmenityKind>(), kinds("amenity" to "recycling", "recycling_type" to "container"))
    }
}
