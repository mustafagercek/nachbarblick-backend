package de.nicetoapp.nachbarblickbackend.pipelines.shared

import org.springframework.http.HttpHeaders
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.web.client.RestClient
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.net.http.HttpClient
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.security.DigestInputStream
import java.security.MessageDigest
import java.time.Duration
import java.util.HexFormat

/** Reads files from the web, whole or in parts */
class Downloads(readTimeout: Duration = Duration.ofMinutes(5)) {
    private val client = RestClient.builder()
        .requestFactory(
            JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).followRedirects(HttpClient.Redirect.NORMAL).build())
                .apply { setReadTimeout(readTimeout) },
        )
        .defaultHeader(HttpHeaders.USER_AGENT, "NachbarblickBot/1.0")
        .build()

    fun text(url: String): String =
        client.get().uri(URI(url)).retrieve().body(String::class.java) ?: throw IOException("Empty answer from $url")

    fun toFile(url: String, target: Path) = toFile(url, target, from = 0)

    /** [from]: how many bytes are already in [target] */
    private fun toFile(url: String, target: Path, from: Long) {
        client.get().uri(URI(url)).headers { if (from > 0) it.set(HttpHeaders.RANGE, "bytes=$from-") }.exchange { _, response ->
            val status = response.statusCode.value()
            if (status != 200 && (status != 206 || from == 0L)) throw IOException("${response.statusCode} from $url")
            // 200 is the whole file again
            val start = if (status == 206) from else 0
            val size = response.headers.contentLength.let { if (it > 0) it + start else it }
            val options = if (start > 0) arrayOf(StandardOpenOption.APPEND) else arrayOf(StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)
            Files.newOutputStream(target, *options).use { copy(response.body, it, start, size) }
        }
    }

    private fun copy(input: InputStream, output: OutputStream, start: Long, size: Long) {
        val buffer = ByteArray(1 shl 16)
        var done = start
        var nextReport = System.nanoTime() + REPORT_EVERY.toNanos()
        if (start == 0L) importLog.info("  downloading {}", if (size > 0) "${size / MB} MB" else "")
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            output.write(buffer, 0, read)
            done += read
            if (System.nanoTime() >= nextReport) {
                importLog.info("  downloading {}", if (size > 0) "${done * 100 / size} % (${done / MB} of ${size / MB} MB)" else "${done / MB} MB")
                nextReport += REPORT_EVERY.toNanos()
            }
        }
    }

    /**
     * Compares with the checksum in [url].md5, because large downloads sometimes arrive incomplete. If the connection breaks,
     * the next attempt goes on from there: some servers end slow downloads after half a minute, so starting again would never finish.
     */
    fun verified(url: String, target: Path): Path {
        Files.deleteIfExists(target)
        var lastError: Exception? = null
        var failures = 0
        while (failures < ATTEMPTS) {
            val before = sizeOf(target)
            try {
                val expected = text("$url.md5").trim().substringBefore(' ').lowercase()
                toFile(url, target, from = before)
                if (md5(target) == expected) return target
                Files.delete(target)
            } catch (error: Exception) {
                lastError = error
                if (sizeOf(target) > before) {
                    importLog.info("  connection lost, continuing after {} MB", sizeOf(target) / MB)
                    continue
                }
                Files.deleteIfExists(target)
            }
            importLog.warn("  download {} of {} failed or arrived damaged", ++failures, ATTEMPTS)
        }
        throw IOException("$ATTEMPTS downloads failed or had the wrong checksum: $url", lastError)
    }

    private fun sizeOf(file: Path) = if (Files.exists(file)) Files.size(file) else 0

    private fun md5(file: Path): String {
        val digest = MessageDigest.getInstance("MD5")
        DigestInputStream(Files.newInputStream(file), digest).use { it.copyTo(OutputStream.nullOutputStream()) }
        return HexFormat.of().formatHex(digest.digest())
    }

    /** [range] as in the HTTP header: `0-99`, or `-100` for the last 100 bytes */
    fun part(url: String, range: String): Part =
        client.get().uri(URI(url)).header(HttpHeaders.RANGE, "bytes=$range").exchange { _, response ->
            // 200 would be the whole file
            if (response.statusCode.value() != 206) throw IOException("${response.statusCode} instead of a part of $url")
            val total = response.headers.getFirst(HttpHeaders.CONTENT_RANGE)?.substringAfter('/')?.toLongOrNull()
                ?: throw IOException("No file size from $url")
            Part(response.body.readAllBytes(), total)
        }

    class Part(val bytes: ByteArray, val fileSize: Long)

    private companion object {
        const val ATTEMPTS = 3
        const val MB = 1_000_000
        val REPORT_EVERY: Duration = Duration.ofSeconds(10)
    }
}
