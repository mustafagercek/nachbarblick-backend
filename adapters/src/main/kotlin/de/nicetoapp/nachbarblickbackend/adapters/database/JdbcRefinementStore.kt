package de.nicetoapp.nachbarblickbackend.adapters.database

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.RefinableAmenity
import de.nicetoapp.nachbarblickbackend.domain.model.RefineScope
import de.nicetoapp.nachbarblickbackend.domain.model.Refinement
import de.nicetoapp.nachbarblickbackend.domain.model.SchoolType
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinablePlaces
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinementStep
import de.nicetoapp.nachbarblickbackend.domain.ports.RefinementStore
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate

class JdbcRefinementStore(private val jdbc: JdbcTemplate, private val transaction: TransactionTemplate) : RefinementStore {

    override fun <T> rebuild(scope: RefineScope, work: (RefinablePlaces, (RefinementStep, Int, List<Refinement>) -> Unit) -> T): T = run(scope, true, work)

    override fun <T> tryOut(scope: RefineScope, work: (RefinablePlaces, (RefinementStep, Int, List<Refinement>) -> Unit) -> T): T = run(scope, false, work)

    private fun <T> run(scope: RefineScope, keep: Boolean, work: (RefinablePlaces, (RefinementStep, Int, List<Refinement>) -> Unit) -> T): T {
        // Each key starts with the key of the area around it. The empty pattern % is everywhere
        val patterns = scope.areas.map { "${it.value}%" }.ifEmpty { listOf("%") }.toTypedArray()
        val kinds = scope.kinds.ifEmpty { AmenityKind.entries.toSet() }
        val result = transaction.execute { status ->
            if (!keep) status.setRollbackOnly()
            // A second run waits here for the first one, otherwise it would not see and delete its findings. Reading stays possible
            jdbc.execute("LOCK TABLE amenity_refinements IN SHARE ROW EXCLUSIVE MODE")
            for (area in scope.areas) {
                val hasPlaces = jdbc.queryForObject("SELECT EXISTS (SELECT FROM raw_amenities WHERE municipality_key LIKE ?)", Boolean::class.java, "${area.value}%")!!
                require(hasPlaces) { "No places in ${area.value}" }
            }
            jdbc.update(
                "DELETE FROM amenity_refinements r USING raw_amenities a WHERE a.id = r.amenity_id AND a.municipality_key LIKE ANY (?) AND a.kind = ANY (?)",
                patterns, kinds.names(),
            )
            listOf(work(Places(patterns, kinds), ::save)) // a list, because T can be null
        }
        return result.single()
    }

    private fun save(step: RefinementStep, order: Int, refinements: List<Refinement>) {
        jdbc.batchUpdate(
            """
            INSERT INTO amenity_refinements (amenity_id, field, step_order, step, value, reason, confidence, evidence)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """,
            refinements.map { arrayOf<Any?>(it.amenityId, it.field.name.lowercase(), order, step.name, it.value, it.reason, it.confidence, it.evidence) },
        )
        jdbc.execute("ANALYZE amenity_refinements")
    }

    /** Reads through the views, so each step sees what the steps before it have saved */
    private inner class Places(private val patterns: Array<String>, private val kinds: Set<AmenityKind>) : RefinablePlaces {
        override fun of(kind: AmenityKind): List<RefinableAmenity> = if (kind !in kinds) emptyList() else jdbc.query(
            """
            SELECT a.id, a.name, a.address, a.website, s.school_types, s.is_private, m.name AS municipality
            FROM amenities a JOIN municipalities m ON m.key = a.municipality_key LEFT JOIN schools s ON s.id = a.id
            WHERE a.kind = ? AND a.municipality_key LIKE ANY (?) ORDER BY a.id
            """,
            { row, _ ->
                val types = row.getArray("school_types")?.array as Array<*>?
                RefinableAmenity(
                    row.getInt("id"), kind, row.getString("name"), row.getString("address"),
                    types.orEmpty().map { SchoolType.valueOf((it as String).uppercase()) }.toSet(), row.getObject("is_private") as Boolean?,
                    row.getString("municipality"), row.getString("website"),
                )
            },
            kind.name.lowercase(), patterns,
        )

        override fun nested(kind: AmenityKind): List<Pair<Int, Int>> = if (kind !in kinds) emptyList() else jdbc.query(
            """
            WITH visible AS MATERIALIZED (
                SELECT a.id, a.location, a.area, coalesce(ST_Area(a.area), 0) AS size
                FROM raw_amenities a JOIN amenities USING (id) WHERE a.kind = ? AND a.municipality_key LIKE ANY (?))
            SELECT o.id AS outer_id, i.id AS inner_id
            FROM visible o JOIN visible i ON o.area && i.location AND ST_Contains(o.area, i.location) AND i.size < o.size
            ORDER BY o.size, o.id, i.id
            """,
            { row, _ -> row.getInt("outer_id") to row.getInt("inner_id") },
            kind.name.lowercase(), patterns,
        )

        // Only raw tables: through the view PostgreSQL expects a single place and compares each one with all others, for many minutes
        override fun near(kind: AmenityKind, metres: Int): List<Pair<Int, Int>> = if (kind !in kinds) emptyList() else jdbc.query(
            """
            SELECT a.id AS one, b.id AS other
            FROM raw_amenities a JOIN raw_amenities b
                ON b.kind = a.kind AND b.id > a.id AND ST_DWithin(a.location::geography, b.location::geography, ?)
            WHERE a.kind = ? AND a.municipality_key LIKE ANY (?) AND b.municipality_key LIKE ANY (?)
            ORDER BY a.id, b.id
            """,
            { row, _ -> row.getInt("one") to row.getInt("other") },
            metres, kind.name.lowercase(), patterns, patterns,
        )

        override fun id(sourceId: String, externalId: String, kind: AmenityKind): Int? = jdbc.query(
            "SELECT id FROM raw_amenities WHERE source_id = ? AND external_id = ? AND kind = ?",
            { row, _ -> row.getInt("id") }, sourceId, externalId, kind.name.lowercase(),
        ).firstOrNull()

        override fun covers(id: Int): Boolean =
            jdbc.queryForObject(
                "SELECT municipality_key LIKE ANY (?) AND kind = ANY (?) FROM raw_amenities WHERE id = ?", Boolean::class.java, patterns, kinds.names(), id,
            )!!
    }

    private fun Set<AmenityKind>.names() = map { it.name.lowercase() }.toTypedArray()
}
