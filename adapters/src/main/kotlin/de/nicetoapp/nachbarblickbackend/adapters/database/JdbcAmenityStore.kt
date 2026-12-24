package de.nicetoapp.nachbarblickbackend.adapters.database

import de.nicetoapp.nachbarblickbackend.adapters.util.importLog
import de.nicetoapp.nachbarblickbackend.domain.model.Amenity
import de.nicetoapp.nachbarblickbackend.domain.model.AmenityExtract
import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.ImportResult
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.domain.model.SuspiciousImport
import de.nicetoapp.nachbarblickbackend.domain.ports.AmenityStore
import org.postgresql.PGConnection
import org.springframework.jdbc.core.ConnectionCallback
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import java.util.HexFormat

class JdbcAmenityStore(private val jdbc: JdbcTemplate, private val transaction: TransactionTemplate) : AmenityStore {

    override fun count(source: Source): Int = jdbc.queryForObject(
        "SELECT count(*) FROM raw_amenities WHERE source_id = ? AND missing_since IS NULL", Int::class.java, source.id,
    )!!

    override fun save(extract: AmenityExtract, source: Source, fresh: Boolean): ImportResult = transaction.execute {
        importLog.info("  finding the municipality of {} places and saving them", extract.amenities.size)
        if (fresh) jdbc.update("DELETE FROM raw_amenities WHERE source_id = ?", source.id)
        stage(extract.amenities)
        val inside = findMunicipalities(extract.state?.value)
        if (inside == 0) throw SuspiciousImport("No place is in a municipality we know, import areas first")
        val result = write(extract.amenities, source)
        writeCoverage(source, extract.state?.value)
        result.copy(notes = listOf("${extract.amenities.size - inside} outside our municipalities left out"))
    }

    private fun stage(amenities: List<Amenity>) {
        jdbc.execute(
            """
            CREATE TEMP TABLE staged (external_id text, kind text, name text, address text, website text,
                location geometry(Point, 4326), last_edited date, area geometry) ON COMMIT DROP
            """,
        )
        copy("staged", amenities) {
            listOf(it.externalId, it.kind.column, it.name, it.address, it.website, "SRID=4326;POINT(${it.location.lon} ${it.location.lat})", it.lastEdited,
                it.area?.let { area -> HexFormat.of().formatHex(area.wkb) })
        }
    }

    private fun <T> copy(table: String, rows: List<T>, values: (T) -> List<Any?>) {
        jdbc.execute(ConnectionCallback {
            val copy = it.unwrap(PGConnection::class.java).copyAPI.copyIn("COPY $table FROM STDIN (FORMAT csv)")
            for (some in rows.chunked(10_000)) {
                val bytes = some.joinToString("") { row -> csv(values(row)) }.toByteArray()
                copy.writeToCopy(bytes, 0, bytes.size)
            }
            copy.endCopy()
        })
    }

    private val AmenityKind.column get() = name.lowercase()

