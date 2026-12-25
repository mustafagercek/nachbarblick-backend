package de.nicetoapp.nachbarblickbackend.domain.ports

import de.nicetoapp.nachbarblickbackend.domain.model.Amenity
import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.Areas
import de.nicetoapp.nachbarblickbackend.domain.model.DistrictKey
import de.nicetoapp.nachbarblickbackend.domain.model.DistrictStatus
import de.nicetoapp.nachbarblickbackend.domain.model.EnergyProject
import de.nicetoapp.nachbarblickbackend.domain.model.GeoPoint
import de.nicetoapp.nachbarblickbackend.domain.model.ImportResult
import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityKey
import de.nicetoapp.nachbarblickbackend.domain.model.PopulationCount
import de.nicetoapp.nachbarblickbackend.domain.model.PopulationYear
import de.nicetoapp.nachbarblickbackend.domain.model.RawExtract
import de.nicetoapp.nachbarblickbackend.domain.model.RawRecord
import de.nicetoapp.nachbarblickbackend.domain.model.RegisterExtract
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.domain.model.StateKey

/** One data set: brings it into the schema raw, or makes a finished table from there. Knows nothing about when it runs */
interface Importer {
    val name: String
    val source: Source

    /** False if other data refers to this data, so that it cannot simply be deleted. Then fresh changes nothing */
    val canStartFresh: Boolean get() = true

    /** [fresh]: delete our data of this kind first. If the import fails, the old data stays */
    fun run(fresh: Boolean = false): ImportResult
}

/** Where areas come from. Not a download, they are made from the schema raw. The same for population and power plants */
fun interface AreaSource {
    fun fetch(): Areas
}

interface AreaStore {
    fun countMunicipalities(): Int

    /** All or nothing. [initialStatus] is only used for districts we do not have yet */
    fun save(areas: Areas, source: Source, initialStatus: (DistrictKey) -> DistrictStatus): ImportResult
}

fun interface PopulationSource {
    fun fetch(): List<PopulationYear>
}

interface PopulationStore {
    fun municipalityKeys(): Set<MunicipalityKey>

    /** All or nothing */
    fun save(counts: List<PopulationCount>, source: Source, fresh: Boolean = false): ImportResult
}

/** Official register of power plants, for one kind of plant */
fun interface EnergyRegister<D> {
    /** All of Germany */
    fun fetch(): RegisterExtract<D>
}

/** Projects of one type */
interface EnergyProjectStore<D> {
    /** Without those that are gone from the source */
    fun count(): Int

    /** All or nothing. Afterwards all municipalities count as "we have data" */
    fun save(projects: List<EnergyProject<D>>, source: Source, fresh: Boolean = false): ImportResult
}

/**
 * Downloads the entries of a source for one table in the schema raw. What they mean is decided later, so that a better
 * interpretation needs no new download.
 */
interface RawSource {
    val source: Source

    /** With the schema, named source_content: raw.osm_places */
    val table: String

    fun fetch(): RawExtract
}

/** A source of places: [interpret] makes them from its entries */
interface AmenitySource : RawSource {
    /** Which kinds [interpret] can return */
    val kinds: Set<AmenityKind>

    /** The only state in it, null = all of Germany */
    val state: StateKey?

    /** Only entries with a location. One entry can be several places, and several entries can be one */
    fun interpret(records: List<RawRecord>): List<Amenity>
}

/** The tables in the schema raw */
interface RawStore {
    /** Without those that are gone from the source */
    fun count(table: String): Int

    /** All or nothing */
    fun save(extract: RawExtract, table: String, fresh: Boolean = false): ImportResult

    /** Without those that are gone from the source */
    fun read(table: String): List<RawRecord>
}

/** Distances to the real boundaries. 0 = inside */
interface AreaDistances {
    /** Null for municipalities we do not know */
    fun toMunicipalityKm(points: List<Pair<MunicipalityKey, GeoPoint>>): List<Double?>
    fun knownMunicipalities(keys: Set<MunicipalityKey>): Set<MunicipalityKey>
}

interface SourceStore {
    fun save(source: Source)
}

/** Record of every import: when, and with what result */
interface ImportRunLog {
    fun start(importer: String, source: Source): Int
    fun finish(runId: Int, result: ImportResult)
    fun fail(runId: Int, error: String)
}
