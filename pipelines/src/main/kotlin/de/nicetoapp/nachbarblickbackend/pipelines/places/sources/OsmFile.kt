package de.nicetoapp.nachbarblickbackend.pipelines.places.sources

import crosby.binary.BinaryParser
import crosby.binary.Osmformat
import crosby.binary.file.BlockInputStream
import crosby.binary.file.FileBlockPosition
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Shape
import de.nicetoapp.nachbarblickbackend.pipelines.shared.importLog
import org.locationtech.jts.geom.Coordinate
import org.locationtech.jts.geom.GeometryFactory
import org.locationtech.jts.geom.Polygon
import org.locationtech.jts.io.WKBWriter
import org.locationtech.jts.operation.polygonize.Polygonizer
import java.io.FilterInputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.BitSet

/** [area]: its outline, null for a point */
internal class OsmPlace(
    val id: String, val tags: Map<String, String>, val lon: Double, val lat: Double, val lastEdited: LocalDate?,
    val area: Shape? = null,
)

internal class OsmPlaces(val dataDate: LocalDate?, val places: List<OsmPlace>, val withoutPosition: Int)

/**
 * Reads places from an OpenStreetMap file (PBF). They are drawn as
 * - node: a point, has coordinates
 * - way: an outline, only lists the ids of its nodes
 * - relation: several outlines, only lists the ids of its ways
 *
 * That is why the file is read up to three times: places, then missing outlines, then the coordinates.
 */
internal class OsmFile(private val file: Path) {

    /** Only places with one of the tag [keys] that are [wanted] */
    fun read(keys: Set<String>, wanted: (Map<String, String>) -> Boolean): OsmPlaces {
        importLog.info("  searching the file for places")
        val found = FindPlaces(keys, wanted).also(::run)
        val outlines = FindOutlines(found.relations.flatMap { it.ways }.toSet(), found.wayBlocks)
            .also { if (found.relations.isNotEmpty()) run(it) }.nodesOfWay
        val nodeIds = (found.ways.asSequence().map { it.nodes } + outlines.values.asSequence()).flatMap { it.asSequence() }
            .toList().toLongArray().distinctSorted()
        importLog.info("  found {} places, reading the coordinates of {} outlines", found.nodes.size + found.ways.size + found.relations.size,
            found.ways.size + found.relations.size)
        val coordinates = FindCoordinates(nodeIds, found.nodeBlocks).also { if (nodeIds.isNotEmpty()) run(it) }

        val areas = found.ways.map { it.place to listOf(it.nodes) } +
            found.relations.map { it.place to it.ways.mapNotNull(outlines::get) }
        val located = areas.mapNotNull { (place, lines) ->
            locate(lines.map { line -> line.asSequence().mapNotNull(coordinates::get).toList() })
                ?.let { (point, area) -> OsmPlace(place.id, place.tags, point.x, point.y, place.lastEdited, area) }
        }
        return OsmPlaces(found.dataDate, found.nodes + located, areas.size - located.size)
    }

    private fun run(pass: Pass) = BlockInputStream(ReliableSkip(Files.newInputStream(file).buffered(1 shl 20)), pass).use { it.process() }

    /** The library relies on skip() to skip everything it asked for, but Java may skip less */
    private class ReliableSkip(input: InputStream) : FilterInputStream(input) {
        override fun skip(n: Long): Long {
            `in`.skipNBytes(n)
            return n
        }
    }

    /** A point inside the largest area. If the lines do not form an area: the middle of the lines */
    private fun locate(lines: List<List<Coordinate>>): Pair<Coordinate, Shape?>? {
        val usable = lines.filter { it.size >= 2 }.map { GEOMETRY.createLineString(it.toTypedArray()) }
        if (usable.isEmpty()) return lines.firstOrNull { it.isNotEmpty() }?.first()?.let { it to null }
        val polygons = Polygonizer().apply { usable.forEach(::add) }.polygons.filterIsInstance<Polygon>()
        val point = polygons.maxByOrNull { it.area }?.interiorPoint
            ?: GEOMETRY.createMultiLineString(usable.toTypedArray()).centroid
        // norm: the parts come in random order, and every import would look like a change
        val area = if (polygons.isEmpty()) null else Shape(WKBWriter().write(GEOMETRY.createMultiPolygon(polygons.toTypedArray()).norm()), 4326)
        return point.coordinate to area
    }

    private fun LongArray.distinctSorted(): LongArray {
        sort()
        return filterIndexed { i, id -> i == 0 || this[i - 1] != id }.toLongArray()
    }

    private class Place(val id: String, val tags: Map<String, String>, val lastEdited: LocalDate?)
    private class Way(val place: Place, val nodes: LongArray)
    private class Relation(val place: Place, val ways: List<Long>)

    /** Reads only [blocks], null = all. Skipping saves most of the time */
    private abstract class Pass(private val blocks: BitSet? = null) : BinaryParser() {
        protected var block = -1

        override fun skipBlock(position: FileBlockPosition): Boolean {
            block++
            return (blocks != null && !blocks[block]) || super.skipBlock(position)
        }

        override fun parse(header: Osmformat.HeaderBlock) {}
        override fun parseNodes(nodes: List<Osmformat.Node>) {}
        override fun parseDense(nodes: Osmformat.DenseNodes) {}
        override fun parseWays(ways: List<Osmformat.Way>) {}
        override fun parseRelations(relations: List<Osmformat.Relation>) {}
        override fun complete() {}
    }

