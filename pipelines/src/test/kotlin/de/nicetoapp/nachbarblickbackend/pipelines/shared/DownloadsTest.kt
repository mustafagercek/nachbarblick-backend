package de.nicetoapp.nachbarblickbackend.pipelines.shared

import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat

class DownloadsTest {
    @TempDir
    lateinit var folder: Path
    private val file = ByteArray(500_000) { (it % 251).toByte() }
    private var checksum = HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(file))
    private var bytesPerAnswer = 200_000
    private var supportsRange = true
    private val ranges = mutableListOf<String?>()

    /** Ends each answer after some bytes, like a server that is tired of waiting */
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/file.md5") { it.sendResponseHeaders(200, 0); it.responseBody.use { out -> out.write("$checksum  file".toByteArray()) } }
        createContext("/file") { exchange ->
            val range = exchange.requestHeaders.getFirst("Range").also(ranges::add)
            val start = if (supportsRange) range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0 else 0
            exchange.sendResponseHeaders(if (start > 0) 206 else 200, (file.size - start).toLong())
            exchange.responseBody.write(file, start, minOf(bytesPerAnswer, file.size - start))
            exchange.responseBody.flush()
            exchange.close()
        }
        start()
    }
    private val url = "http://127.0.0.1:${server.address.port}/file"

    @AfterEach
    fun stop() = server.stop(0)

    @Test
    fun `goes on where the connection broke`() {
        assertArrayEquals(file, Files.readAllBytes(Downloads().verified(url, folder.resolve("x"))))
        assertEquals(null, ranges.first())
        assertEquals(true, ranges.size >= 3 && ranges.drop(1).all { it!!.startsWith("bytes=") })
    }

    @Test
    fun `gives up when nothing more arrives or the file is damaged`() {
        supportsRange = false
        assertThrows<IOException> { Downloads().verified(url, folder.resolve("x")) }
        supportsRange = true
        checksum = "0"
        assertThrows<IOException> { Downloads().verified(url, folder.resolve("x")) }
        bytesPerAnswer = 0
        assertThrows<IOException> { Downloads().verified(url, folder.resolve("x")) }
    }
}