    /** Null is an empty field without quotes */
    private fun csv(values: List<Any?>) =
        values.joinToString(",", postfix = "\n") { value -> value?.let { "\"${it.toString().replace("\"", "\"\"")}\"" }.orEmpty() }

    /** The source does not know the municipality. On a border two can match, then the first counts */
    private fun findMunicipalities(state: String?): Int {
        jdbc.update(
            """
            CREATE TEMP TABLE fetched ON COMMIT DROP AS
            SELECT DISTINCT ON (s.external_id, s.kind) s.external_id, s.kind, s.name, s.address, s.website, s.location, s.last_edited, m.key AS municipality_key,
                -- Some outlines cross themselves
                ST_CollectionExtract(ST_MakeValid(ST_SetSRID(s.area, 4326)), 3) AS area
            FROM municipalities m JOIN staged s ON ST_Covers(m.boundary, s.location)
            WHERE ?::text IS NULL OR left(m.key, 2) = ?
            ORDER BY s.external_id, s.kind, m.key
            """,
            state, state,
        )
        jdbc.execute("CREATE UNIQUE INDEX ON fetched (external_id, kind)")
        jdbc.execute("ANALYZE fetched")
        return jdbc.queryForObject("SELECT count(*) FROM fetched", Int::class.java)!!
    }

    private fun write(amenities: List<Amenity>, source: Source): ImportResult {
        jdbc.update(
            """
            UPDATE raw_amenities a SET missing_since = now()
            WHERE source_id = ? AND missing_since IS NULL
                AND NOT EXISTS (SELECT FROM fetched f WHERE f.external_id = a.external_id AND f.kind = a.kind)
            """,
            source.id,
        )
        val columns = listOf("municipality_key", "name", "address", "website", "location", "area", "last_edited")
        jdbc.execute("CREATE TEMP TABLE written (id integer, is_new boolean) ON COMMIT DROP")
        jdbc.update(
            """
            WITH saved AS (
                INSERT INTO raw_amenities AS old (source_id, external_id, kind, ${columns.joinToString()})
                SELECT ?, external_id, kind, ${columns.joinToString()} FROM fetched
                ON CONFLICT (source_id, external_id, kind) DO UPDATE
                SET ${columns.joinToString { "$it = excluded.$it" }}, last_seen = now(), missing_since = NULL
                WHERE old.missing_since IS NOT NULL
                    OR (${columns.joinToString { "old.$it" }}) IS DISTINCT FROM (${columns.joinToString { "excluded.$it" }})
                RETURNING id, xmax = 0 AS is_new)
            INSERT INTO written SELECT id, is_new FROM saved
            """,
            source.id,
        )
        amenities.filter { it.details != null }.groupBy { it.details!!.table }.forEach { (table, places) -> writeDetails(table, places, source) }
        // A place whose details are new or different counts as changed, but only once
        val saved = jdbc.queryForObject(
            """
            SELECT count(*) FILTER (WHERE is_new) AS new, count(*) FILTER (WHERE NOT is_new) AS changed
            FROM (SELECT bool_or(is_new) AS is_new FROM written GROUP BY id) places
            """,
        ) { row, _ -> ImportResult(row.getInt("new"), row.getInt("changed"), 0) }
        jdbc.update("UPDATE raw_amenities SET last_seen = now() WHERE source_id = ? AND missing_since IS NULL AND last_seen < now()", source.id)
        val missing = jdbc.queryForObject(
            "SELECT count(*) FROM raw_amenities WHERE source_id = ? AND missing_since IS NOT NULL", Int::class.java, source.id,
        )!!
        return saved.copy(missing = missing)
    }

    private fun writeDetails(table: DetailsTable, amenities: List<Amenity>, source: Source) {
        val name = table.name.lowercase()
        val columns = table.columns.map { it.first }
        jdbc.execute(
            "CREATE TEMP TABLE staged_$name (external_id text, kind text, ${table.columns.joinToString { "${it.first} ${it.second}" }}) ON COMMIT DROP",
        )
        copy("staged_$name", amenities) { listOf(it.externalId, it.kind.column) + it.details!!.values }
        jdbc.execute("ANALYZE staged_$name")
        jdbc.update(
            """
            WITH saved AS (
                INSERT INTO raw_$name AS old (amenity_id, ${columns.joinToString()})
                SELECT a.id, ${columns.joinToString { "s.$it" }}
                FROM staged_$name s
                    JOIN fetched USING (external_id, kind) -- not those outside our municipalities
                    JOIN raw_amenities a ON a.source_id = ? AND a.external_id = s.external_id AND a.kind = s.kind
                ON CONFLICT (amenity_id) DO UPDATE SET ${columns.joinToString { "$it = excluded.$it" }}
                WHERE ROW(${columns.joinToString { "old.$it" }}) IS DISTINCT FROM ROW(${columns.joinToString { "excluded.$it" }})
                RETURNING amenity_id)
            INSERT INTO written SELECT amenity_id, false FROM saved
            """,
            source.id,
        )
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
