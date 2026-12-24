package de.nicetoapp.nachbarblickbackend.adapters.database

import de.nicetoapp.nachbarblickbackend.adapters.util.importLog
import de.nicetoapp.nachbarblickbackend.domain.model.EnergyProject
import de.nicetoapp.nachbarblickbackend.domain.model.EnergyProjectType
import de.nicetoapp.nachbarblickbackend.domain.model.ImportResult
import de.nicetoapp.nachbarblickbackend.domain.model.SolarDetails
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.domain.model.StorageDetails
import de.nicetoapp.nachbarblickbackend.domain.model.WindDetails
import de.nicetoapp.nachbarblickbackend.domain.ports.EnergyProjectStore
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate

fun windProjectStore(jdbc: JdbcTemplate, transaction: TransactionTemplate): EnergyProjectStore<WindDetails> =
    JdbcEnergyProjectStore(jdbc, transaction, EnergyProjectType.WIND, "wind_turbines", listOf("hub_height_m", "rotor_diameter_m")) {
        listOf(it.hubHeightM, it.rotorDiameterM)
    }

fun solarProjectStore(jdbc: JdbcTemplate, transaction: TransactionTemplate): EnergyProjectStore<SolarDetails> =
    JdbcEnergyProjectStore(jdbc, transaction, EnergyProjectType.SOLAR, "solar_parks", listOf("kind", "area_ha")) {
        listOf(it.kind.name.lowercase(), it.areaHa)
    }

fun storageProjectStore(jdbc: JdbcTemplate, transaction: TransactionTemplate): EnergyProjectStore<StorageDetails> =
    JdbcEnergyProjectStore(jdbc, transaction, EnergyProjectType.STORAGE, "battery_storages", listOf("capacity_mwh")) {
        listOf(it.capacityMwh)
    }

