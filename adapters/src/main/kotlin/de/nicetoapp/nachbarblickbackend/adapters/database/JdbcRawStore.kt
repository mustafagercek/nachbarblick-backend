package de.nicetoapp.nachbarblickbackend.adapters.database

import de.nicetoapp.nachbarblickbackend.adapters.database.places.textArray
import de.nicetoapp.nachbarblickbackend.adapters.util.importLog
import de.nicetoapp.nachbarblickbackend.domain.model.GeoPoint
import de.nicetoapp.nachbarblickbackend.domain.model.ImportResult
import de.nicetoapp.nachbarblickbackend.domain.model.RawExtract
import de.nicetoapp.nachbarblickbackend.domain.model.RawRecord
import de.nicetoapp.nachbarblickbackend.domain.model.Shape
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.domain.model.StateKey
import de.nicetoapp.nachbarblickbackend.domain.ports.RawStore
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import java.time.LocalDate
import java.util.HexFormat

/** All tables in the schema raw have the same columns. Saves what a source delivers without interpreting it */
class JdbcRawStore(private val jdbc: JdbcTemplate, private val transaction: TransactionTemplate) : RawStore {

    override fun count(table: String): Int = jdbc.queryForObject("SELECT count(*) FROM $table WHERE missing_since IS NULL", Int::class.java)!!

    override fun save(extract: RawExtract, table: String, fresh: Boolean): ImportResult = transaction.execute {
        importLog.info("  saving {} entries", extract.records.size)
        if (fresh) jdbc.update("DELETE FROM $table")
        jdbc.execute("CREATE TEMP TABLE staged_raw (external_id text, pairs text[], location geometry(Point, 4326), area geometry, srid integer, last_edited date) ON COMMIT DROP")
        jdbc.copy("staged_raw", extract.records) {
            listOf(it.externalId, textArray(it.values.flatMap { (key, value) -> listOf(key, value) }), it.location?.let { at -> "SRID=4326;POINT(${at.lon} ${at.lat})" },
                it.area?.let { area -> HexFormat.of().formatHex(area.wkb) }, it.area?.srid, it.lastEdited)
        }
        jdbc.execute("CREATE UNIQUE INDEX ON staged_raw (external_id)")
        jdbc.execute("ANALYZE staged_raw")
        jdbc.update("UPDATE $table r SET missing_since = now() WHERE missing_since IS NULL AND NOT EXISTS (SELECT FROM staged_raw s WHERE s.external_id = r.external_id)")
        val columns = listOf("data", "location", "area", "last_edited")
        val saved = jdbc.queryForObject(
            """
            WITH saved AS (
                INSERT INTO $table AS old (external_id, ${columns.joinToString()})
                SELECT external_id, jsonb_object(pairs), location, ST_SetSRID(area, srid), last_edited FROM staged_raw
                ON CONFLICT (external_id) DO UPDATE SET ${columns.joinToString { "$it = excluded.$it" }}, last_seen = now(), missing_since = NULL
                WHERE old.missing_since IS NOT NULL
                    OR (${columns.joinToString { "old.$it" }}) IS DISTINCT FROM (${columns.joinToString { "excluded.$it" }})
                RETURNING xmax = 0 AS is_new)
            SELECT count(*) FILTER (WHERE is_new) AS new, count(*) FILTER (WHERE NOT is_new) AS changed FROM saved
            """,
        ) { row, _ -> ImportResult(row.getInt("new"), row.getInt("changed"), 0) }
        jdbc.update("UPDATE $table SET last_seen = now() WHERE missing_since IS NULL AND last_seen < now()")
        saved.copy(missing = jdbc.queryForObject("SELECT count(*) FROM $table WHERE missing_since IS NOT NULL", Int::class.java)!!)
    }

    override fun read(table: String): List<RawRecord> = read(table, "")

    /** Only entries with a location in the municipalities that match [patterns], for LIKE. % = everywhere, also outside of all */
    internal fun readLocated(table: String, patterns: Array<String>): List<RawRecord> =
        if ("%" in patterns) read(table, "AND location IS NOT NULL")
        else read(table, "AND external_id IN (SELECT r.external_id FROM municipalities m JOIN $table r ON ST_Covers(m.boundary, r.location) WHERE m.key LIKE ANY (?))", patterns)

    private fun read(table: String, condition: String, vararg parameters: Any): List<RawRecord> = jdbc.query(
        """
        SELECT external_id, ARRAY(SELECT unnest(ARRAY[key, value]) FROM jsonb_each_text(data)) AS pairs, location IS NOT NULL AS located,
            ST_Y(location) AS lat, ST_X(location) AS lon, ST_AsBinary(area) AS area, ST_SRID(area) AS srid, last_edited
        FROM $table WHERE missing_since IS NULL $condition ORDER BY external_id
        """,
        { row, _ ->
            @Suppress("UNCHECKED_CAST") val pairs = row.getArray("pairs").array as Array<String>
            RawRecord(
                row.getString("external_id"), pairs.asList().chunked(2).associate { (key, value) -> key to value },
                if (row.getBoolean("located")) GeoPoint(row.getDouble("lat"), row.getDouble("lon")) else null,
                row.getBytes("area")?.let { Shape(it, row.getInt("srid")) }, row.getObject("last_edited", LocalDate::class.java),
            )
        },
        *parameters,
    )
}

/** Afterwards the municipalities of [state] count as "we have data", null = all */
internal fun JdbcTemplate.writeCoverage(source: Source, rawTable: String, state: StateKey? = null) {
    update(
        """
        INSERT INTO source_coverage (source_id, municipality_key, status, last_checked, last_fetched)
        SELECT ?, key, 'available', now(), (SELECT max(last_seen) FROM $rawTable) FROM municipalities WHERE ?::text IS NULL OR left(key, 2) = ?
        ON CONFLICT (source_id, municipality_key) DO UPDATE
        SET status = excluded.status, last_checked = excluded.last_checked, last_fetched = excluded.last_fetched
        """,
        source.id, state?.value, state?.value,
    )
}
