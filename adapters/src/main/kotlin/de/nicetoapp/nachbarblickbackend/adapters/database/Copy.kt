package de.nicetoapp.nachbarblickbackend.adapters.database

import org.postgresql.PGConnection
import org.springframework.jdbc.core.ConnectionCallback
import org.springframework.jdbc.core.JdbcTemplate

/** The fast way into a table. [values]: in the order of its columns */
internal fun <T> JdbcTemplate.copy(table: String, rows: List<T>, values: (T) -> List<Any?>) {
    execute(ConnectionCallback {
        val copy = it.unwrap(PGConnection::class.java).copyAPI.copyIn("COPY $table FROM STDIN (FORMAT csv)")
        for (some in rows.chunked(10_000)) {
            val bytes = some.joinToString("") { row -> csv(values(row)) }.toByteArray()
            copy.writeToCopy(bytes, 0, bytes.size)
        }
        copy.endCopy()
    })
}

/** Null is an empty field without quotes */
private fun csv(values: List<Any?>) =
    values.joinToString(",", postfix = "\n") { value -> value?.let { "\"${it.toString().replace("\"", "\"\"")}\"" }.orEmpty() }
