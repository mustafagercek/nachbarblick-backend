package de.nicetoapp.nachbarblickbackend.adapters.database.population

import de.nicetoapp.nachbarblickbackend.adapters.util.importLog
import de.nicetoapp.nachbarblickbackend.domain.model.ImportResult
import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityKey
import de.nicetoapp.nachbarblickbackend.domain.model.PopulationCount
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.domain.ports.PopulationStore
import org.postgresql.PGConnection
import org.springframework.jdbc.core.ConnectionCallback
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import java.io.StringReader

class JdbcPopulationStore(
    private val jdbc: JdbcTemplate,
    private val transaction: TransactionTemplate,
) : PopulationStore {

    override fun municipalityKeys(): Set<MunicipalityKey> =
        jdbc.queryForList("SELECT key FROM municipalities", String::class.java).map { MunicipalityKey(it!!) }.toSet()

    override fun save(counts: List<PopulationCount>, source: Source, fresh: Boolean): ImportResult = transaction.execute {
        importLog.info("  saving {} numbers", counts.size)
        if (fresh) jdbc.update("DELETE FROM population WHERE source_id = ?", source.id)
        jdbc.execute("CREATE TEMP TABLE fetched (municipality_key char(8), date date, total integer) ON COMMIT DROP")
        // Almost 200,000 rows: COPY is much faster than INSERT
        val rows = counts.joinToString("") { "${it.municipality.value}\t${it.date}\t${it.total}\n" }
        jdbc.execute(ConnectionCallback {
            it.unwrap(PGConnection::class.java).copyAPI.copyIn("COPY fetched FROM STDIN", StringReader(rows))
        })
        jdbc.execute("ANALYZE fetched")
        jdbc.queryForObject(
            """
            WITH saved AS (
                INSERT INTO population AS p (municipality_key, date, total, source_id)
                SELECT municipality_key, date, total, ? FROM fetched
                ON CONFLICT (municipality_key, date) DO UPDATE SET total = excluded.total, source_id = excluded.source_id
                WHERE (p.total, p.source_id) IS DISTINCT FROM (excluded.total, excluded.source_id)
                RETURNING xmax = 0 AS is_new)
            SELECT count(*) FILTER (WHERE is_new) AS new, count(*) FILTER (WHERE NOT is_new) AS changed,
                (SELECT count(*) FROM population p WHERE source_id = ? AND NOT EXISTS (
                    SELECT FROM fetched f WHERE f.municipality_key = p.municipality_key AND f.date = p.date)) AS missing
            FROM saved
            """,
            { row, _ -> ImportResult(row.getInt("new"), row.getInt("changed"), row.getInt("missing")) },
            source.id, source.id,
        )
    }
}
