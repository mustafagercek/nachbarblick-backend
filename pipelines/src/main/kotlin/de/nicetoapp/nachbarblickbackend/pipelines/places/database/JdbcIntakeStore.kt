package de.nicetoapp.nachbarblickbackend.pipelines.places.database

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.domain.model.StateKey
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.Amenity
import de.nicetoapp.nachbarblickbackend.pipelines.shared.SuspiciousImport
import de.nicetoapp.nachbarblickbackend.pipelines.shared.copy
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import java.util.HexFormat

/** The places of all sources in one form, the tables intake_... */
internal class JdbcIntakeStore(private val jdbc: JdbcTemplate, private val transaction: TransactionTemplate) {

    /**
     * Afterwards there are exactly these [places] of [source], for these [kinds] and municipalities ([patterns] for LIKE).
     * A place keeps its id. Returns how many are in a municipality we know
     */
    fun save(
        places: List<Amenity>, source: Source, state: StateKey? = null, kinds: Set<AmenityKind> = AmenityKind.entries.toSet(), patterns: Array<String> = arrayOf("%"),
    ): Int = transaction.execute {
        // Several sources can follow each other in one transaction
        jdbc.execute("DROP TABLE IF EXISTS ${(listOf("staged", "fetched") + DetailsTable.entries.map { it.staged }).joinToString { "pg_temp.$it" }}")
        stage(places)
        val inside = findMunicipalities(state?.value, patterns)
        if (inside == 0 && places.isNotEmpty() && "%" in patterns) throw SuspiciousImport("No place is in a municipality we know, areas must be there first: scripts/public/refine.sh areas")
        jdbc.update(
            """
            DELETE FROM intake_amenities a WHERE source_id = ? AND kind = ANY (?) AND municipality_key LIKE ANY (?)
                AND NOT EXISTS (SELECT FROM fetched f WHERE f.external_id = a.external_id AND f.kind = a.kind)
            """,
            source.id, kinds.map { it.column }.toTypedArray(), patterns,
        )
        val columns = listOf("municipality_key", "name", "address", "website", "location", "area", "last_edited")
        jdbc.update(
            """
            INSERT INTO intake_amenities AS old (source_id, external_id, kind, ${columns.joinToString()})
            SELECT ?, external_id, kind, ${columns.joinToString()} FROM fetched
            ON CONFLICT (source_id, external_id, kind) DO UPDATE SET ${columns.joinToString { "$it = excluded.$it" }}
            WHERE (${columns.joinToString { "old.$it" }}) IS DISTINCT FROM (${columns.joinToString { "excluded.$it" }})
            """,
            source.id,
        )
        places.filter { it.details != null }.groupBy { it.details!!.table }.forEach { (table, some) -> writeDetails(table, some, source) }
        jdbc.execute("ANALYZE intake_amenities")
        inside
    }

    private fun stage(places: List<Amenity>) {
        jdbc.execute(
            """
            CREATE TEMP TABLE staged (external_id text, kind text, name text, address text, website text,
                location geometry(Point, 4326), last_edited date, area geometry) ON COMMIT DROP
            """,
        )
        jdbc.copy("staged", places) {
            listOf(it.externalId, it.kind.column, it.name, it.address, it.website, "SRID=4326;POINT(${it.location.lon} ${it.location.lat})", it.lastEdited,
                it.area?.let { area -> HexFormat.of().formatHex(area.wkb) })
        }
    }

    private val AmenityKind.column get() = name.lowercase()

    /** The source does not know the municipality. On a border two can match, then the first counts */
    private fun findMunicipalities(state: String?, patterns: Array<String>): Int {
        jdbc.update(
            """
            CREATE TEMP TABLE fetched ON COMMIT DROP AS
            SELECT * FROM (
                SELECT DISTINCT ON (s.external_id, s.kind) s.external_id, s.kind, s.name, s.address, s.website, s.location, s.last_edited, m.key AS municipality_key,
                    -- Some outlines cross themselves
                    ST_CollectionExtract(ST_MakeValid(ST_SetSRID(s.area, 4326)), 3) AS area
                FROM municipalities m JOIN staged s ON ST_Covers(m.boundary, s.location)
                WHERE ?::text IS NULL OR left(m.key, 2) = ?
                ORDER BY s.external_id, s.kind, m.key) found
            WHERE municipality_key LIKE ANY (?)
            """,
            state, state, patterns,
        )
        jdbc.execute("CREATE UNIQUE INDEX ON fetched (external_id, kind)")
        jdbc.execute("ANALYZE fetched")
        return jdbc.queryForObject("SELECT count(*) FROM fetched", Int::class.java)!!
    }

    private val DetailsTable.staged get() = "staged_${name.lowercase()}"

    private fun writeDetails(table: DetailsTable, places: List<Amenity>, source: Source) {
        val columns = table.columns.map { it.first }
        jdbc.execute("CREATE TEMP TABLE ${table.staged} (external_id text, kind text, ${table.columns.joinToString { "${it.first} ${it.second}" }}) ON COMMIT DROP")
        jdbc.copy(table.staged, places) { listOf(it.externalId, it.kind.column) + it.details!!.values }
        jdbc.execute("ANALYZE ${table.staged}")
        jdbc.update(
            """
            INSERT INTO intake_${table.name.lowercase()} AS old (amenity_id, ${columns.joinToString()})
            SELECT a.id, ${columns.joinToString { "s.$it" }}
            FROM ${table.staged} s
                JOIN fetched USING (external_id, kind) -- not those outside our municipalities
                JOIN intake_amenities a ON a.source_id = ? AND a.external_id = s.external_id AND a.kind = s.kind
            ON CONFLICT (amenity_id) DO UPDATE SET ${columns.joinToString { "$it = excluded.$it" }}
            WHERE ROW(${columns.joinToString { "old.$it" }}) IS DISTINCT FROM ROW(${columns.joinToString { "excluded.$it" }})
            """,
            source.id,
        )
    }
}
