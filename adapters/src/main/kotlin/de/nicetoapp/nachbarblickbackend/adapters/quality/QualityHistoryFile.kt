package de.nicetoapp.nachbarblickbackend.adapters.quality

import de.nicetoapp.nachbarblickbackend.domain.model.QualityKey
import de.nicetoapp.nachbarblickbackend.domain.model.QualityValue
import de.nicetoapp.nachbarblickbackend.domain.ports.QualityHistory
import org.apache.commons.csv.CSVFormat
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.APPEND
import java.time.Clock
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/** A file in git and not a table, so that it survives a reset of the database. [commit]: the code that produced the values */
class QualityHistoryFile(private val file: Path, private val commit: String, private val clock: Clock = Clock.systemDefaultZone()) : QualityHistory {
    override fun latest(): Map<QualityKey, QualityValue> {
        if (Files.notExists(file)) return emptyMap()
        val format = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).get()
        return Files.newBufferedReader(file).use { reader ->
            format.parse(reader).map { QualityValue(QualityKey(it["table"], it["group"], it["field"]), it["total"].toInt(), it["filled"].toInt()) }
        }.associateBy { it.key } // the last one wins
    }

    override fun add(values: List<QualityValue>) {
        if (Files.notExists(file)) Files.writeString(file, HEADER)
        val time = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS)
        Files.newBufferedWriter(file, APPEND).use { writer ->
            CSVFormat.DEFAULT.builder().setRecordSeparator('\n').get().print(writer).run {
                values.forEach { printRecord(time, commit, it.key.table, it.key.group, it.key.field, it.total, it.filled) }
            }
        }
    }

    private companion object {
        const val HEADER = "time,commit,table,group,field,total,filled\n"
    }
}
