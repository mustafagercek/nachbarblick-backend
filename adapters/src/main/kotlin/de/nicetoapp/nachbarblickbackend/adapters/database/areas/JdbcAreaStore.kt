package de.nicetoapp.nachbarblickbackend.adapters.database.areas

import de.nicetoapp.nachbarblickbackend.adapters.util.importLog
import de.nicetoapp.nachbarblickbackend.domain.model.AreaShapes
import de.nicetoapp.nachbarblickbackend.domain.model.Areas
import de.nicetoapp.nachbarblickbackend.domain.model.DistrictKey
import de.nicetoapp.nachbarblickbackend.domain.model.DistrictStatus
import de.nicetoapp.nachbarblickbackend.domain.model.ImportResult
import de.nicetoapp.nachbarblickbackend.domain.model.Shape
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.domain.ports.AreaStore
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate

class JdbcAreaStore(private val jdbc: JdbcTemplate, private val transaction: TransactionTemplate) : AreaStore {

    override fun countMunicipalities(): Int =
        jdbc.queryForObject("SELECT count(*) FROM municipalities", Int::class.java)!!

    override fun save(areas: Areas, source: Source, initialStatus: (DistrictKey) -> DistrictStatus): ImportResult =
        transaction.execute {
            importLog.info("  saving {} districts and {} municipalities", areas.districts.size, areas.municipalities.size)
            // First everything into temporary tables, then compare in one go
            stage(
                "districts", "name, state, district_type, status, area_km2", AREA_SHAPES,
                areas.districts.map {
                    listOf(it.key.value, source.id, it.name, it.state, it.type.name.lowercase(),
                        initialStatus(it.key).name.lowercase(), it.areaKm2) + it.shapes.values()
                },
            )
            stage(
                "municipalities", "name, municipality_type, district_key, area_km2, data_date", AREA_SHAPES + "center_point",
                areas.municipalities.map {
                    listOf(it.key.value, source.id, it.name, it.type.name.lowercase(), it.key.district.value, it.areaKm2, areas.dataDate) +
                        it.shapes.values() + it.centerPoint.values()
                },
            )
            // status is missing here on purpose: only set for new districts
            val districts = merge("districts", listOf("name", "state", "district_type", "area_km2"), extra = listOf("status"))
            val municipalities = merge("municipalities", listOf("name", "municipality_type", "district_key", "area_km2", "data_date", "center_point"))
            ImportResult(
                new = districts.new + municipalities.new,
                changed = districts.changed + municipalities.changed,
                missing = districts.missing + municipalities.missing,
                notes = listOf("data of ${areas.dataDate}"),
            )
        }

    private fun stage(table: String, columns: String, shapes: List<String>, rows: List<List<Any?>>) {
        jdbc.execute("CREATE TEMP TABLE fetched_$table (LIKE $table) ON COMMIT DROP")
        val shape = "ST_Transform(ST_GeomFromWKB(?, ?), 4326)"
        val values = List(columns.split(",").size + 2) { "?" } +
            shapes.map { if (it.startsWith("boundary")) "ST_Multi($shape)" else shape }
        jdbc.batchUpdate(
            """
            INSERT INTO fetched_$table (key, source_id, $columns, ${shapes.joinToString()})
            VALUES (${values.joinToString()})
            """,
            rows.map { it.toTypedArray() },
        )
    }

    private fun AreaShapes.values() = listOf(labelPoint, boundary, simplified).flatMap { requireNotNull(it) { "A step of the pipeline is missing" }.values() }

    private fun Shape.values() = listOf(wkb, srid)

    private fun merge(table: String, ownColumns: List<String>, extra: List<String> = emptyList()): ImportResult {
        val compared = listOf("source_id") + ownColumns + AREA_SHAPES
        val inserted = (listOf("key") + compared + extra).joinToString()
        return jdbc.queryForObject(
            """
            WITH saved AS (
                INSERT INTO $table AS old ($inserted) SELECT $inserted FROM fetched_$table
                ON CONFLICT (key) DO UPDATE SET ${compared.joinToString { "$it = excluded.$it" }}
                WHERE (${compared.joinToString { "old.$it" }}) IS DISTINCT FROM (${compared.joinToString { "excluded.$it" }})
                RETURNING xmax = 0 AS is_new)
            SELECT count(*) FILTER (WHERE is_new) AS new, count(*) FILTER (WHERE NOT is_new) AS changed,
                (SELECT count(*) FROM $table WHERE key NOT IN (SELECT key FROM fetched_$table)) AS missing
            FROM saved
            """,
            { row, _ -> ImportResult(row.getInt("new"), row.getInt("changed"), row.getInt("missing")) },
        )
    }

    private companion object {
        /** In the order of AreaShapes.values() */
        val AREA_SHAPES = listOf("label_point", "boundary", "boundary_simplified")
    }
}
