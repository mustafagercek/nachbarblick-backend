package de.nicetoapp.nachbarblickbackend.pipelines.schools.sources

import com.sun.net.httpserver.HttpServer
import de.nicetoapp.nachbarblickbackend.domain.model.GeoPoint
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Downloads
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.IOException
import java.net.InetSocketAddress
import java.time.LocalDate

class KultusSchoolSourceTest {
    private var answer = ""
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange ->
            val body = answer.toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        start()
    }

    @AfterEach
    fun stop() = server.stop(0)

    private fun fetch() = KultusSchoolSource(Downloads(), "http://127.0.0.1:${server.address.port}/ows").fetch()

    private val school = """{"id": "a1", "properties": {"beginLifespanVersion": "2026-11-25T23:00:00Z", "serviceType": {"@href": "http://x/primaryEducation"},
        "pointOfContact": {"Contact": {"telephoneVoice": "0123", "website": {"@nil": "true"}, "address": {"AddressRepresentation": {
            "locatorName": {"spelling": {"text": "Schillerschule  Grundschule"}}, "locatorDesignator": "1", "postCode": "73430"}}}},
        "serviceLocation": {"serviceLocationByGeometry": {"type": "Point", "coordinates": [10.1, 48.8]}}}}"""

    @Test
    fun `reads name, category and location, but no telephone`() {
        answer = """{"features": [$school, {"id": "a2", "properties": {}}], "numberMatched": 2}"""
        val extract = fetch()
        assertEquals(LocalDate.of(2026, 11, 26), extract.dataDate)
        assertEquals(1, extract.withoutPosition)
        val first = extract.records.first()
        assertEquals(mapOf("locatorName" to "Schillerschule Grundschule", "serviceType" to "primaryEducation", "locatorDesignator" to "1", "postCode" to "73430"), first.values)
        assertEquals(GeoPoint(48.8, 10.1), first.location)
    }

    @Test
    fun `an incomplete answer is an error`() {
        answer = """{"features": [$school], "numberMatched": 2}"""
        assertThrows<IOException> { fetch() }
    }
}
