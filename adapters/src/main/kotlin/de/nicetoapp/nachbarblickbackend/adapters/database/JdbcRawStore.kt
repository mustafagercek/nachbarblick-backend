package de.nicetoapp.nachbarblickbackend.adapters.database

import de.nicetoapp.nachbarblickbackend.adapters.util.importLog
import de.nicetoapp.nachbarblickbackend.domain.model.ImportResult
import de.nicetoapp.nachbarblickbackend.domain.model.RawExtract
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.domain.model.StateKey
import de.nicetoapp.nachbarblickbackend.domain.ports.RawStore
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import java.util.HexFormat

/** The table of each source in the schema raw. For a new source: add it here and in V1__init.sql, all have the same columns */
private val RAW_TABLES = mapOf("osm" to "raw.osm_places", "bnetza-charging" to "raw.bnetza_charging_units", "klinik-atlas" to "raw.klinikatlas_hospitals")

internal val Source.rawTable get() = requireNotNull(RAW_TABLES[id]) { "The source $id has no raw table" }

/** Saves what a source delivers without interpreting it */
class JdbcRawStore(private val jdbc: JdbcTemplate, private val transaction: TransactionTemplate) : RawStore {

    override fun count(source: Source): Int = jdbc.queryForObject("SELECT count(*) FROM ${source.rawTable} WHERE missing_since IS NULL", Int::class.java)!!

    override fun save(extract: RawExtract, source: Source, state: StateKey?, fresh: Boolean): ImportResult = transaction.execute {
        importLog.info("  saving {} entries", extract.records.size)
        val table = source.rawTable
        if (fresh) jdbc.update("DELETE FROM $table")
        jdbc.execute("CREATE TEMP TABLE staged_raw (external_id text, pairs text[], location geometry(Point, 4326), area geometry, last_edited date) ON COMMIT DROP")
        jdbc.copy("staged_raw", extract.records) {
            listOf(it.externalId, textArray(it.values.flatMap { (key, value) -> listOf(key, value) }), it.location?.let { at -> "SRID=4326;POINT(${at.lon} ${at.lat})" },
                it.area?.let { area -> HexFormat.of().formatHex(area.wkb) }, it.lastEdited)
        }
        jdbc.execute("CREATE UNIQUE INDEX ON staged_raw (external_id)")
        jdbc.execute("ANALYZE staged_raw")
        jdbc.update("UPDATE $table r SET missing_since = now() WHERE missing_since IS NULL AND NOT EXISTS (SELECT FROM staged_raw s WHERE s.external_id = r.external_id)")
        val columns = listOf("data", "location", "area", "last_edited")
        val saved = jdbc.queryForObject(
            """
            WITH saved AS (
                INSERT INTO $table AS old (external_id, ${columns.joinToString()})
                SELECT external_id, jsonb_object(pairs), location, ST_SetSRID(area, 4326), last_edited FROM staged_raw
                ON CONFLICT (external_id) DO UPDATE SET ${columns.joinToString { "$it = excluded.$it" }}, last_seen = now(), missing_since = NULL
                WHERE old.missing_since IS NOT NULL
                    OR (${columns.joinToString { "old.$it" }}) IS DISTINCT FROM (${columns.joinToString { "excluded.$it" }})
                RETURNING xmax = 0 AS is_new)
            SELECT count(*) FILTER (WHERE is_new) AS new, count(*) FILTER (WHERE NOT is_new) AS changed FROM saved
            """,
        ) { row, _ -> ImportResult(row.getInt("new"), row.getInt("changed"), 0) }
        jdbc.update("UPDATE $table SET last_seen = now() WHERE missing_since IS NULL AND last_seen < now()")
        writeCoverage(source, state?.value)
        saved.copy(missing = jdbc.queryForObject("SELECT count(*) FROM $table WHERE missing_since IS NOT NULL", Int::class.java)!!)
    }

    private fun writeCoverage(source: Source, state: String?) {
        jdbc.update(
            """
            INSERT INTO source_coverage (source_id, municipality_key, status, last_checked, last_fetched)
            SELECT ?, key, 'available', now(), now() FROM municipalities WHERE ?::text IS NULL OR left(key, 2) = ?
            ON CONFLICT (source_id, municipality_key) DO UPDATE
            SET status = 'available', last_checked = now(), last_fetched = now()
            """,
            source.id, state, state,
        )
    }
}
