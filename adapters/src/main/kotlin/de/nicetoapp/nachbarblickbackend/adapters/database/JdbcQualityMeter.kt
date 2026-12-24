package de.nicetoapp.nachbarblickbackend.adapters.database

import de.nicetoapp.nachbarblickbackend.domain.model.QualityKey
import de.nicetoapp.nachbarblickbackend.domain.model.QualityValue
import de.nicetoapp.nachbarblickbackend.domain.ports.QualityMeter
import org.springframework.jdbc.core.JdbcTemplate

/** Reads each table only once, see [QUALITY_CHECKS] */
class JdbcQualityMeter(private val jdbc: JdbcTemplate) : QualityMeter {
    override fun measure(): List<QualityValue> = QUALITY_CHECKS.flatMap(::measure)

    private fun measure(check: QualityCheck): List<QualityValue> {
        // A field that a row does not need never makes it incomplete
        val complete = check.fields.filter { it.required }.joinToString(" AND ") { "(NOT (${it.neededIf}) OR (${it.filled}))" }.ifEmpty { "true" }
        val fields = check.fields.toList() + QualityField(QualityKey.COMPLETE, complete)
        val counts = fields.joinToString { "count(*) FILTER (WHERE ${it.neededIf}), count(*) FILTER (WHERE (${it.neededIf}) AND (${it.filled}))" }
        // Without a group there is always one row, also for an empty table
        val group = check.group?.let { "GROUP BY $it ORDER BY $it" }.orEmpty()
        return jdbc.query("SELECT ${check.group ?: "''"}, $counts FROM ${check.from} WHERE ${check.where} $group") { row, _ ->
            fields.mapIndexed { i, field ->
                QualityValue(QualityKey(check.table, row.getString(1), field.name), row.getInt(2 * i + 2), row.getInt(2 * i + 3))
            }.filter { it.total > 0 || check.group == null }
        }.flatten()
    }
}
