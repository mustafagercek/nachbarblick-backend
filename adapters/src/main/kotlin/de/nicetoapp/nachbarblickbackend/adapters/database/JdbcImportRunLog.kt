package de.nicetoapp.nachbarblickbackend.adapters.database

import de.nicetoapp.nachbarblickbackend.domain.model.ImportResult
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.domain.ports.ImportRunLog
import org.springframework.jdbc.core.simple.JdbcClient

/** [stage]: download or build */
class JdbcImportRunLog(private val jdbc: JdbcClient, private val stage: String) : ImportRunLog {

    override fun start(importer: String, source: Source): Int =
        jdbc.sql("INSERT INTO import_runs (stage, importer, source_id) VALUES (:stage, :importer, :source) RETURNING id")
            .param("stage", stage).param("importer", importer).param("source", source.id)
            .query(Int::class.java).single()

    override fun finish(runId: Int, result: ImportResult) {
        jdbc.sql("UPDATE import_runs SET finished = now(), result = 'ok', new = :new, changed = :changed, missing = :missing WHERE id = :id")
            .param("new", result.new).param("changed", result.changed).param("missing", result.missing).param("id", runId)
            .update()
        result.issues.forEach {
            jdbc.sql("INSERT INTO import_issues (run_id, external_id, reason) VALUES (:run, :externalId, :reason)")
                .param("run", runId).param("externalId", it.externalId).param("reason", it.reason)
                .update()
        }
    }

    override fun fail(runId: Int, error: String) {
        jdbc.sql("UPDATE import_runs SET finished = now(), result = 'failed', error = :error WHERE id = :id")
            .param("error", error).param("id", runId)
            .update()
    }
}
