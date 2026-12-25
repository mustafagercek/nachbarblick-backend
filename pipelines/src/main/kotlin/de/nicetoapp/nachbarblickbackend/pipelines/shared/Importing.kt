package de.nicetoapp.nachbarblickbackend.pipelines.shared

import de.nicetoapp.nachbarblickbackend.domain.model.Source

/** One data set: brings it into the schema raw, or makes a finished table from there. Knows nothing about when it runs */
interface Importer {
    val name: String
    val source: Source

    /** False if other data refers to this data, so that it cannot simply be deleted. Then fresh changes nothing */
    val canStartFresh: Boolean get() = true

    /** [fresh]: delete our data of this kind first. If the import fails, the old data stays */
    fun run(fresh: Boolean = false): ImportResult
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

/** The tables in the schema raw */
interface RawStore {
    /** Also for finished tables */
    fun hasRows(table: String): Boolean

    /** Without those that are gone from the source */
    fun count(table: String): Int

    /** All or nothing */
    fun save(extract: RawExtract, table: String, fresh: Boolean = false): ImportResult

    /** Without those that are gone from the source */
    fun read(table: String): List<RawRecord>
}

interface SourceStore {
    fun save(source: Source)

    /** The finished [table] is made of [source] now, too. [all]: ids of all sources it may have, others are forgotten */
    fun addToTable(table: String, source: Source, all: Set<String>)

    /** Finished tables that have data, but nobody said from where. Mostly forgotten in saveTo of a pipeline */
    fun tablesWithoutSource(): List<String>
}

/** Record of every import: when, and with what result */
interface ImportRunLog {
    fun start(importer: String, source: Source): Int
    fun finish(runId: Int, result: ImportResult)
    fun fail(runId: Int, error: String)
}
