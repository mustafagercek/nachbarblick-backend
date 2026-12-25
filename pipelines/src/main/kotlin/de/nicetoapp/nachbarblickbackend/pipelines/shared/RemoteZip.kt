package de.nicetoapp.nachbarblickbackend.pipelines.shared

import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.util.zip.CRC32
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

/** Reads one file out of a ZIP on the web without loading the whole ZIP */
class RemoteZip(private val downloads: Downloads, private val url: String) {

    /** [fileName] without folder, upper and lower case do not matter */
    fun read(fileName: String): ByteArray {
        val entry = entries().singleOrNull { it.path.substringAfterLast('/').equals(fileName, ignoreCase = true) }
            ?: throw IOException("Not exactly one $fileName in $url")
        val header = part(entry.offset, LOCAL_HEADER)
        val start = entry.offset + LOCAL_HEADER + header.short(26) + header.short(28)
        val packed = part(start, entry.packedSize).array()
        val bytes = when (entry.method) {
            STORED -> packed
            DEFLATED -> InflaterInputStream(ByteArrayInputStream(packed), Inflater(true)).use { it.readAllBytes() }
            else -> throw IOException("Unknown compression ${entry.method} in $url")
        }
        if (CRC32().apply { update(bytes) }.value != entry.crc) throw IOException("$fileName arrived damaged from $url")
        return bytes
    }

    private fun entries(): List<Entry> {
        val tail = downloads.part(url, "-$MAX_END").bytes.littleEndian()
        val end = (tail.limit() - END_RECORD downTo 0).firstOrNull { tail.getInt(it) == END_SIGNATURE }
            ?: throw IOException("Not a ZIP: $url")
        val directory = part(tail.uint(end + 16), tail.uint(end + 12))
        var at = 0
        return List(tail.short(end + 10)) {
            val nameLength = directory.short(at + 28)
            Entry(
                path = String(directory.array(), at + DIRECTORY_HEADER, nameLength, Charsets.UTF_8),
                method = directory.short(at + 10),
                crc = directory.uint(at + 16),
                packedSize = directory.uint(at + 20),
                offset = directory.uint(at + 42),
            ).also { at += DIRECTORY_HEADER + nameLength + directory.short(at + 30) + directory.short(at + 32) }
        }
    }

    private fun part(start: Long, length: Long): ByteBuffer {
        val bytes = downloads.part(url, "$start-${start + length - 1}").bytes
        if (bytes.size.toLong() != length) throw IOException("Incomplete answer from $url")
        return bytes.littleEndian()
    }

    private class Entry(val path: String, val method: Int, val crc: Long, val packedSize: Long, val offset: Long)

    private companion object {
        const val STORED = 0
        const val DEFLATED = 8
        const val LOCAL_HEADER = 30L
        const val DIRECTORY_HEADER = 46
        const val END_RECORD = 22
        const val END_SIGNATURE = 0x06054b50
        const val MAX_END = END_RECORD + 65_535 // a comment may follow
    }
}

internal fun ByteArray.littleEndian(): ByteBuffer = ByteBuffer.wrap(this).order(LITTLE_ENDIAN)
internal fun ByteBuffer.short(at: Int) = getShort(at).toInt() and 0xffff
internal fun ByteBuffer.uint(at: Int) = getInt(at).toLong() and 0xffffffffL
