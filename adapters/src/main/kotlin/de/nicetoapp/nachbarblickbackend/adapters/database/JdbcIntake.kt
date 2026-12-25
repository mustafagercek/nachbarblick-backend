package de.nicetoapp.nachbarblickbackend.adapters.database

import de.nicetoapp.nachbarblickbackend.adapters.util.importLog
import de.nicetoapp.nachbarblickbackend.domain.model.AmenityKind
import de.nicetoapp.nachbarblickbackend.domain.model.GeoPoint
import de.nicetoapp.nachbarblickbackend.domain.model.RawRecord
import de.nicetoapp.nachbarblickbackend.domain.model.Shape
import de.nicetoapp.nachbarblickbackend.domain.model.Source
import de.nicetoapp.nachbarblickbackend.domain.ports.AmenitySource
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import java.time.LocalDate

/** The first station: reads the raw tables and lets each of the [sources] make places of its entries. Downloads nothing */
class JdbcIntake(private val jdbc: JdbcTemplate, transaction: TransactionTemplate, private val sources: List<AmenitySource>) {
    private val store = JdbcIntakeStore(jdbc, transaction)

    /** [patterns]: which municipalities, for LIKE */
    fun run(kinds: Set<AmenityKind>, patterns: Array<String>) {
        for (source in sources.filter { it.kinds.any(kinds::contains) }) {
            val records = read(source.source, patterns)
            val places = source.interpret(records).filter { it.kind in kinds }
            val saved = store.save(places, source.source, source.state, kinds, patterns)
            importLog.info("  Intake from {}: {} raw entries -> {} places, {} outside our municipalities", source.source.id, records.size, saved, places.size - saved)
        }
    }

    private fun read(source: Source, patterns: Array<String>): List<RawRecord> {
        val table = source.rawTable
        val everywhere = "%" in patterns
        val inside = if (everywhere) "" else "AND external_id IN (SELECT r.external_id FROM municipalities m JOIN $table r ON ST_Covers(m.boundary, r.location) WHERE m.key LIKE ANY (?))"
        return jdbc.query(
            """
            SELECT external_id, ARRAY(SELECT unnest(ARRAY[key, value]) FROM jsonb_each_text(data)) AS pairs,
                ST_Y(location) AS lat, ST_X(location) AS lon, ST_AsBinary(area) AS area, last_edited
            FROM $table WHERE missing_since IS NULL AND location IS NOT NULL $inside ORDER BY external_id
            """,
            { row, _ ->
                @Suppress("UNCHECKED_CAST") val pairs = row.getArray("pairs").array as Array<String>
                RawRecord(
                    row.getString("external_id"), pairs.asList().chunked(2).associate { (key, value) -> key to value }, GeoPoint(row.getDouble("lat"), row.getDouble("lon")),
                    row.getBytes("area")?.let { Shape(it, 4326) }, row.getObject("last_edited", LocalDate::class.java),
                )
            },
            *(if (everywhere) emptyArray<Any>() else arrayOf<Any>(patterns)),
        )
    }
}
