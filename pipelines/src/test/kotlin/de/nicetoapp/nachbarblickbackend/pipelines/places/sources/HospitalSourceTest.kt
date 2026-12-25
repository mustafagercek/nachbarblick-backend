package de.nicetoapp.nachbarblickbackend.pipelines.places.sources

import com.sun.net.httpserver.HttpServer
import de.nicetoapp.nachbarblickbackend.domain.model.HospitalDetails
import de.nicetoapp.nachbarblickbackend.pipelines.shared.Downloads
import de.nicetoapp.nachbarblickbackend.pipelines.shared.fetchAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.time.Duration
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class HospitalSourceTest {
    private val files = mutableMapOf<String, ByteArray>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange ->
            val body = files.getValue(exchange.requestURI.path)
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        start()
    }

    @AfterEach
    fun stop() = server.stop(0)

    private fun fetch() = HospitalSource(Downloads(), "http://127.0.0.1:${server.address.port}/open-data/", Duration.ZERO).fetchAll()

    private fun zip(vararg entries: Pair<String, String>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip -> entries.forEach { (name, text) -> zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()) } }
    }.toByteArray()

    @Test
    fun `reads beds, emergency care and departments`() {
        files["/open-data/"] = """<a href="/x/Atlas_Datenexport_20261215.zip">""".toByteArray()
        files["/x/Atlas_Datenexport_20261215.zip"] = zip(
            "__MACOSX/._a.xml" to "junk",
            "a/a.xml" to """<Standorte>
                <Standort>
                    <StandortKontaktDaten STOID="771" Name="Klinik A" Strasse="Weg 1" Breitengrad="48.5" Laengengrad="10.1"/>
                    <StandortStrukturDaten AnzahlBetten="300"/><StandortNotfallversorgung Stufe="2" Kinder="0"/>
                    <Fachabteilungen>
                        <Fachabteilung Bezeichnung="Innere Medizin"/><Fachabteilung Bezeichnung="Innere Medizin/Schwerpunkt Kardiologie"/>
                        <Fachabteilung Bezeichnung="Hals-, Nasen-, Ohrenheilkunde"/><Fachabteilung Bezeichnung="Sonstige Fachabteilung"/>
                    </Fachabteilungen>
                </Standort>
                <Standort>
                    <StandortKontaktDaten STOID="772" Name="Klinik B" Strasse="" Breitengrad="48.6" Laengengrad="10.2"/>
                    <StandortStrukturDaten AnzahlBetten=""/><StandortNotfallversorgung Stufe="9" Kinder="1"/>
                </Standort>
                <Standort><StandortKontaktDaten STOID="773" Name="Klinik C" Strasse="" Breitengrad="" Laengengrad=""/></Standort>
            </Standorte>""",
        )
        val extract = fetch()
        assertEquals(LocalDate.of(2026, 12, 15), extract.dataDate)
        assertEquals(1, extract.withoutPosition)
        assertEquals(listOf("771", "772"), extract.amenities.map { it.externalId })
        assertEquals(
            listOf(
                HospitalDetails(300, 2, 0, setOf("Innere Medizin", "Hals-, Nasen-, Ohrenheilkunde")),
                HospitalDetails(null, null, 1, emptySet()),
            ),
            extract.amenities.map { it.details },
        )
    }

    @Test
    fun `says when the page has changed`() {
        files["/open-data/"] = "nothing".toByteArray()
        assertThrows<IOException> { fetch() }
    }
}
