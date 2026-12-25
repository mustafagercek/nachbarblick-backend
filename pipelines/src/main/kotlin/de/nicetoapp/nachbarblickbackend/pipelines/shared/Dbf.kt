package de.nicetoapp.nachbarblickbackend.pipelines.shared

/** Table of a shapefile (dBase). Only for columns without umlauts */
class Dbf(private val bytes: ByteArray) {
    private val header = bytes.littleEndian()
    private val rowCount = header.getInt(4)
    private val headerSize = header.short(8)
    private val rowSize = header.short(10)
    private val columns = buildMap {
        var offset = 1 // the first byte marks deleted rows
        for (at in 32 until headerSize - 1 step 32) {
            val length = bytes[at + 16].toInt() and 0xff
            put(text(at, 11).substringBefore('\u0000'), Column(offset, length))
            offset += length
        }
    }

    /** The values of the given columns, row by row */
    fun rows(vararg names: String): Sequence<List<String>> {
        val wanted = names.map { requireNotNull(columns[it]) { "No column $it, there are ${columns.keys}" } }
        require(bytes.size >= headerSize + rowCount.toLong() * rowSize) { "Table is incomplete" }
        return (0 until rowCount).asSequence()
            .map { headerSize + it * rowSize }
            .filter { bytes[it] != DELETED }
            .map { row -> wanted.map { text(row + it.offset, it.length).trim() } }
    }

    private fun text(at: Int, length: Int) = String(bytes, at, length, Charsets.ISO_8859_1)

    private class Column(val offset: Int, val length: Int)

    private companion object {
        const val DELETED = '*'.code.toByte()
    }
}
