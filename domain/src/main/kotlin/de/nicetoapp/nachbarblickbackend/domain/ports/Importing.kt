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

/** Brings one data set into the database. Knows nothing about when it runs */
interface Importer {
    val name: String
    val source: Source

    /** False if other data refers to this data, so that it cannot simply be deleted */
    val canStartFresh: Boolean get() = true

    /** [fresh]: delete our data of this kind first. If the import fails, the old data stays */
    fun run(fresh: Boolean = false): ImportResult
}

interface AreaSource {
    fun fetch(): Areas
}

interface AreaStore {
    fun countMunicipalities(): Int

    /** All or nothing. [initialStatus] is only used for districts we do not have yet */
    fun save(areas: Areas, source: Source, initialStatus: (DistrictKey) -> DistrictStatus): ImportResult
}

interface PopulationSource {
    fun years(): List<Int>
    fun fetch(year: Int): PopulationYear
}

interface PopulationStore {
    fun municipalityKeys(): Set<MunicipalityKey>

    /** All or nothing */
    fun save(counts: List<PopulationCount>, source: Source, fresh: Boolean = false): ImportResult
}

/** Official register of power plants, for one kind of plant */
interface EnergyRegister<D> {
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
 * A source of places, in two parts: [fetch] downloads its entries for the schema raw, [interpret] makes places of them.
 * So a better [interpret] needs no new download.
 */
interface AmenitySource {
    val source: Source

    /** Which kinds [interpret] can return */
    val kinds: Set<AmenityKind>

    /** The only state in it, null = all of Germany */
    val state: StateKey?

    fun fetch(): RawExtract

    /** Only entries with a location. One entry can be several places, and several entries can be one */
    fun interpret(records: List<RawRecord>): List<Amenity>
}

/** The tables in the schema raw */
interface RawStore {
    /** Without those that are gone from the source */
    fun count(source: Source): Int

    /** All or nothing. [state]: the only state in it, null = all of Germany */
    fun save(extract: RawExtract, source: Source, state: StateKey?, fresh: Boolean = false): ImportResult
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