/** Writes energy_projects and the [table] with the plants of one [type]. [detailColumns]: what only this table has */
private class JdbcEnergyProjectStore<D>(
    private val jdbc: JdbcTemplate,
    private val transaction: TransactionTemplate,
    type: EnergyProjectType,
    private val table: String,
    private val detailColumns: List<String>,
    private val detailValues: (D) -> List<Any?>,
) : EnergyProjectStore<D> {
    private val type = type.name.lowercase()
    private val plantColumns = listOf("municipality_key", "location", "power_mw") + detailColumns

    override fun count(): Int = jdbc.queryForObject(
        "SELECT count(*) FROM energy_projects WHERE type = ? AND missing_since IS NULL", Int::class.java, type,
    )!!

    override fun save(projects: List<EnergyProject<D>>, source: Source, fresh: Boolean): ImportResult =
        transaction.execute {
            importLog.info("  saving {} projects", projects.size)
            if (fresh) deleteAll(source)
            stage(projects)
            findChanges(source)
            markMissing(source)
            writeProjects(source)
            writePlants(source)
            writeCoverage(source)
            jdbc.queryForObject(
                """
                SELECT count(*) FILTER (WHERE is_new) AS new, count(*) FILTER (WHERE NOT is_new) AS changed,
                    (SELECT count(*) FROM energy_projects
                        WHERE source_id = ? AND type = ? AND missing_since IS NOT NULL) AS missing
                FROM differing
                """,
                { row, _ -> ImportResult(row.getInt("new"), row.getInt("changed"), row.getInt("missing")) },
                source.id, type,
            )
        }

    private fun deleteAll(source: Source) {
        jdbc.update("DELETE FROM $table WHERE source_id = ?", source.id)
        jdbc.update("DELETE FROM energy_projects WHERE source_id = ? AND type = ?", source.id, type)
    }

    private fun stage(projects: List<EnergyProject<D>>) {
        jdbc.execute(
            """
            CREATE TEMP TABLE fetched_projects (external_id text PRIMARY KEY, name text, municipality_key char(8),
                status text, expected_start date, source_url text) ON COMMIT DROP
            """,
        )
        jdbc.batchUpdate(
            "INSERT INTO fetched_projects VALUES (?, ?, ?, ?, ?, ?)",
            projects.map { arrayOf<Any?>(it.externalId, it.name, it.municipality.value, it.status.name.lowercase(), it.expectedStart, it.url) },
        )
        jdbc.execute(
            """
            CREATE TEMP TABLE fetched_plants ON COMMIT DROP AS
            SELECT external_id, ''::text AS project, ${plantColumns.joinToString()} FROM $table WHERE false
            """,
        )
        jdbc.batchUpdate(
            """
            INSERT INTO fetched_plants (external_id, project, municipality_key, location, power_mw, ${detailColumns.joinToString()})
            VALUES (?, ?, ?, ST_SetSRID(ST_MakePoint(?::float8, ?::float8), 4326), ?${", ?".repeat(detailColumns.size)})
            """,
            projects.flatMap { project ->
                project.plants.map {
                    (listOf(it.externalId, project.externalId, it.municipality.value, it.location?.lon, it.location?.lat, it.powerMw) +
                        detailValues(it.details)).toTypedArray()
                }
            },
        )
        jdbc.execute("CREATE INDEX ON fetched_plants (project)")
        jdbc.execute("ANALYZE fetched_projects")
        jdbc.execute("ANALYZE fetched_plants")
    }

    /** A project has changed if one of its plants has */
    private fun findChanges(source: Source) {
        val columns = "external_id, ${plantColumns.joinToString()}"
        val ours = "SELECT $columns FROM $table WHERE energy_project_id = p.id AND missing_since IS NULL"
        val fetched = "SELECT $columns FROM fetched_plants WHERE project = f.external_id"
        jdbc.update(
            """
            CREATE TEMP TABLE differing ON COMMIT DROP AS
            SELECT f.external_id, p.id IS NULL AS is_new
            FROM fetched_projects f LEFT JOIN energy_projects p ON p.source_id = ? AND p.external_id = f.external_id
            WHERE p.id IS NULL OR p.missing_since IS NOT NULL
                OR (p.name, p.municipality_key, p.status, p.expected_start, p.source_url)
                    IS DISTINCT FROM (f.name, f.municipality_key, f.status, f.expected_start, f.source_url)
                OR EXISTS (($ours) EXCEPT ($fetched)) OR EXISTS (($fetched) EXCEPT ($ours))
            """,
            source.id,
        )
    }

    private fun markMissing(source: Source) {
        jdbc.update(
            """
            UPDATE energy_projects SET missing_since = now()
            WHERE source_id = ? AND type = ? AND missing_since IS NULL
                AND external_id NOT IN (SELECT external_id FROM fetched_projects)
            """,
            source.id, type,
        )
        jdbc.update(
            """
            UPDATE $table SET missing_since = now()
            WHERE source_id = ? AND missing_since IS NULL AND external_id NOT IN (SELECT external_id FROM fetched_plants)
            """,
            source.id,
        )
    }

    private fun writeProjects(source: Source) {
        jdbc.update(
            """
            INSERT INTO energy_projects AS old
                (source_id, external_id, type, name, municipality_key, status, expected_start, source_url)
            SELECT ?, external_id, ?, name, municipality_key, status, expected_start, source_url FROM fetched_projects
            ON CONFLICT (source_id, external_id) DO UPDATE SET name = excluded.name,
                municipality_key = excluded.municipality_key, status = excluded.status,
                expected_start = excluded.expected_start, source_url = excluded.source_url,
                last_seen = now(), missing_since = NULL,
                updated_at = CASE WHEN old.external_id IN (SELECT external_id FROM differing) THEN now() ELSE old.updated_at END
            """,
            source.id, type,
        )
    }

    private fun writePlants(source: Source) {
        jdbc.update(
            """
            INSERT INTO $table (source_id, external_id, energy_project_id, ${plantColumns.joinToString()})
            SELECT p.source_id, f.external_id, p.id, ${plantColumns.joinToString { "f.$it" }}
            FROM fetched_plants f JOIN energy_projects p ON p.source_id = ? AND p.external_id = f.project
            WHERE f.project IN (SELECT external_id FROM differing)
            ON CONFLICT (external_id) DO UPDATE SET source_id = excluded.source_id,
                energy_project_id = excluded.energy_project_id,
                ${plantColumns.joinToString { "$it = excluded.$it" }}, missing_since = NULL
            """,
            source.id,
        )
    }

    private fun writeCoverage(source: Source) {
        jdbc.update(
            """
            INSERT INTO source_coverage (source_id, municipality_key, status, last_checked, last_fetched)
            SELECT ?, key, 'available', now(), now() FROM municipalities
            ON CONFLICT (source_id, municipality_key) DO UPDATE
            SET status = 'available', last_checked = now(), last_fetched = now()
            """,
            source.id,
        )
    }
}
