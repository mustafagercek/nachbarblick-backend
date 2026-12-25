package de.nicetoapp.nachbarblickbackend.pipelines.places.database

import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.pipelines.places.model.table
import de.nicetoapp.nachbarblickbackend.pipelines.places.sources.AmenitySource
import de.nicetoapp.nachbarblickbackend.pipelines.shared.JdbcRawStore
import de.nicetoapp.nachbarblickbackend.pipelines.shared.JdbcSourceStore
import de.nicetoapp.nachbarblickbackend.pipelines.shared.importLog
import de.nicetoapp.nachbarblickbackend.pipelines.shared.writeCoverage
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.support.TransactionTemplate

/** The first station: reads the raw tables and lets each of the [sources] make places of its entries. Downloads nothing */
class JdbcIntake(private val jdbc: JdbcTemplate, transaction: TransactionTemplate, private val sources: List<AmenitySource>) {
    private val raw = JdbcRawStore(jdbc, transaction)
    private val store = JdbcIntakeStore(jdbc, transaction)
    private val sourceStore = JdbcSourceStore(JdbcClient.create(jdbc))

    /** [patterns]: which municipalities, for LIKE */
    fun run(kinds: Set<AmenityKind>, patterns: Array<String>) {
        for (source in sources.filter { it.kinds.any(kinds::contains) }) {
            val records = raw.readLocated(source.table, patterns)
            val places = source.interpret(records).filter { it.kind in kinds }
            // The download saved it too, but the finished tables can be cleared since
            sourceStore.save(source.source)
            val saved = store.save(places, source.source, source.state, kinds, patterns)
            if (records.isNotEmpty() && "%" in patterns) jdbc.writeCoverage(source.source, source.table, source.state)
            importLog.info("  Intake from {}: {} raw entries -> {} places, {} outside our municipalities", source.source.id, records.size, saved, places.size - saved)
        }
        saveTableSources()
    }

    /** Each place knows its source, so the finished tables have those of their places */
    private fun saveTableSources() {
        jdbc.update("DELETE FROM table_sources WHERE table_name = ANY (?)", AmenityKind.entries.map { it.table }.toTypedArray())
        val sources = jdbc.query("SELECT DISTINCT kind, source_id FROM intake.amenities") { row, _ -> row.getString("kind") to row.getString("source_id") }
        jdbc.batchUpdate(
            "INSERT INTO table_sources (table_name, source_id) VALUES (?, ?)",
            sources.map { (kind, source) -> arrayOf<Any>(AmenityKind.valueOf(kind.uppercase()).table, source) },
        )
    }
}