    private class FindPlaces(private val keys: Set<String>, private val wanted: (Map<String, String>) -> Boolean) : Pass() {
        var dataDate: LocalDate? = null
        val nodes = mutableListOf<OsmPlace>()
        val ways = mutableListOf<Way>()
        val relations = mutableListOf<Relation>()
        val nodeBlocks = BitSet()
        val wayBlocks = BitSet()

        override fun parse(header: Osmformat.HeaderBlock) {
            if (header.hasOsmosisReplicationTimestamp()) dataDate = date(header.osmosisReplicationTimestamp * 1000)
        }

        override fun parseNodes(nodes: List<Osmformat.Node>) {
            if (nodes.isNotEmpty()) nodeBlocks.set(block)
            for (node in nodes) {
                val tags = tags(node.keysList, node.valsList) ?: continue
                this.nodes += OsmPlace("n${node.id}", tags, parseLon(node.lon), parseLat(node.lat), date(node.hasInfo(), node.info))
            }
        }

        /** Nodes are stored in columns. Each value is the difference to the one before */
        override fun parseDense(nodes: Osmformat.DenseNodes) {
            if (nodes.idCount == 0) return
            nodeBlocks.set(block)
            val hasDates = nodes.hasDenseinfo() && nodes.denseinfo.timestampCount == nodes.idCount
            var id = 0L
            var lat = 0L
            var lon = 0L
            var time = 0L
            var at = 0 // keys and values of all nodes in one list, 0 = next node
            for (i in 0 until nodes.idCount) {
                id += nodes.getId(i)
                lat += nodes.getLat(i)
                lon += nodes.getLon(i)
                if (hasDates) time += nodes.denseinfo.getTimestamp(i)
                val start = at
                while (at < nodes.keysValsCount && nodes.getKeysVals(at) != 0) at += 2
                if (at > start) {
                    val pairs = nodes.keysValsList.subList(start, at)
                    val tags = tags(pairs.filterIndexed { n, _ -> n % 2 == 0 }, pairs.filterIndexed { n, _ -> n % 2 == 1 })
                    if (tags != null) {
                        this.nodes += OsmPlace("n$id", tags, parseLon(lon), parseLat(lat), if (hasDates) date(time * date_granularity) else null)
                    }
                }
                at++
            }
        }

        override fun parseWays(ways: List<Osmformat.Way>) {
            if (ways.isNotEmpty()) wayBlocks.set(block)
            for (way in ways) {
                val tags = tags(way.keysList, way.valsList) ?: continue
                this.ways += Way(Place("w${way.id}", tags, date(way.hasInfo(), way.info)), way.nodeIds())
            }
        }

        override fun parseRelations(relations: List<Osmformat.Relation>) {
            for (relation in relations) {
                val tags = tags(relation.keysList, relation.valsList) ?: continue
                var member = 0L
                val outer = (0 until relation.memidsCount).mapNotNull { i ->
                    member += relation.getMemids(i)
                    val isHole = getStringById(relation.getRolesSid(i)) == "inner"
                    member.takeIf { relation.getTypes(i) == Osmformat.Relation.MemberType.WAY && !isHole }
                }
                this.relations += Relation(Place("r${relation.id}", tags, date(relation.hasInfo(), relation.info)), outer)
            }
        }

        private fun tags(keyIds: List<Int>, valueIds: List<Int>): Map<String, String>? {
            if (keyIds.none { getStringById(it) in keys }) return null
            return keyIds.indices.associate { getStringById(keyIds[it]) to getStringById(valueIds[it]) }.takeIf(wanted)
        }

        private fun date(exists: Boolean, info: Osmformat.Info) =
            if (exists && info.hasTimestamp()) date(info.timestamp * date_granularity) else null

        private fun date(millis: Long) = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
    }

    private class FindOutlines(private val wanted: Set<Long>, blocks: BitSet) : Pass(blocks) {
        val nodesOfWay = HashMap<Long, LongArray>()

        override fun parseWays(ways: List<Osmformat.Way>) {
            for (way in ways) if (way.id in wanted) nodesOfWay[way.id] = way.nodeIds()
        }
    }

    /** Arrays instead of a map: for all of Germany these are many millions */
    private class FindCoordinates(private val ids: LongArray, blocks: BitSet) : Pass(blocks) {
        private val lons = DoubleArray(ids.size) { Double.NaN }
        private val lats = DoubleArray(ids.size)

        fun get(id: Long): Coordinate? {
            val i = ids.binarySearch(id)
            return if (i < 0 || lons[i].isNaN()) null else Coordinate(lons[i], lats[i])
        }

        override fun parseNodes(nodes: List<Osmformat.Node>) = nodes.forEach { put(it.id, it.lon, it.lat) }

        override fun parseDense(nodes: Osmformat.DenseNodes) {
            var id = 0L
            var lat = 0L
            var lon = 0L
            for (i in 0 until nodes.idCount) {
                id += nodes.getId(i)
                lat += nodes.getLat(i)
                lon += nodes.getLon(i)
                put(id, lon, lat)
            }
        }

        private fun put(id: Long, lon: Long, lat: Long) {
            val i = ids.binarySearch(id)
            if (i < 0) return
            lons[i] = parseLon(lon)
            lats[i] = parseLat(lat)
        }
    }

    private companion object {
        val GEOMETRY = GeometryFactory()

        fun Osmformat.Way.nodeIds(): LongArray {
            var id = 0L
            return LongArray(refsCount) { id += getRefs(it); id }
        }
    }
}
