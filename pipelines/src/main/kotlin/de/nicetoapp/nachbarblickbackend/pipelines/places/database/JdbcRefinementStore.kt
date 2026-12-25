package de.nicetoapp.nachbarblickbackend.pipelines.places.database

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.GeoPoint
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.RefinablePlaces
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.RefinementRun
import de.nicetoapp.nachbarblickbackend.pipelines.places.assembly.RefinementStore
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinableAmenity
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefineScope
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.RefinedField
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.Refinement
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.Stage
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.ValueType
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.details
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.itemsOf
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.table
import de.nicetoapp.nachbarblickbackend.pipelines.shared.JdbcSourceStore
import de.nicetoapp.nachbarblickbackend.pipelines.shared.dropTemporary
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.support.TransactionTemplate

/**
 * [intake]: runs before each refining, null = the places are already in intake.amenities.
 * [listSources]: see RefinementPlan
 */
class JdbcRefinementStore(
    private val jdbc: JdbcTemplate,
    private val transaction: TransactionTemplate,
    private val intake: JdbcIntake? = null,
    private val listSources: List<Triple<AmenityKind, String, Source>> = emptyList(),
) : RefinementStore {
    private val sourceStore = JdbcSourceStore(JdbcClient.create(jdbc))

    override fun <T> rebuild(scope: RefineScope, work: (RefinementRun) -> T): T = run(scope, true, work)

    override fun <T> tryOut(scope: RefineScope, work: (RefinementRun) -> T): T = run(scope, false, work)

    private fun <T> run(scope: RefineScope, keep: Boolean, work: (RefinementRun) -> T): T {
        // Each key starts with the key of the area around it. The empty pattern % is everywhere
        val patterns = scope.areas.map { "${it.value}%" }.ifEmpty { listOf("%") }.toTypedArray()
        val kinds = scope.kinds.ifEmpty { AmenityKind.entries.toSet() }.map { it.name.lowercase() }.toTypedArray()
        val result = transaction.execute { status ->
            if (!keep) status.setRollbackOnly()
            // A second run waits here for the first one, otherwise it would not see and delete its findings. Reading stays possible
            jdbc.execute("LOCK TABLE intake.amenity_refinements IN SHARE ROW EXCLUSIVE MODE")
            intake?.run(scope.kinds.ifEmpty { AmenityKind.entries.toSet() }, patterns)
            for (area in scope.areas) {
                val hasPlaces = jdbc.queryForObject("SELECT EXISTS (SELECT FROM intake.amenities WHERE municipality_key LIKE ?)", Boolean::class.java, "${area.value}%")!!
                require(hasPlaces) { "No places in ${area.value}" }
            }
            jdbc.update(
                "DELETE FROM intake.amenity_refinements r USING intake.amenities a WHERE a.id = r.amenity_id AND a.municipality_key LIKE ANY (?) AND a.kind = ANY (?)",
                patterns, kinds,
            )
            val done = listOf(work(Run(patterns))) // a list, because T can be null
            if (keep) {
                scope.kinds.ifEmpty { AmenityKind.entries.toSet() }.forEach { finish(it, patterns) }
                saveListSources()
            }
            done
        }
        return result.single()
    }

    /** Brings the finished table of a [kind] to what the steps found out. Only touches rows that change */
    private fun finish(kind: AmenityKind, patterns: Array<String>) {
        val table = kind.table
        val refined = "intake.refined_" + if (DetailsTable.entries.any { it.name.lowercase() == table }) table else "amenities"
        val columns = jdbc.queryForList(
            "SELECT column_name FROM information_schema.columns WHERE table_schema = 'public' AND table_name = ? ORDER BY ordinal_position", String::class.java, table,
        ).filterNotNull()
        val names = columns.joinToString()
        jdbc.dropTemporary("finished")
        jdbc.update("CREATE TEMP TABLE finished ON COMMIT DROP AS SELECT $names FROM $refined WHERE kind = ? AND municipality_key LIKE ANY (?)", kind.name.lowercase(), patterns)
        jdbc.execute("CREATE UNIQUE INDEX ON finished (id)")
        jdbc.execute("ANALYZE finished")
        jdbc.update("DELETE FROM public.$table t WHERE municipality_key LIKE ANY (?) AND NOT EXISTS (SELECT FROM finished f WHERE f.id = t.id)", patterns)
        jdbc.update(
            """
            INSERT INTO public.$table AS old ($names) SELECT $names FROM finished
            ON CONFLICT (id) DO UPDATE SET ${columns.joinToString { "$it = excluded.$it" }}
            WHERE (${columns.joinToString { "old.$it" }}) IS DISTINCT FROM (${columns.joinToString { "excluded.$it" }})
            """,
        )
        jdbc.execute("ANALYZE public.$table")
    }

    /** The intake only knows where the rows come from. A list is a source of the table too, once one of its values is used */
    private fun saveListSources() {
        for ((kind, step, source) in listSources) {
            sourceStore.save(source)
            jdbc.update(
                """
                INSERT INTO table_sources (table_name, source_id)
                SELECT ?, ? WHERE EXISTS (SELECT FROM intake.amenity_refinements r JOIN intake.amenities a ON a.id = r.amenity_id WHERE a.kind = ? AND r.step = ?)
                ON CONFLICT DO NOTHING
                """,
                kind.table, source.id, kind.name.lowercase(), step,
            )
        }
    }

    private inner class Run(private val patterns: Array<String>) : RefinementRun {
        override fun places(kind: AmenityKind) = Places(kind, patterns)

        override fun rows(kind: AmenityKind): Map<String, Int> = jdbc.query(
            """
            SELECT source_id, count(*) AS rows FROM intake.amenities
            WHERE kind = ? AND municipality_key LIKE ANY (?) GROUP BY source_id ORDER BY source_id
            """,
            { row, _ -> row.getString("source_id") to row.getInt("rows") }, kind.name.lowercase(), patterns,
        ).toMap()

        override fun save(stage: Stage, step: String, order: Int, findings: List<Refinement>) {
            jdbc.batchUpdate(
                """
                INSERT INTO intake.amenity_refinements (amenity_id, field, step_order, stage, step, value, reason, confidence, evidence)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                findings.map { arrayOf<Any?>(it.amenityId, it.field.name.lowercase(), order, stage.name.lowercase(), step, it.value, it.reason, it.confidence, it.evidence) },
            )
            jdbc.execute("ANALYZE intake.amenity_refinements")
        }
    }

    /** Reads through the views, so each step sees what the steps before it have saved */
    private inner class Places(override val kind: AmenityKind, private val patterns: Array<String>) : RefinablePlaces {
        private val kindName = kind.name.lowercase()
        private val fields = listOf(RefinedField.NAME, RefinedField.ADDRESS, RefinedField.WEBSITE) + kind.details

        override fun all(): List<RefinableAmenity> {
            val details = kind.details.joinToString("") { ", d.${it.name.lowercase()}::text AS ${it.name.lowercase()}" }
            val join = if (details.isEmpty()) "" else "JOIN intake.refined_${kind.table} d ON d.id = a.id"
            return jdbc.query(
                """
                SELECT a.id, a.name, a.address, a.website, m.name AS municipality, ST_Y(a.location) AS lat, ST_X(a.location) AS lon $details
                FROM intake.refined_amenities a JOIN municipalities m ON m.key = a.municipality_key $join
                WHERE a.kind = ? AND a.municipality_key LIKE ANY (?) ORDER BY a.id
                """,
                { row, _ ->
                    val values = fields.mapNotNull { field ->
                        val text = row.getString(field.name.lowercase()) ?: return@mapNotNull null
                        field to if (field.type == ValueType.LIST) field.list(itemsOf(text)) else text
                    }
                    RefinableAmenity(row.getInt("id"), kind, values.toMap(), row.getString("municipality"), GeoPoint(row.getDouble("lat"), row.getDouble("lon")))
                },
                kindName, patterns,
            )
        }

        override fun nested(): List<Pair<Int, Int>> = jdbc.query(
            """
            WITH visible AS MATERIALIZED (
                SELECT a.id, a.location, a.area, coalesce(ST_Area(a.area), 0) AS size
                FROM intake.amenities a JOIN intake.refined_amenities USING (id) WHERE a.kind = ? AND a.municipality_key LIKE ANY (?))
            SELECT o.id AS outer_id, i.id AS inner_id
            FROM visible o JOIN visible i ON o.area && i.location AND ST_Contains(o.area, i.location) AND i.size < o.size
            ORDER BY o.size, o.id, i.id
            """,
            { row, _ -> row.getInt("outer_id") to row.getInt("inner_id") },
            kindName, patterns,
        )

        // Not the view refined_amenities: with it PostgreSQL expects a single place and compares each one with all others, for many minutes
        override fun near(metres: Int): List<Pair<Int, Int>> = jdbc.query(
            """
            SELECT a.id AS one, b.id AS other
            FROM intake.amenities a JOIN intake.amenities b
                ON b.kind = a.kind AND b.id > a.id AND ST_DWithin(a.location::geography, b.location::geography, ?)
            WHERE a.kind = ? AND a.municipality_key LIKE ANY (?) AND b.municipality_key LIKE ANY (?)
            ORDER BY a.id, b.id
            """,
            { row, _ -> row.getInt("one") to row.getInt("other") },
            metres, kindName, patterns, patterns,
        )

        override fun id(sourceId: String, externalId: String): Int? = jdbc.query(
            "SELECT id FROM intake.amenities WHERE source_id = ? AND external_id = ? AND kind = ?",
            { row, _ -> row.getInt("id") }, sourceId, externalId, kindName,
        ).firstOrNull()

        override fun covers(id: Int): Boolean =
            jdbc.queryForObject("SELECT municipality_key LIKE ANY (?) FROM intake.amenities WHERE id = ?", Boolean::class.java, patterns, id)!!
    }
}
