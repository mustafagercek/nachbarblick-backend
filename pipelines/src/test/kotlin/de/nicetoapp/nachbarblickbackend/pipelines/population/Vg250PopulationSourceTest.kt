package de.nicetoapp.nachbarblickbackend.pipelines.population

import com.sun.net.httpserver.HttpServer
import de.nicetoapp.nachbarblickbackend.domain.model.MunicipalityKey
import de.nicetoapp.nachbarblickbackend.pipelines.population.sources.Vg250Population
import de.nicetoapp.nachbarblickbackend.pipelines.population.sources.Vg250PopulationSource
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Downloads
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.web.client.ResourceAccessException
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class Vg250PopulationSourceTest {
    private var supportsRange = true
    private val files = mutableMapOf<String, ByteArray>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange ->
            val file = files.getValue(exchange.requestURI.path)
            val range = exchange.requestHeaders.getFirst("Range")?.removePrefix("bytes=")
            val body = if (range == null || !supportsRange) file else {
                val (from, to) = range.split("-")
                val start = if (from.isEmpty()) maxOf(0, file.size - to.toInt()) else from.toInt()
                val end = if (from.isEmpty()) file.size - 1 else to.toInt()
                exchange.responseHeaders.add("Content-Range", "bytes $start-$end/${file.size}")
                file.copyOfRange(start, end + 1)
            }
            exchange.sendResponseHeaders(if (body === file) 200 else 206, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        start()
    }
    private val source = Vg250PopulationSource(Downloads(), "http://127.0.0.1:${server.address.port}/")

    @AfterEach
    fun stop() = server.stop(0)

    private fun dbf(vararg rows: Triple<String, String, String>): ByteArray {
        val columns = listOf("AGS" to 12, "GF" to 11, "EWZ" to 31)
        val header = ByteBuffer.allocate(32 + 32 * 3 + 1).order(ByteOrder.LITTLE_ENDIAN)
        header.putInt(4, rows.size).putShort(8, header.capacity().toShort()).putShort(10, 55)
        columns.forEachIndexed { i, (name, length) ->
            header.put(32 + 32 * i, name.toByteArray()).put(32 + 32 * i + 16, length.toByte())
        }
        header.put(header.capacity() - 1, 0x0D)
        return header.array() + rows.joinToString("") { (a, g, e) -> " " + a.padEnd(12) + g.padStart(11) + e.padStart(31) }.toByteArray()
    }

    private fun serve(year: Int, table: ByteArray) {
        val zip = ByteArrayOutputStream()
        ZipOutputStream(zip).use {
            // The similar name is in the real files too
            for ((name, bytes) in listOf("a/VZ250_GEM.dbf" to ByteArray(9), "a/VG250_GEM.dbf" to table)) {
                it.putNextEntry(ZipEntry(name)); it.write(bytes); it.closeEntry()
            }
        }
        files["/"] = """<a href="../">../</a><a href="$year/">$year/</a><a href="aktuell/">aktuell/</a>""".toByteArray()
        files["/$year/"] = """<a href="x.gk3.shape.zip">x</a><a href="x.utm32s.shape.ebenen.zip">x</a>""".toByteArray()
        files["/$year/x.utm32s.shape.ebenen.zip"] = zip.toByteArray()
    }

    @Test
    fun `reads one table out of the ZIP`() {
        serve(2010, dbf(
            Triple("08136088", "4", "66113.000000000000000"),
            Triple("08136002", "4", ""),
            Triple("08136003", "4", "-9999"),
            Triple("08136088", "2", "1"),
        ))
        val year = Vg250Population.interpret(source.fetch().records).single()
        assertEquals(LocalDate.of(2010, 12, 31), year.date)
        assertEquals(mapOf("08136088" to 66113, "08136002" to null, "08136003" to null), year.totals.mapKeys { it.key.value })
    }

    @Test
    fun `fails when the server sends the whole file instead of a part`() {
        serve(2010, dbf(Triple("08136088", "4", "1")))
        supportsRange = false
        val error = assertThrows<ResourceAccessException> { source.fetch() }
        assertTrue("instead of a part" in error.message!!)
    }
}
